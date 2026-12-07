import logging
import time
import httpx
import openai
import pytest

from config import Settings
from llm import OpenAICompatibleProvider


def _make_rate_limit_error(message: str = "Rate limit exceeded (429)") -> openai.RateLimitError:
    request = httpx.Request("POST", "https://api.groq.com/openai/v1/chat/completions")
    response = httpx.Response(429, request=request)
    return openai.RateLimitError(message, response=response, body=None)


class _FakeChoice:
    def __init__(self, content: str):
        self.message = type("Msg", (), {"content": content})
        self.delta = type("Delta", (), {"content": content})


class _FakeCompletionResponse:
    def __init__(self, content: str):
        self.choices = [_FakeChoice(content)]


def test_llm_api_keys_pool_precedence_and_backward_compat():
    # LLM_API_KEYS takes precedence over single LLM_API_KEY
    s_pool = Settings(
        _env_file=None,
        llm_api_key="single_fallback_key",
        llm_api_keys=" fake_key_1 , fake_key_2, , your-groq-api-key-here, fake_key_1 ",
        database_url="postgresql://localhost:5433/db",
    )
    assert s_pool.get_llm_api_keys() == ["fake_key_1", "fake_key_2"]
    s_pool.require_live()

    # Fallback to LLM_API_KEY when LLM_API_KEYS is unset or blank
    s_single = Settings(
        _env_file=None,
        llm_api_key="single_fallback_key",
        llm_api_keys="   ",
        database_url="postgresql://localhost:5433/db",
    )
    assert s_single.get_llm_api_keys() == ["single_fallback_key"]
    s_single.require_live()

    # No key configured -> mock mode (require_live raises RuntimeError)
    s_none = Settings(
        _env_file=None,
        llm_api_key=None,
        llm_api_keys=None,
        database_url="postgresql://localhost:5433/db",
    )
    assert s_none.get_llm_api_keys() == []
    with pytest.raises(RuntimeError, match="LLM_API_KEY"):
        s_none.require_live()


def test_key_pool_failover_on_429_and_no_key_leak_in_logs(caplog):
    used_keys = []

    class FakeClient:
        def __init__(self, api_key: str):
            self.api_key = api_key
            self.chat = type("Chat", (), {"completions": self})

        def create(self, model, messages, **kwargs):
            used_keys.append(self.api_key)
            if self.api_key == "fake_secret_key_alpha":
                raise _make_rate_limit_error()
            return _FakeCompletionResponse("OK from key 2")

    settings = Settings(
        _env_file=None,
        llm_api_keys="fake_secret_key_alpha,fake_secret_key_beta",
        database_url="postgresql://localhost:5433/db",
    )
    provider = OpenAICompatibleProvider(settings=settings, cooldown_seconds=60.0)
    provider._create_client = lambda api_key: FakeClient(api_key)

    with caplog.at_level(logging.DEBUG):
        res1 = provider.chat([{"role": "user", "content": "Chào"}])
        assert res1 == "OK from key 2"
        assert used_keys == ["fake_secret_key_alpha", "fake_secret_key_beta"]

        # Second call within 60s cooldown should skip key 1 and go straight to key 2
        res2 = provider.chat([{"role": "user", "content": "Hỏi tiếp"}])
        assert res2 == "OK from key 2"
        assert used_keys == [
            "fake_secret_key_alpha",
            "fake_secret_key_beta",
            "fake_secret_key_beta",
        ]

    # Ensure raw API keys are never logged
    full_logs = "\n".join(rec.getMessage() for rec in caplog.records)
    assert "fake_secret_key_alpha" not in full_logs
    assert "fake_secret_key_beta" not in full_logs


def test_key_pool_failover_stream_chat():
    used_keys = []

    class FakeStreamClient:
        def __init__(self, api_key: str):
            self.api_key = api_key
            self.chat = type("Chat", (), {"completions": self})

        def create(self, model, messages, stream=False, **kwargs):
            used_keys.append(self.api_key)
            if self.api_key == "fake_stream_key_1":
                raise _make_rate_limit_error()
            return [_FakeCompletionResponse("Xin "), _FakeCompletionResponse("chào")]

    settings = Settings(
        _env_file=None,
        llm_api_keys="fake_stream_key_1,fake_stream_key_2",
        database_url="postgresql://localhost:5433/db",
    )
    provider = OpenAICompatibleProvider(settings=settings, cooldown_seconds=60.0)
    provider._create_client = lambda api_key: FakeStreamClient(api_key)

    tokens = list(provider.stream_chat([{"role": "user", "content": "Test stream"}]))
    assert "".join(tokens) == "Xin chào"
    assert used_keys == ["fake_stream_key_1", "fake_stream_key_2"]


