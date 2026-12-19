import functools
import logging
import threading
import time
from typing import Iterator, List, Dict, Any, Optional, Protocol
import openai
from config import get_settings, Settings

logger = logging.getLogger(__name__)

DEFAULT_KEY_COOLDOWN_SECONDS = 60.0


def _is_key_failover_error(exc: Exception) -> bool:
    """Xác định lỗi rate limit (429) hoặc xác thực key (401) cần xoay sang key khác trong pool."""
    if isinstance(exc, (openai.RateLimitError, openai.AuthenticationError)):
        return True
    status_code = getattr(exc, "status_code", None)
    if status_code in (429, 401):
        return True
    msg = str(exc).lower()
    if "rate limit" in msg or "rate_limit" in msg or "429" in msg or "invalid api key" in msg:
        return True
    return False


class LLMProvider(Protocol):
    def chat(self, messages: List[Dict[str, Any]], model: Optional[str] = None) -> str:
        ...

    def stream_chat(self, messages: List[Dict[str, Any]], model: Optional[str] = None) -> Iterator[str]:
        ...


class OpenAICompatibleProvider:
    def __init__(
        self,
        settings: Optional[Settings] = None,
        cooldown_seconds: float = DEFAULT_KEY_COOLDOWN_SECONDS,
    ):
        self._settings = settings or get_settings()
        self._client: Optional[openai.OpenAI] = None
        self._clients: Dict[int, openai.OpenAI] = {}
        self._cooldown_until: Dict[int, float] = {}
        self._current_index: int = 0
        self._cooldown_seconds: float = cooldown_seconds
        self._lock = threading.Lock()

    def _create_client(self, api_key: str) -> openai.OpenAI:
        return openai.OpenAI(
            base_url=self._settings.llm_base_url,
            api_key=api_key,
            timeout=self._settings.llm_timeout_seconds,
        )

    def _get_client_for_index(self, idx: int, api_key: str) -> openai.OpenAI:
        with self._lock:
            client = self._clients.get(idx)
            if client is None:
                client = self._create_client(api_key)
                self._clients[idx] = client
            return client

    def _get_candidate_indices(self, total_keys: int) -> List[int]:
        now = time.monotonic()
        with self._lock:
            start = self._current_index % total_keys
            candidates: List[int] = []
            for offset in range(total_keys):
                idx = (start + offset) % total_keys
                if now >= self._cooldown_until.get(idx, 0.0):
                    candidates.append(idx)
            return candidates

    def _mark_key_cooldown(self, idx: int, total_keys: int) -> None:
        with self._lock:
            self._cooldown_until[idx] = time.monotonic() + self._cooldown_seconds
            self._current_index = (idx + 1) % total_keys
        logger.warning(
            "LLM API key slot %d/%d unavailable (rate limit or auth error); "
            "cooling down for %ds and rotating to next key.",
            idx + 1,
            total_keys,
            int(self._cooldown_seconds),
        )

    def _call_chat_with_client(
        self,
        client: openai.OpenAI,
        messages: List[Dict[str, Any]],
        primary_model: str,
        fallback_model: str,
        allow_key_failover: bool,
    ) -> str:
        timeout = self._settings.llm_timeout_seconds
        try:
            response = client.chat.completions.create(
                model=primary_model,
                messages=messages,
                timeout=timeout,
            )
            return response.choices[0].message.content or ""
        except (openai.APITimeoutError, TimeoutError) as exc:
            logger.warning("LLM chat request timed out after %.1fs", timeout)
            raise TimeoutError(f"LLM request timed out after {timeout:.0f}s") from exc
        except openai.APIError as exc:
            if allow_key_failover and _is_key_failover_error(exc):
                raise
            # Retry exactly once with fallback model
            try:
                response = client.chat.completions.create(
                    model=fallback_model,
                    messages=messages,
                    timeout=timeout,
                )
                return response.choices[0].message.content or ""
            except (openai.APITimeoutError, TimeoutError) as fb_exc:
                logger.warning("LLM fallback chat request timed out after %.1fs", timeout)
                raise TimeoutError(f"LLM request timed out after {timeout:.0f}s") from fb_exc

    def chat(self, messages: List[Dict[str, Any]], model: Optional[str] = None) -> str:
        primary_model = model or self._settings.llm_model
        fallback_model = self._settings.llm_fallback_model

        # Backward compatibility for unit tests injecting provider._client directly
        if self._client is not None:
            self._settings.require_live()
            return self._call_chat_with_client(
                self._client, messages, primary_model, fallback_model, allow_key_failover=False
            )

        self._settings.require_live()
        keys = self._settings.get_llm_api_keys()
        candidates = self._get_candidate_indices(len(keys))
        if not candidates:
            raise RuntimeError(
                "All LLM API keys in the pool are currently rate-limited (cooldown active)."
            )

        last_error: Optional[Exception] = None
        for idx in candidates:
            client = self._get_client_for_index(idx, keys[idx])
            try:
                return self._call_chat_with_client(
                    client, messages, primary_model, fallback_model, allow_key_failover=True
                )
            except Exception as exc:
                if _is_key_failover_error(exc):
                    self._mark_key_cooldown(idx, len(keys))
                    last_error = exc
                    continue
                raise

        if last_error is not None:
            raise last_error
        raise RuntimeError("All LLM API keys in the pool failed.")

    def _stream_with_client(
        self,
        client: openai.OpenAI,
        messages: List[Dict[str, Any]],
        primary_model: str,
        fallback_model: str,
        allow_key_failover: bool,
    ) -> Iterator[str]:
        timeout = self._settings.llm_timeout_seconds
        try:
            response = client.chat.completions.create(
                model=primary_model,
                messages=messages,
                stream=True,
                timeout=timeout,
            )
            for chunk in response:
                if chunk.choices and chunk.choices[0].delta.content:
                    yield chunk.choices[0].delta.content
        except (openai.APITimeoutError, TimeoutError) as exc:
            logger.warning("LLM stream_chat request timed out after %.1fs", timeout)
            raise TimeoutError(f"LLM stream request timed out after {timeout:.0f}s") from exc
        except openai.APIError as exc:
            if allow_key_failover and _is_key_failover_error(exc):
                raise
            # Retry exactly once with fallback model
            try:
                response = client.chat.completions.create(
                    model=fallback_model,
                    messages=messages,
                    stream=True,
                    timeout=timeout,
                )
                for chunk in response:
                    if chunk.choices and chunk.choices[0].delta.content:
                        yield chunk.choices[0].delta.content
            except (openai.APITimeoutError, TimeoutError) as fb_exc:
                logger.warning("LLM fallback stream_chat timed out after %.1fs", timeout)
                raise TimeoutError(f"LLM stream request timed out after {timeout:.0f}s") from fb_exc

    def stream_chat(self, messages: List[Dict[str, Any]], model: Optional[str] = None) -> Iterator[str]:
        primary_model = model or self._settings.llm_model
        fallback_model = self._settings.llm_fallback_model

        if self._client is not None:
            self._settings.require_live()
            yield from self._stream_with_client(
                self._client, messages, primary_model, fallback_model, allow_key_failover=False
            )
            return

        self._settings.require_live()
        keys = self._settings.get_llm_api_keys()
        candidates = self._get_candidate_indices(len(keys))
        if not candidates:
            raise RuntimeError(
                "All LLM API keys in the pool are currently rate-limited (cooldown active)."
            )

        last_error: Optional[Exception] = None
        for idx in candidates:
            client = self._get_client_for_index(idx, keys[idx])
            yielded_any = False
            try:
                for token in self._stream_with_client(
                    client, messages, primary_model, fallback_model, allow_key_failover=True
                ):
                    yielded_any = True
                    yield token
                return
            except Exception as exc:
                if not yielded_any and _is_key_failover_error(exc):
                    self._mark_key_cooldown(idx, len(keys))
                    last_error = exc
                    continue
                raise

        if last_error is not None:
            raise last_error
        raise RuntimeError("All LLM API keys in the pool failed.")


@functools.lru_cache()
def get_llm_provider() -> OpenAICompatibleProvider:
    return OpenAICompatibleProvider()
