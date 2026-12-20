"""Hủy bàn phải đối chiếu trạng thái mới nhất (đổi giờ/hủy qua email ngoài phiên)."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from services.chat_engine import ChatEngine


class FakeExecutor:
    def __init__(self, latest):
        self.latest = latest
        self.cancel_calls = 0

    def execute(self, tool_name, arguments):
        if tool_name == "lookup_booking":
            return {"status": "success", "booking": dict(self.latest)}
        if tool_name == "cancel_booking":
            self.cancel_calls += 1
            return {"status": "success", "booking": dict(self.latest, status="CANCELLED")}
        return {"status": "error", "message": "unknown tool"}


def _engine(latest):
    executor = FakeExecutor(latest)
    return ChatEngine(tool_executor=executor, force_mock_llm=True), executor


LATEST = {
    "booking_code": "uuid-1",
    "short_code": "WNFYJ7",
    "status": "CONFIRMED",
    "date": "2027-01-02",
    "time": "18:00",
    "party_size": 2,
    "table_number": "01",
    "zone_name": "Tầng 1 - Sảnh Chính",
}


def test_cancel_with_old_date_after_email_reschedule_does_not_cancel():
    engine, executor = _engine(LATEST)
    result = engine._cancel_booking_verified(
        {"booking_code": "WNFYJ7", "phone": "0901234567", "requested_date": "2026-12-27"},
        session_id="s1",
    )
    assert result["status"] == "date_mismatch"
    assert executor.cancel_calls == 0
    assert result["booking"]["date"] == "2027-01-02"


def test_cancel_already_cancelled_via_email_does_not_cancel_again():
    engine, executor = _engine(dict(LATEST, status="CANCELLED"))
    result = engine._cancel_booking_verified(
        {"booking_code": "WNFYJ7", "phone": "0901234567", "requested_date": None},
        session_id="s2",
    )
    assert result["status"] == "already_cancelled"
    assert executor.cancel_calls == 0


def test_cancel_without_date_cancels_latest_and_returns_details():
    engine, executor = _engine(LATEST)
    result = engine._cancel_booking_verified(
        {"booking_code": "WNFYJ7", "phone": "0901234567", "requested_date": None},
        session_id="s3",
    )
    assert result["status"] == "success"
    assert executor.cancel_calls == 1
    detail = ChatEngine._format_booking_detail(result["booking"])
    assert "WNFYJ7" in detail and "02/01/2027" in detail and "18:00" in detail