def test_key_pool_exhausted_raises_error_after_one_pass():
    attempts = []

    class Always429Client:
        def __init__(self, api_key: str):
            self.api_key = api_key
            self.chat = type("Chat", (), {"completions": self})

        def create(self, model, messages, **kwargs):
            attempts.append(self.api_key)
            raise _make_rate_limit_error()

    settings = Settings(
        _env_file=None,
        llm_api_keys="fake_k1,fake_k2,fake_k3",
        database_url="postgresql://localhost:5433/db",
    )
    provider = OpenAICompatibleProvider(settings=settings, cooldown_seconds=60.0)
    provider._create_client = lambda api_key: Always429Client(api_key)

    with pytest.raises(openai.RateLimitError):
        provider.chat([{"role": "user", "content": "Test exhausted"}])

    # Tried each key at most once (no infinite retry)
    assert attempts == ["fake_k1", "fake_k2", "fake_k3"]

    # Immediate next call while all keys are in cooldown raises without calling API again
    with pytest.raises(RuntimeError, match="cooldown"):
        provider.chat([{"role": "user", "content": "Still cooling down"}])
    assert len(attempts) == 3


def test_key_pool_recovers_after_cooldown():
    fail_first_key = {"flag": True}
    used_keys = []

    class RecoverableClient:
        def __init__(self, api_key: str):
            self.api_key = api_key
            self.chat = type("Chat", (), {"completions": self})

        def create(self, model, messages, **kwargs):
            used_keys.append(self.api_key)
            if self.api_key == "fake_r1" and fail_first_key["flag"]:
                raise _make_rate_limit_error()
            return _FakeCompletionResponse(f"ok:{self.api_key}")

    settings = Settings(
        _env_file=None,
        llm_api_keys="fake_r1,fake_r2",
        database_url="postgresql://localhost:5433/db",
    )
    provider = OpenAICompatibleProvider(settings=settings, cooldown_seconds=0.05)
    provider._create_client = lambda api_key: RecoverableClient(api_key)

    assert provider.chat([{"role": "user", "content": "1"}]) == "ok:fake_r2"
    fail_first_key["flag"] = False
    time.sleep(0.06)

    # Now r1 is out of cooldown and eligible again if r2 fails
    provider._mark_key_cooldown(1, 2)
    assert provider.chat([{"role": "user", "content": "2"}]) == "ok:fake_r1"


def test_llm_chat_and_stream_enforce_30s_timeout_without_hanging():
    captured_timeouts = []
    call_count = {"chat": 0, "stream": 0}

    class HangingGroqClient:
        def __init__(self, api_key: str):
            self.api_key = api_key
            self.chat = type("Chat", (), {"completions": self})

        def create(self, model, messages, stream=False, timeout=None, **kwargs):
            captured_timeouts.append(timeout)
            if stream:
                call_count["stream"] += 1
            else:
                call_count["chat"] += 1
            request = httpx.Request("POST", "https://api.groq.com/openai/v1/chat/completions")
            raise openai.APITimeoutError(request=request)

    settings = Settings(
        _env_file=None,
        llm_api_keys="fake_timeout_key_1",
        database_url="postgresql://localhost:5433/db",
    )
    assert settings.llm_timeout_seconds == 30.0

    provider = OpenAICompatibleProvider(settings=settings)
    provider._create_client = lambda api_key: HangingGroqClient(api_key)

    with pytest.raises(TimeoutError, match="30s"):
        provider.chat([{"role": "user", "content": "Xin chào"}])

    with pytest.raises(TimeoutError, match="30s"):
        list(provider.stream_chat([{"role": "user", "content": "Xin chào"}]))

    # Passed 30s timeout and did NOT retry fallback model on timeout
    assert captured_timeouts == [30.0, 30.0]
    assert call_count == {"chat": 1, "stream": 1}
