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
from services.admin_analytics import (
    analyze_review_sentiment,
    forecast_ingredient_demand,
    optimize_weekly_schedule,
)
from services.chat_engine import ChatEngine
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
        return EventSourceResponse(rate_limited_generator())

    async def event_generator():
        endpoint_timeout = get_settings().chat_endpoint_timeout_seconds
        deadline = time.monotonic() + endpoint_timeout
        stream_iter = chat_engine.process_chat_stream(session_key, req.message)
        sentinel = object()

        def _next_item():
            return next(stream_iter, sentinel)

        try:
            while True:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise asyncio.TimeoutError()
                item = await asyncio.wait_for(asyncio.to_thread(_next_item), timeout=remaining)
                if item is sentinel:
                    break
                yield {
                    "event": item["event"],
                    "data": item["data"],
                }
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

    return EventSourceResponse(event_generator())

@app.post("/api/v1/chat/feedback")
async def chat_feedback(fb: FeedbackRequest):
    if fb.rating < 1 or fb.rating > 5:
        raise HTTPException(status_code=400, detail="Rating must be between 1 and 5")
    chat_logger.log_feedback(fb.session_id, fb.rating, fb.message_id, fb.note)
    return {"status": "success", "message": "Feedback recorded successfully"}

class SentimentAnalyzeRequest(BaseModel):
    rating_stars: int
    comment: Optional[str] = ""


class DemandForecastRequest(BaseModel):
    factor: str = "normal"
    horizon_days: int = 7
    items: List[Dict[str, Any]] = []


class ScheduleOptimizeRequest(BaseModel):
    staff_list: List[Dict[str, Any]] = []
    approved_leave_pairs: List[List[str]] = []
    dates: List[str] = []


@app.post("/api/v1/admin/sentiment-analyze")
async def admin_sentiment_analyze(req: SentimentAnalyzeRequest):
    return analyze_review_sentiment(req.rating_stars, req.comment)


@app.post("/api/v1/admin/demand-forecast")
async def admin_demand_forecast(req: DemandForecastRequest):
    return forecast_ingredient_demand(req.items, req.factor, req.horizon_days)


@app.post("/api/v1/admin/schedule-optimize")
async def admin_schedule_optimize(req: ScheduleOptimizeRequest):
    leave_pairs = [(p[0], p[1]) for p in req.approved_leave_pairs if len(p) == 2]
    return optimize_weekly_schedule(req.staff_list, leave_pairs, req.dates)


if __name__ == "__main__":
    import uvicorn
    uvicorn.run("main:app", host="0.0.0.0", port=8000, reload=True)
