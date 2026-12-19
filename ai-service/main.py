from fastapi import FastAPI, UploadFile, File, HTTPException, Request
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel
from sse_starlette.sse import EventSourceResponse
from typing import Optional, List, Dict, Any
import asyncio
import logging
import threading
import time
import json
import uuid

from config import get_settings
from services.chat_engine import ChatEngine, apply_final_text_guards
from services.logger import ChatLogger

logger = logging.getLogger(__name__)

RATE_LIMIT_ERROR_MESSAGE = "Quý khách nhắn hơi nhanh, vui lòng chờ giây lát ạ!"
ENDPOINT_TIMEOUT_ERROR_MESSAGE = "Dạ hệ thống đang xử lý hơi lâu, quý khách vui lòng thử lại sau giây lát ạ!"
GENERIC_ERROR_MESSAGE = "Rất tiếc, hệ thống tạm thời gặp trục trặc khi kết nối. Quý khách vui lòng thử lại sau giây lát ạ!"


class SessionRateLimiter:
    """In-memory sliding-window rate limiter per session_id (no external DB)."""

    def __init__(self, max_messages: int = 10, window_seconds: float = 60.0):
        self.max_messages = max_messages
        self.window_seconds = window_seconds
        self._timestamps: Dict[str, List[float]] = {}
        self._lock = threading.Lock()

    def allow(self, session_id: str, now: Optional[float] = None) -> bool:
        current = time.monotonic() if now is None else now
        cutoff = current - self.window_seconds
        with self._lock:
            history = [ts for ts in self._timestamps.get(session_id, []) if ts > cutoff]
            if len(history) >= self.max_messages:
                self._timestamps[session_id] = history
                return False
            history.append(current)
            self._timestamps[session_id] = history
            return True

    def reset(self) -> None:
        with self._lock:
            self._timestamps.clear()


_settings = get_settings()
session_rate_limiter = SessionRateLimiter(
    max_messages=_settings.rate_limit_max_messages,
    window_seconds=_settings.rate_limit_window_seconds,
)

app = FastAPI(
    title="Restaurant OS — AI Microservice",
    description="Voice-to-Order Whisper processing, Guest AI Chat (SSE + RAG + Booking Tools)",
    version="1.0.0"
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

chat_engine = ChatEngine()
chat_logger = ChatLogger()

class HealthResponse(BaseModel):
    status: str
    service: str
    version: str
    timestamp: float

class VoiceOrderResponse(BaseModel):
    success: bool
    raw_transcript: str
    extracted_items: list[dict]
    confidence: float

class ChatRequest(BaseModel):
    session_id: str
    message: str

class FeedbackRequest(BaseModel):
    session_id: str
    message_id: Optional[str] = None
    rating: int
    note: Optional[str] = None

@app.get("/health", response_model=HealthResponse)
async def health_check():
    return {
        "status": "healthy",
        "service": "ai-service",
        "version": "1.0.0",
        "timestamp": time.time()
    }

@app.post("/api/v1/voice/transcribe-order", response_model=VoiceOrderResponse)
async def transcribe_order(audio: UploadFile = File(...)):
    if not audio.filename:
        raise HTTPException(status_code=400, detail="Không tìm thấy file âm thanh")
    
    return {
        "success": True,
        "raw_transcript": "Cho 2 phở bò tái và 1 trà đá ít đường",
        "extracted_items": [
            {"dish_name": "Phở bò tái", "quantity": 2, "notes": ""},
            {"dish_name": "Trà đá", "quantity": 1, "notes": "ít đường"}
        ],
        "confidence": 0.96
    }

@app.post("/api/v1/chat")
async def chat_stream(req: ChatRequest):
    # Validate UUID
    try:
        uuid_obj = uuid.UUID(req.session_id)
    except ValueError:
        raise HTTPException(status_code=400, detail="session_id must be a valid UUID")

    session_key = str(uuid_obj)

    if not session_rate_limiter.allow(session_key):
        async def rate_limited_generator():
            yield {
                "event": "error",
                "data": RATE_LIMIT_ERROR_MESSAGE,
            }
            yield {
                "event": "done",
                "data": json.dumps({"status": "completed", "session_id": session_key}),
            }
        return EventSourceResponse(rate_limited_generator())

    async def event_generator():
        endpoint_timeout = get_settings().chat_endpoint_timeout_seconds
        deadline = time.monotonic() + endpoint_timeout
        stream_iter = chat_engine.process_chat_stream(session_key, req.message)
        sentinel = object()
        done_sent = False
        pending_cards = []

        def _next_item():
            return next(stream_iter, sentinel)

        def _prepare(item):
            # Chốt chặn cuối cho text; thẻ món bỏ ảnh base64 lớn để stream nhẹ,
            # widget tự dùng ảnh fallback khi imageUrl rỗng.
            if item["event"] == "text":
                return {"event": "text", "data": apply_final_text_guards(req.message, item["data"])}
            if item["event"] == "dish_card":
                try:
                    dish = json.loads(item["data"])
                    img = dish.get("imageUrl") or ""
                    if isinstance(img, str) and img.startswith("data:") and len(img) > 20000:
                        dish["imageUrl"] = None
                        return {"event": "dish_card", "data": json.dumps(dish, ensure_ascii=False)}
                except Exception:
                    pass
            return {"event": item["event"], "data": item["data"]}

        try:
            while True:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise asyncio.TimeoutError()
                item = await asyncio.wait_for(asyncio.to_thread(_next_item), timeout=remaining)
                if item is sentinel:
                    break
                if item["event"] in ("dish_card", "booking_card", "voucher_card", "location_card"):
                    # Phát text trước thẻ: khách thấy câu trả lời kể cả khi thẻ bị đứt giữa chừng
                    pending_cards.append(_prepare(item))
                    continue
                if item["event"] == "done":
                    for card in pending_cards:
                        yield card
                    pending_cards = []
                    done_sent = True
                yield _prepare(item)
                if item["event"] in ("text", "error"):
                    for card in pending_cards:
                        yield card
                    pending_cards = []
        except asyncio.TimeoutError:
            logger.warning("Chat endpoint timed out after %.1fs", endpoint_timeout)
            yield {
                "event": "error",
                "data": ENDPOINT_TIMEOUT_ERROR_MESSAGE,
            }
        except Exception as e:
            logger.error("Chat endpoint error: %s", type(e).__name__)
            yield {
                "event": "error",
                "data": GENERIC_ERROR_MESSAGE,
            }
        # Luôn kết thúc bằng done (kể cả timeout/lỗi) để client không treo trạng thái chờ.
        # Không dùng finally+yield: khi client ngắt kết nối, yield trong finally gây RuntimeError.
        if not done_sent:
            for card in pending_cards:
                yield card
            yield {
                "event": "done",
                "data": json.dumps({"status": "completed", "session_id": session_key}),
            }

    return EventSourceResponse(event_generator())

@app.post("/api/v1/chat/feedback")
async def chat_feedback(fb: FeedbackRequest):
    if fb.rating < 1 or fb.rating > 5:
        raise HTTPException(status_code=400, detail="Rating must be between 1 and 5")
    chat_logger.log_feedback(fb.session_id, fb.rating, fb.message_id, fb.note)
    return {"status": "success", "message": "Feedback recorded successfully"}

if __name__ == "__main__":
    import uvicorn
    uvicorn.run("main:app", host="0.0.0.0", port=8000, reload=True)
