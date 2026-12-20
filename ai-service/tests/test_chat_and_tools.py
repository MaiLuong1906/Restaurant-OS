import re
import pytest
import uuid
import json
from main import app
from tools.backend_adapter import MockBackendAdapter
from tools.executor import ToolExecutor
from services.logger import ChatLogger
from services.chat_engine import ChatEngine, VOUCHER_ENABLED

def test_chat_invalid_session_id():
    from fastapi.testclient import TestClient
    client = TestClient(app)
    response = client.post("/api/v1/chat", json={"session_id": "not-a-uuid", "message": "hello"})
    assert response.status_code == 400
    assert "UUID" in response.json()["detail"]

def test_chat_stream_sse_events():
    engine = ChatEngine(force_mock_llm=True)
    session_id = str(uuid.uuid4())
    events = list(engine.process_chat_stream(session_id, "Có bàn sân vườn tối nay không?"))
    assert len(events) >= 2
    event_names = [e["event"] for e in events]
    assert "done" in event_names

def test_backend_adapter_dedup():
    adapter = MockBackendAdapter()
    res1 = adapter.create_booking(
        name="Nguyễn Văn An",
        phone="0901234567",
        date="2026-11-22",
        time="19:00",
        party_size=4,
        table_id="TB-01"
    )
    code1 = res1["booking"]["booking_code"]

    res2 = adapter.create_booking(
        name="Nguyễn Văn An",
        phone="0901234567",
        date="2026-11-22",
        time="19:00",
        party_size=4,
        table_id="TB-01"
    )
    code2 = res2["booking"]["booking_code"]
    assert code1 == code2, "Deduplication failed: same booking parameters produced different booking codes"

def test_backend_adapter_vouchers():
    adapter = MockBackendAdapter()
    vouchers = adapter.get_voucher(phone="0901234567")
    assert vouchers["status"] == "success"
    assert len(vouchers["vouchers"]) >= 1

    redeem_res = adapter.redeem_voucher("PHOCO10", "PC-123456")
    assert redeem_res["status"] == "success"
    assert redeem_res["discount_vnd"] == 50000

    # Double redeem check
    redeem_res2 = adapter.redeem_voucher("PHOCO10", "PC-123456")
    assert redeem_res2["status"] == "failed"

def test_feedback_logging():
    from fastapi.testclient import TestClient
    client = TestClient(app)
    session_id = str(uuid.uuid4())
    res = client.post("/api/v1/chat/feedback", json={
        "session_id": session_id,
        "rating": 5,
        "note": "AI trả lời rất nhanh và chính xác"
    })
    assert res.status_code == 200
    assert res.json()["status"] == "success"

def test_feedback_invalid_rating():
    from fastapi.testclient import TestClient
    client = TestClient(app)
    session_id = str(uuid.uuid4())
    res = client.post("/api/v1/chat/feedback", json={
        "session_id": session_id,
        "rating": 6
    })
    assert res.status_code == 400

def test_phone_hashing_privacy():
    phone = "0901234567"
    hashed = ChatLogger.hash_phone(phone)
    assert hashed != phone
    assert len(hashed) == 64
    assert ChatLogger.hash_phone(None) is None

def test_tool_decision_extracts_explicit_date_and_table():
    import datetime
    future_dm = (datetime.date.today() + datetime.timedelta(days=2)).strftime("%d/%m")
    future_iso = (datetime.date.today() + datetime.timedelta(days=2)).strftime("%Y-%m-%d")
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision(
        f"Đặt bàn 2 người ngày {future_dm} lúc 19h, bàn TB-01, tên Huy, SĐT 0912345678"
    )
    assert decision is not None
    assert decision["name"] == "create_booking"
    args = decision["arguments"]
    assert args["date"] == future_iso
    assert args["time"] == "19:00"
    assert args["party_size"] == 2
    assert args["table_id"] == "TB-01"
    assert args["name"] == "Huy"
    assert args["phone"] == "0912345678"

def test_multi_turn_booking_slot_carry_over():
    import datetime
    future_dm = (datetime.date.today() + datetime.timedelta(days=2)).strftime("%d/%m")
    future_iso = (datetime.date.today() + datetime.timedelta(days=2)).strftime("%Y-%m-%d")
    adapter = MockBackendAdapter()
    executor = ToolExecutor(adapter=adapter)
    engine = ChatEngine(tool_executor=executor, force_mock_llm=True)
    session_id = str(uuid.uuid4())

    # Lượt 1: khách cung cấp số người, ngày, giờ
    events_turn1 = list(engine.process_chat_stream(session_id, f"Tôi muốn đặt bàn 2 người ngày {future_dm} lúc 19h"))
    event_names_1 = [e["event"] for e in events_turn1]
    assert "booking_card" not in event_names_1
    assert "done" in event_names_1

    # Lượt 2: khách chỉ cung cấp bàn, tên, SĐT (không nhắc lại ngày/giờ/số người)
    events_turn2 = list(engine.process_chat_stream(session_id, "TB-01, tên Huy, SĐT 0912345678"))
    event_names_2 = [e["event"] for e in events_turn2]
    assert "booking_card" in event_names_2, "Lượt 2 phải gộp slot từ lượt 1 và phát booking_card"

    booking_event = next(e for e in events_turn2 if e["event"] == "booking_card")
    booking_data = json.loads(booking_event["data"])
    assert booking_data["date"] == future_iso
    assert booking_data["time"] == "19:00"
    assert booking_data["party_size"] == 2
    assert booking_data["table_id"] == "TB-01"
    assert booking_data["name"] == "Huy"

    # Kiểm tra AI không hỏi lại ngày/giờ/số người ở lượt 2
    text_turn2 = "\n".join(e["data"] for e in events_turn2 if e["event"] == "text")
    assert "?" not in text_turn2

def test_multi_turn_menu_history_carry_over():
    captured_messages = []

    class FakeLLMProvider:
        def chat(self, messages, model=None):
            captured_messages.append(list(messages))
            return "Dạ ngoài Phở Bò Tái 75.000 VND bạn vừa hỏi, quán còn có Bún Chả Hà Nội 65.000 VND cũng rất ngon ạ!"

    adapter = MockBackendAdapter()
    executor = ToolExecutor(adapter=adapter)
    engine = ChatEngine(llm_provider=FakeLLMProvider(), tool_executor=executor)
    session_id = str(uuid.uuid4())

    # Lượt 1: hỏi giá phở bò
    list(engine.process_chat_stream(session_id, "Phở bò tái giá bao nhiêu?"))
    # Lượt 2: hỏi câu nối tiếp phụ thuộc ngữ cảnh lượt 1
    events_turn2 = list(engine.process_chat_stream(session_id, "Còn món nào tương tự?"))

    assert len(captured_messages) == 2
    turn2_llm_messages = captured_messages[1]
    roles = [m["role"] for m in turn2_llm_messages]
    # Phải có history của lượt 1 (user + assistant) trước tin nhắn user của lượt 2
    assert roles.count("user") >= 2
    assert "assistant" in roles
    assert any("Phở bò tái giá bao nhiêu?" in m["content"] for m in turn2_llm_messages if m["role"] == "user")
    assert any(e["event"] == "dish_card" for e in events_turn2)

def test_mock_create_booking_without_table_id_returns_needs_table_selection():
    adapter = MockBackendAdapter()
    res = adapter.create_booking(
        name="Huy",
        phone="0912345678",
        date="2026-11-25",
        time="19:00",
        party_size=2,
        table_id=""
    )
    assert res["status"] == "needs_table_selection"
    assert len(res["available_tables"]) >= 1
    assert "booking" not in res

def test_single_turn_booking_without_table_id_asks_for_table_selection():
    adapter = MockBackendAdapter()
    executor = ToolExecutor(adapter=adapter)
    engine = ChatEngine(tool_executor=executor, force_mock_llm=True)
    session_id = str(uuid.uuid4())

    events = list(
        engine.process_chat_stream(
            session_id,
            "Đặt bàn 2 người tối nay lúc 19h, tên Huy, SĐT 0912345678"
        )
    )
    event_names = [e["event"] for e in events]
    assert "booking_card" not in event_names, "Không được phát booking_card khi khách chưa chọn bàn"
    full_text = "\n".join(e["data"] for e in events if e["event"] == "text")
    assert "bàn trống" in full_text.lower() or "chọn bàn" in full_text.lower()


def test_cancel_booking_failure_does_not_claim_success():
    class FailingCancelAdapter(MockBackendAdapter):
        def cancel_booking(self, booking_code: str, phone: str, idempotency_key=None):
            return {
                "is_mock": False,
                "status": "failed",
                "message": "Số điện thoại không khớp với thông tin đặt bàn",
            }

    executor = ToolExecutor(adapter=FailingCancelAdapter())
    engine = ChatEngine(tool_executor=executor, force_mock_llm=True)
    session_id = str(uuid.uuid4())

    events = list(engine.process_chat_stream(session_id, "Hủy bàn mã PC-999 giúp mình SĐT 0900000000"))
    text_chunks = [e["data"] for e in events if e["event"] == "text"]
    combined = " ".join(text_chunks)
    assert "không khớp" in combined
    assert "đã hoàn lại" not in combined.lower()


def test_cancel_booking_does_not_leak_across_sessions():
    adapter = MockBackendAdapter()
    executor = ToolExecutor(adapter=adapter)
    engine = ChatEngine(tool_executor=executor, force_mock_llm=True)

    session_a = str(uuid.uuid4())
    session_b = str(uuid.uuid4())

    # Guest A books a table in session_a
    events_a = list(
        engine.process_chat_stream(
            session_a,
            "Đặt bàn 2 người tối nay lúc 19h, bàn TB-01, tên An, SĐT 0901234567",
        )
    )
    assert any(e["event"] == "booking_card" for e in events_a)

    # Guest B in session_b tries to cancel without providing a code
    decision_b = engine._simulate_tool_decision("Hủy bàn tôi vừa đặt", session_id=session_b)
    assert decision_b is None, "Không được lấy booking_code/phone của session_a sang session_b"

    events_b = list(engine.process_chat_stream(session_b, "Hủy bàn tôi vừa đặt"))
    text_b = " ".join(e["data"] for e in events_b if e["event"] == "text")
    assert "mã đặt bàn" in text_b.lower()
    assert "0901234567" not in text_b


def test_extract_voucher_code_avoids_common_words_and_handles_filler():
    engine = ChatEngine(force_mock_llm=True)

    assert engine._extract_voucher_code("Cho mình xin code khuyến mãi") is None
    assert engine._extract_voucher_code("cho minh xin code giam gia") is None
    assert engine._extract_voucher_code("co code nao khong") is None
    assert engine._extract_voucher_code("Do you have any discount code today?") is None

    assert engine._extract_voucher_code("Áp mã voucher PHOCO10") == "PHOCO10"
    assert engine._extract_voucher_code("Áp mã GIAM50XYZ") == "GIAM50XYZ"
    assert engine._extract_voucher_code("Dùng code PHOCO10") == "PHOCO10"


def test_chat_endpoint_rate_limit_blocks_31st_message(monkeypatch):
    from fastapi.testclient import TestClient
    from sse_starlette.sse import AppStatus
    import main as app_main

    AppStatus.should_exit_event = None
    app_main.session_rate_limiter.reset()

    def _fast_stream(session_id: str, message: str):
        yield {"event": "text", "data": "Dạ xin chào quý khách!"}
        yield {"event": "done", "data": json.dumps({"status": "completed", "session_id": session_id})}

    monkeypatch.setattr(app_main.chat_engine, "process_chat_stream", _fast_stream)

    sid = str(uuid.uuid4())
    with TestClient(app_main.app) as client:
        for i in range(30):
            resp = client.post("/api/v1/chat", json={"session_id": sid, "message": f"Tin nhắn {i + 1}"})
            assert resp.status_code == 200
            assert "event: error" not in resp.text

        # 31st message within 1 minute must be blocked with friendly Vietnamese message
        resp_11 = client.post("/api/v1/chat", json={"session_id": sid, "message": "Tin nhắn 31"})
        assert resp_11.status_code == 200
        assert "event: error" in resp_11.text
        assert "Quý khách nhắn hơi nhanh" in resp_11.text
        assert "Traceback" not in resp_11.text


def test_chat_endpoint_timeout_returns_friendly_error_event(monkeypatch):
    import time as _time
    from fastapi.testclient import TestClient
    from sse_starlette.sse import AppStatus
    import main as app_main
    from config import Settings

    AppStatus.should_exit_event = None
    app_main.session_rate_limiter.reset()

    def _hanging_stream(session_id: str, message: str):
        _time.sleep(0.3)
        yield {"event": "text", "data": "Should never arrive"}

    monkeypatch.setattr(app_main.chat_engine, "process_chat_stream", _hanging_stream)
    monkeypatch.setattr(
        app_main,
        "get_settings",
        lambda: Settings(_env_file=None, chat_endpoint_timeout_seconds=0.05),
    )

    sid = str(uuid.uuid4())
    with TestClient(app_main.app) as client:
        resp = client.post("/api/v1/chat", json={"session_id": sid, "message": "Câu hỏi bị treo"})
    assert resp.status_code == 200
    assert "event: error" in resp.text
    assert "vui lòng thử lại" in resp.text.lower()
    assert "TimeoutError" not in resp.text
    assert "Traceback" not in resp.text


def test_chat_engine_logs_latency_ms_in_tool_calls_meta():
    from services.logger import ChatLogger

    logger = ChatLogger(database_url="postgresql://invalid:5439/none")
    logger._memory_messages.clear()
    engine = ChatEngine(chat_logger=logger, force_mock_llm=True)

    sid = str(uuid.uuid4())
    events = list(engine.process_chat_stream(sid, "Quán có wifi không?"))
    assert any(e["event"] == "done" for e in events)

    recorded = logger._memory_messages.get(sid, [])
    assistant_entries = [m for m in recorded if m["role"] == "assistant"]
    assert len(assistant_entries) == 1
    entry = assistant_entries[0]
    assert isinstance(entry.get("latency_ms"), int)
    assert entry["latency_ms"] >= 0
    meta_items = [tc["_meta"] for tc in (entry.get("tool_calls") or []) if isinstance(tc, dict) and "_meta" in tc]
    assert len(meta_items) == 1
    assert meta_items[0]["latency_ms"] == entry["latency_ms"]


def test_extract_party_size_sums_adults_and_children():
    engine = ChatEngine(force_mock_llm=True)

    assert engine._extract_slots_from_message("2 người lớn 2 trẻ em")["party_size"] == 4
    assert engine._extract_slots_from_message("3 người lớn 2 trẻ em")["party_size"] == 5
    assert engine._extract_slots_from_message("2 trẻ em")["party_size"] == 2
    assert engine._extract_slots_from_message("4 người")["party_size"] == 4
    assert engine._extract_slots_from_message("đoàn 20 người lúc 7h")["party_size"] == 20


def test_extract_date_parses_dd_thang_mm_formats():
    import datetime

    engine = ChatEngine(force_mock_llm=True)
    current_year = datetime.date.today().year

    assert engine._extract_slots_from_message("21 tháng 12 lúc 7h tối")["date"] == f"{current_year:04d}-12-21"
    assert engine._extract_slots_from_message("21 thang 12")["date"] == f"{current_year:04d}-12-21"
    assert engine._extract_slots_from_message("ngày 5 tháng 1 năm 2027")["date"] == "2027-01-05"


def test_extract_customer_name_keeps_digits_inside_words():
    engine = ChatEngine(force_mock_llm=True)

    s1 = engine._extract_slots_from_message("tên Khách Test E2E, SĐT 0901234567")
    assert s1["name"] == "Khách Test E2E"
    assert s1["phone"] == "0901234567"

    s2 = engine._extract_slots_from_message("tên An, SĐT 0901234567")
    assert s2["name"] == "An"
    assert s2["phone"] == "0901234567"

    s3 = engine._extract_slots_from_message("tên An 0901234567")
    assert s3["name"] == "An"
    assert s3["phone"] == "0901234567"


def test_extract_party_size_includes_infants_em_be():
    engine = ChatEngine(force_mock_llm=True)

    assert engine._extract_slots_from_message("đặt bàn 2 người lớn 1 trẻ em 1 em bé")["party_size"] == 4
    assert engine._extract_slots_from_message("2 nguoi lon 1 tre em 1 em be")["party_size"] == 4


def test_extract_phone_with_spaces_or_separators():
    engine = ChatEngine(force_mock_llm=True)

    slots = engine._extract_slots_from_message("tên Nguyễn Văn A, SĐT 0901 234 567")
    assert slots["name"] == "Nguyễn Văn A"
    assert slots["phone"] == "0901234567"


def test_extract_phone_with_plus84_prefix():
    engine = ChatEngine(force_mock_llm=True)

    slots = engine._extract_slots_from_message("tên An, SĐT +84901234567")
    assert slots["name"] == "An"
    assert slots["phone"] == "0901234567"


def test_cancel_intent_ignores_keyword_inside_customer_name():
    engine = ChatEngine(force_mock_llm=True)

    msg = "đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test Hủy, SĐT 0901234567"
    assert engine._is_cancel_intent(msg.lower()) is False
    decision = engine._simulate_tool_decision(msg, update_state=False)
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["name"] == "Test Hủy"
    assert engine._is_cancel_intent("hủy bàn mã 00000000-0000-0000-0000-000000000000") is True


def test_extract_party_size_vietnamese_word_numbers():
    engine = ChatEngine(force_mock_llm=True)

    assert engine._extract_slots_from_message("đặt bàn cho hai người lớn")["party_size"] == 2
    assert engine._extract_slots_from_message("ba người lớn hai trẻ em")["party_size"] == 5
    assert engine._extract_slots_from_message("một khách")["party_size"] == 1
    assert engine._extract_slots_from_message("bốn người")["party_size"] == 4


def test_extract_customer_name_strips_intro_phrases():
    engine = ChatEngine(force_mock_llm=True)

    s1 = engine._extract_slots_from_message("đặt bàn 21/12 lúc 19:00 cho 2 người, tên tôi là An, SĐT 0901234567")
    assert s1["name"] == "An"
    assert s1["phone"] == "0901234567"

    s2 = engine._extract_slots_from_message("tôi tên là Lan, SĐT 0901234567")
    assert s2["name"] == "Lan"

    s3 = engine._extract_slots_from_message("mình là Minh, SĐT 0901234567")
    assert s3["name"] == "Minh"


def test_booking_code_query_returns_last_booking_code():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "757a8349-581f-4043-8c0e-af8be305d094",
        "date": "2026-12-21",
        "time": "19:00",
        "party_size": 2,
        "phone": "0901234567",
        "name": "Test A",
    }

    assert engine._simulate_tool_decision("mã đặt bàn của tôi là gì", session_id=sid, update_state=False) is None
    events = list(engine.process_chat_stream(sid, "mã đặt bàn của tôi là gì"))
    text = "\n".join(e["data"] for e in events if e["event"] == "text")
    assert "757a8349-581f-4043-8c0e-af8be305d094" in text


def test_weekend_date_not_auto_assigned():
    engine = ChatEngine(force_mock_llm=True)

    slots = engine._extract_slots_from_message("đặt bàn cuối tuần này lúc 19:00 cho 2 người")
    assert "date" not in slots
    assert slots["time"] == "19:00"
    assert slots["party_size"] == 2
    assert engine._simulate_tool_decision("đặt bàn cuối tuần này lúc 19:00 cho 2 người", update_state=False) is None


def test_extract_phone_with_bare_84_prefix():
    engine = ChatEngine(force_mock_llm=True)

    slots = engine._extract_slots_from_message("đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 84901234567")
    assert slots["name"] == "An"
    assert slots["phone"] == "0901234567"


def test_extract_phone_with_0084_prefix():
    engine = ChatEngine(force_mock_llm=True)

    slots = engine._extract_slots_from_message("đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0084901234567")
    assert slots["name"] == "An"
    assert slots["phone"] == "0901234567"


def test_extract_name_from_change_name_phrase():
    engine = ChatEngine(force_mock_llm=True)

    slots = engine._extract_slots_from_message("đổi tên thành Bình, chọn Bàn 01")
    assert slots["name"] == "Bình"


def test_resolve_table_id_by_name():
    engine = ChatEngine(force_mock_llm=True)
    tables = [
        {"table_id": "58a0e2a0-6797-4f96-a135-7b619ded6992", "name": "Bàn 01 (Tầng 1 - Sảnh Chính)"},
        {"table_id": "cae692e0-cb71-4235-a110-df1b63ecef3e", "name": "Bàn 04 (Tầng 1 - Sảnh Chính)"},
    ]

    assert engine._resolve_table_id_by_name("đổi tên thành Bình, chọn Bàn 01", tables) == "58a0e2a0-6797-4f96-a135-7b619ded6992"
    assert engine._resolve_table_id_by_name("chọn bàn 4", tables) == "cae692e0-cb71-4235-a110-df1b63ecef3e"
    assert engine._resolve_table_id_by_name("Chọn Bàn 02", tables) is None


def test_extract_name_keeps_trailing_digit_without_breaking_phone():
    engine = ChatEngine(force_mock_llm=True)

    s1 = engine._extract_slots_from_message("dùng voucher PHOCO10 đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test Voucher 2, SĐT 0901234567")
    assert s1["name"] == "Test Voucher 2"
    assert s1["phone"] == "0901234567"

    s2 = engine._extract_slots_from_message("tên An 0901234567")
    assert s2["name"] == "An"
    assert s2["phone"] == "0901234567"


def test_reschedule_booking_intent_triggers_cancel_and_rebook():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
        "last_booking_snapshot": {
            "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "table_id": "Bàn 02 (Tầng 1 - Sảnh Chính)",
            "phone": "0901234567",
        },
        "last_booking_cancelled": False,
        "date": "2026-12-21",
        "time": "19:00",
        "party_size": 2,
        "name": "An",
        "phone": "0901234567",
        "table_id": "f9807f70-fb48-4e6a-86ad-6d5f5f2fc2d8",
    }

    assert engine._is_reschedule_booking_intent("đổi giờ đặt bàn vừa đặt sang 20:00") is True
    decision = engine._simulate_tool_decision("đổi giờ đặt bàn vừa đặt sang 20:00", session_id=sid, update_state=False)
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["time"] == "20:00"
    assert decision.get("reschedule_cancel_code") == "6e61a8d6-576f-4d56-9aac-bc1021438ab2"


def test_extract_booking_code_from_lookup_message():
    engine = ChatEngine(force_mock_llm=True)

    msg = "kiểm tra bàn tôi đã đặt, mã là 11111111-2222-3333-4444-555555555555"
    assert engine._extract_booking_code_from_message(msg) == "11111111-2222-3333-4444-555555555555"
    sid = str(uuid.uuid4())
    events = list(engine.process_chat_stream(sid, msg))
    text = "\n".join(e["data"] for e in events if e["event"] == "text")
    assert "11111111-2222-3333-4444-555555555555" in text
    assert "0979880454" in text
    assert "vui lòng cung cấp **mã đặt bàn**" not in text.lower()


def test_add_party_size_delta_triggers_reschedule_to_three():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
        "last_booking_snapshot": {
            "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "table_id": "Bàn 02 (Tầng 1 - Sảnh Chính)",
            "phone": "0901234567",
        },
        "last_booking_cancelled": False,
        "date": "2026-12-21",
        "time": "19:00",
        "party_size": 2,
        "name": "An",
        "phone": "0901234567",
        "table_id": "f9807f70-fb48-4e6a-86ad-6d5f5f2fc2d8",
    }

    decision = engine._simulate_tool_decision("thêm 1 người nữa", session_id=sid, update_state=False)
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["party_size"] == 3
    assert decision.get("reschedule_cancel_code") == "6e61a8d6-576f-4d56-9aac-bc1021438ab2"
    assert decision.get("party_size_increased") is True


def test_allergy_qualifier_not_counted_and_passed_as_note():
    engine = ChatEngine(force_mock_llm=True)
    msg = "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, có 1 người dị ứng đậu phộng"
    slots = engine._extract_slots_from_message(msg)
    assert slots.get("party_size") == 2
    assert "đậu phộng" in (slots.get("note") or "").lower()

    sid = str(uuid.uuid4())
    decision = engine._simulate_tool_decision(msg, session_id=sid, update_state=False)
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["party_size"] == 2
    assert "đậu phộng" in (decision["arguments"].get("note") or "").lower()


def test_extract_name_and_phone_from_combined_change_message():
    engine = ChatEngine(force_mock_llm=True)
    msg = "đổi tên và SĐT thành Bình, 0907654321"
    slots = engine._extract_slots_from_message(msg)
    assert slots.get("name") == "Bình"
    assert slots.get("phone") == "0907654321"


def test_cancel_date_mismatch_does_not_cancel_session_booking():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
        "last_booking_snapshot": {
            "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "table_id": "Bàn 02 (Tầng 1 - Sảnh Chính)",
            "phone": "0901234567",
        },
        "last_booking_cancelled": False,
        "date": "2026-12-21",
        "time": "19:00",
        "party_size": 2,
        "name": "An",
        "phone": "0901234567",
    }

    decision = engine._simulate_tool_decision("hủy bàn 22/12", session_id=sid, update_state=False)
    assert decision is None
    events = list(engine.process_chat_stream(sid, "hủy bàn 22/12"))
    text = "\n".join(e["data"] for e in events if e["event"] == "text")
    assert "mã đặt bàn" in text.lower()
    assert engine._session_slots[sid]["last_booking_cancelled"] is False


def test_relative_time_shift_later_and_earlier():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._extract_relative_time_shift_minutes("lùi lại 1 tiếng") == 60
    assert engine._shift_hhmm("19:00", 60) == "20:00"
    assert engine._extract_relative_time_shift_minutes("đặt sớm hơn 1 tiếng") == -60
    assert engine._shift_hhmm("19:00", -60) == "18:00"


def test_cancel_and_rebook_in_single_message():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
        "last_booking_snapshot": {
            "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "table_id": "Bàn 02 (Tầng 1 - Sảnh Chính)",
            "name": "An",
            "phone": "0901234567",
        },
        "last_booking_cancelled": False,
        "date": "2026-12-21",
        "time": "19:00",
        "party_size": 2,
        "name": "An",
        "phone": "0901234567",
        "table_id": "f9807f70-fb48-4e6a-86ad-6d5f5f2fc2d8",
    }

    decision = engine._simulate_tool_decision("hủy bàn này và đặt lại lúc 20:00", session_id=sid, update_state=False)
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["time"] == "20:00"
    assert decision.get("reschedule_cancel_code") == "6e61a8d6-576f-4d56-9aac-bc1021438ab2"


def test_subtract_party_size_delta_triggers_reschedule_to_one():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
        "last_booking_snapshot": {
            "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "table_id": "Bàn 02 (Tầng 1 - Sảnh Chính)",
            "name": "An",
            "phone": "0901234567",
        },
        "last_booking_cancelled": False,
        "date": "2026-12-21",
        "time": "19:00",
        "party_size": 2,
        "name": "An",
        "phone": "0901234567",
        "table_id": "f9807f70-fb48-4e6a-86ad-6d5f5f2fc2d8",
    }

    slots = engine._extract_slots_from_message("bớt 1 người")
    assert slots.get("party_size_delta") == -1
    decision = engine._simulate_tool_decision("bớt 1 người", session_id=sid, update_state=False)
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["party_size"] == 1
    assert decision.get("reschedule_cancel_code") == "6e61a8d6-576f-4d56-9aac-bc1021438ab2"


def test_missing_dish_nutrition_attribute_states_no_info():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    events = list(engine.process_chat_stream(sid, "món phở bò có bao nhiêu calo"))
    text = "\n".join(e["data"] for e in events if e["event"] == "text")
    assert "chưa có thông tin" in text.lower()
    assert "calo" in text.lower()
    assert not re.search(r'\b\d{2,4}\s*(?:calo|kcal)\b', text.lower())


def test_cancel_intent_recognizes_booking_loanword():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_cancel_intent("hủy giúp tôi booking lúc 19:00") is True
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
        "last_booking_snapshot": {
            "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "table_id": "Bàn 02 (Tầng 1 - Sảnh Chính)",
            "name": "An",
            "phone": "0901234567",
        },
        "last_booking_cancelled": False,
        "phone": "0901234567",
    }
    decision = engine._simulate_tool_decision("hủy giúp tôi booking lúc 19:00", session_id=sid, update_state=False)
    assert decision is not None
    assert decision["name"] == "cancel_booking"
    assert decision["arguments"]["booking_code"] == "6e61a8d6-576f-4d56-9aac-bc1021438ab2"


def test_ingredient_inclusion_vs_allergy_exclusion():
    engine = ChatEngine(force_mock_llm=True)
    inc = engine._simulate_tool_decision("món nào có đậu phộng", session_id=str(uuid.uuid4()), update_state=False)
    assert inc is not None
    assert inc["name"] == "search_menu"
    assert inc["arguments"]["diet_preference"] is None
    assert inc.get("include_ingredient") == "đậu phộng"

    exc = engine._simulate_tool_decision("mình dị ứng đậu phộng, quán có món nào an toàn?", session_id=str(uuid.uuid4()), update_state=False)
    assert exc is not None
    assert exc["name"] == "search_menu"
    assert exc["arguments"]["diet_preference"] == "đậu phộng"
    assert exc.get("include_ingredient") is None


def test_relative_time_shift_hours_and_minutes():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._extract_relative_time_shift_minutes("lùi lại 1 tiếng 30 phút") == 90
    assert engine._shift_hhmm("19:00", 90) == "20:30"
    assert engine._extract_relative_time_shift_minutes("lùi lại 1 tiếng rưỡi") == 90
    assert engine._extract_relative_time_shift_minutes("đặt sớm hơn 1 tiếng 30 phút") == -90
    assert engine._shift_hhmm("19:00", -90) == "17:30"


@pytest.mark.skipif(not VOUCHER_ENABLED, reason="voucher hidden 09/12, re-enable with VOUCHER_ENABLED")
def test_voucher_info_query_calls_get_voucher():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    decision = engine._simulate_tool_decision("voucher PHOCO10 dùng được cho đơn bao nhiêu", session_id=sid, update_state=False)
    assert decision is not None
    assert decision["name"] == "get_voucher"


def test_confirm_extra_booking_short_affirmative():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_confirm_extra_booking_intent("đúng rồi", has_pending_extra=True) is True
    assert engine._is_confirm_extra_booking_intent("đúng rồi", has_pending_extra=False) is False


def test_price_range_filter_extracts_min_and_max():
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision("món nào từ 40.000 đến 60.000", session_id=str(uuid.uuid4()), update_state=False)
    assert decision is not None
    assert decision["name"] == "search_menu"
    assert decision.get("budget_min") == 40000
    assert decision["arguments"].get("budget_max") == 60000
    assert decision.get("strict_over") is False
    assert decision.get("strict_under") is False


@pytest.mark.skipif(not VOUCHER_ENABLED, reason="voucher hidden 09/12, re-enable with VOUCHER_ENABLED")
def test_bare_voucher_code_triggers_get_voucher():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._extract_voucher_code("WELCOME15 dùng được cho đơn bao nhiêu") == "WELCOME15"
    decision = engine._simulate_tool_decision("WELCOME15 dùng được cho đơn bao nhiêu", session_id=str(uuid.uuid4()), update_state=False)
    assert decision is not None
    assert decision["name"] == "get_voucher"


def test_decline_extra_booking_cancels_pending_and_keeps_original():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_decline_extra_booking_intent("thôi không cần nữa") is True
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
        "last_booking_snapshot": {
            "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "table_id": "Bàn 02 (Tầng 1 - Sảnh Chính)",
            "phone": "0901234567",
        },
        "last_booking_cancelled": False,
        "pending_extra_booking": {
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "name": "An",
            "phone": "0901234567",
        },
    }
    decision = engine._simulate_tool_decision("thôi không cần nữa", session_id=sid, update_state=True)
    assert decision is None
    assert "pending_extra_booking" not in engine._session_slots[sid]
    assert engine._session_slots[sid].get("declined_extra_booking") is True


def test_table_capacity_availability_infers_party_size():
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision(
        "bàn 6 chỗ còn trống không lúc 19:00 ngày 21/12",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert decision is not None
    assert decision["name"] == "check_table_availability"
    assert decision["arguments"]["party_size"] == 6
    assert decision["arguments"]["time"] == "19:00"


def test_decline_extra_booking_polite_no_thanks():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_decline_extra_booking_intent("không, cảm ơn") is True
    assert engine._is_decline_extra_booking_intent("không cảm ơn") is True


def test_confirm_extra_booking_with_named_table():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_confirm_extra_booking_intent("đúng rồi, chọn bàn 01", has_pending_extra=True) is True
    assert engine._is_confirm_extra_booking_intent("đúng rồi, không cần nữa", has_pending_extra=True) is False


def test_reschedule_date_from_x_to_y_extracts_target_date():
    engine = ChatEngine(force_mock_llm=True)
    slots = engine._extract_slots_from_message("đổi bàn 21/12 sang 22/12")
    assert slots.get("date") == "2026-12-22"


def test_any_table_phrase_with_full_info_auto_picks_table():
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"].get("table_id")


def test_confirm_extra_booking_overrides_party_size():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    engine._session_slots[sid] = {
        "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
        "last_booking_snapshot": {
            "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "table_id": "TB-01",
            "phone": "0901234567",
        },
        "last_booking_cancelled": False,
        "pending_extra_booking": {
            "date": "2026-12-21",
            "time": "19:00",
            "party_size": 2,
            "name": "An",
            "phone": "0901234567",
        },
    }
    decision = engine._simulate_tool_decision(
        "đúng rồi, đặt thêm 1 bàn cho 4 người",
        session_id=sid,
        update_state=False,
    )
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["party_size"] == 4


def test_reschedule_time_from_x_to_y_extracts_target_time():
    engine = ChatEngine(force_mock_llm=True)
    slots = engine._extract_slots_from_message("đổi giờ 19:00 sang 20:00 ngày 21/12")
    assert slots.get("time") == "20:00"
    assert slots.get("date") == "2026-12-21"


def test_any_table_phrase_empty_table_variant():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_any_table_phrase("bàn nào trống thì lấy bàn đó") is True


def test_confirm_extra_booking_overrides_date_and_time():
    engine = ChatEngine(force_mock_llm=True)
    for msg, key, expected in [
        ("đúng rồi, đặt thêm 1 bàn lúc 20:00", "time", "20:00"),
        ("đúng rồi, đặt thêm 1 bàn ngày 22/12", "date", "2026-12-22"),
    ]:
        sid = str(uuid.uuid4())
        engine._session_slots[sid] = {
            "last_booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
            "last_booking_snapshot": {
                "booking_code": "6e61a8d6-576f-4d56-9aac-bc1021438ab2",
                "date": "2026-12-21",
                "time": "19:00",
                "party_size": 2,
                "table_id": "TB-01",
                "phone": "0901234567",
            },
            "last_booking_cancelled": False,
            "pending_extra_booking": {
                "date": "2026-12-21",
                "time": "19:00",
                "party_size": 2,
                "name": "An",
                "phone": "0901234567",
            },
        }
        decision = engine._simulate_tool_decision(msg, session_id=sid, update_state=False)
        assert decision is not None
        assert decision["name"] == "create_booking"
        assert decision["arguments"][key] == expected


def test_any_table_variants_do_not_trigger_availability_only():
    engine = ChatEngine(force_mock_llm=True)
    for phrase in [
        "bàn nào còn trống thì lấy",
        "cứ lấy bàn nào trống",
        "lấy đại 1 bàn trống",
    ]:
        assert engine._is_any_table_phrase(phrase) is True
        assert engine._is_availability_check_intent(phrase) is False


def test_decline_extra_booking_generalized_negatives():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_decline_extra_booking_intent("không, để sau đi") is True
    assert engine._is_decline_extra_booking_intent("để sau nhé") is True


def test_oversized_party_fresh_session_warns_capacity():
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 8 người, tên An, SĐT 0901234567",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert decision is not None
    assert decision["name"] == "check_table_availability"
    assert decision.get("oversized_party_warning") is True
    assert decision.get("has_prior_booking") is False


def test_any_table_tuy_ban_chon_ban():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_any_table_phrase("tùy bạn chọn bàn") is True


def test_english_month_day_date_extraction():
    engine = ChatEngine(force_mock_llm=True)
    slots = engine._extract_slots_from_message("book a table for 2 on Dec 21 at 7pm and how much is the beef pho")
    assert slots.get("date") == "2026-12-21"
    assert slots.get("time") == "19:00"
    assert slots.get("party_size") == 2


def test_english_outdoor_seating_returns_english_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    events = list(engine.process_chat_stream(str(uuid.uuid4()), "do you have outdoor seating"))
    text = "\n".join(e["data"] for e in events if e["event"] == "text").lower()
    assert "outdoor seating" in text
    assert "0979880454" in text


def test_english_name_extraction_and_any_table_nho_ban_chon():
    engine = ChatEngine(force_mock_llm=True)
    slots = engine._extract_slots_from_message(
        "book a table for 2 on December 21 at 7pm, my name is An, phone 0901234567, any table is fine"
    )
    assert slots.get("name") == "An"
    assert slots.get("phone") == "0901234567"
    assert slots.get("date") == "2026-12-21"
    assert slots.get("time") == "19:00"
    assert slots.get("party_size") == 2
    assert engine._is_any_table_phrase("nhờ bạn chọn bàn") is True


def test_turn1_named_table_resolves_for_create_booking():
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision(
        "đặt bàn 31/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, chọn Bàn 01",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert decision is not None
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["date"] == "2026-12-31"
    assert decision["arguments"]["table_id"] != ""


def test_english_under_price_menu_query():
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision(
        "which dishes are under 50000",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert decision is not None
    assert decision["name"] == "search_menu"
    assert decision["arguments"]["budget_max"] == 50000
    assert decision.get("strict_under") is True


def test_english_policy_fallbacks_private_room_pets_wifi():
    engine = ChatEngine(force_mock_llm=True)
    ev1 = list(engine.process_chat_stream(str(uuid.uuid4()), "do you have a private room"))
    t1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "private" in t1 and "0979880454" in t1

    ev2 = list(engine.process_chat_stream(str(uuid.uuid4()), "do you allow pets"))
    t2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "pet" in t2 and "0979880454" in t2

    ev3 = list(engine.process_chat_stream(str(uuid.uuid4()), "is there free wifi"))
    t3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "phoco2026" in t3 and "wi-fi" in t3


def test_any_table_quan_chon_ban_giup():
    engine = ChatEngine(force_mock_llm=True)
    assert engine._is_any_table_phrase("quán chọn bàn giúp mình") is True
    assert engine._is_any_table_phrase("nhà hàng chọn giúp 1 bàn") is True


def test_english_between_price_range_menu_query():
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision(
        "show me dishes between 40000 and 60000",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert decision is not None
    assert decision["name"] == "search_menu"
    assert decision.get("budget_min") == 40000
    assert decision["arguments"]["budget_max"] == 60000
    assert decision.get("strict_over") is False
    assert decision.get("strict_under") is False


def test_english_reschedule_from_to_date_extraction():
    engine = ChatEngine(force_mock_llm=True)
    msg = "change my booking from Dec 21 to Dec 22"
    assert engine._is_reschedule_booking_intent(msg.lower()) is True
    slots = engine._extract_slots_from_message(msg)
    assert slots.get("date") == "2026-12-22"


def test_english_unmatched_policy_kids_menu_cake_smoking():
    engine = ChatEngine(force_mock_llm=True)
    for q in ["do you have a kids menu", "can I bring my own cake", "do you have a smoking area"]:
        events = list(engine.process_chat_stream(str(uuid.uuid4()), q))
        text = "\n".join(e["data"] for e in events if e["event"] == "text").lower()
        assert "0979880454" in text
        assert "sorry" in text
        assert not any(e["event"] == "dish_card" for e in events)


def test_english_set_menu_and_opening_hours_fallbacks():
    engine = ChatEngine(force_mock_llm=True)
    ev1 = list(engine.process_chat_stream(str(uuid.uuid4()), "do you have a set menu"))
    t1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "set menu" in t1 and "0979880454" in t1
    assert not any(e["event"] == "dish_card" for e in ev1)

    ev2 = list(engine.process_chat_stream(str(uuid.uuid4()), "what time do you open"))
    t2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "10:00" in t2 and "22:30" in t2


def test_english_vegetarian_sets_chay_diet_preference():
    engine = ChatEngine(force_mock_llm=True)
    decision = engine._simulate_tool_decision(
        "do you have vegetarian dishes",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert decision is not None
    assert decision["name"] == "search_menu"
    assert decision["arguments"]["diet_preference"] == "chay"


@pytest.mark.skipif(not VOUCHER_ENABLED, reason="voucher hidden 09/12, re-enable with VOUCHER_ENABLED")
def test_english_voucher_check_without_booking_asks_booking_code():
    engine = ChatEngine(force_mock_llm=True)
    events = list(engine.process_chat_stream(str(uuid.uuid4()), "can I use PHOCO10"))
    text = "\n".join(e["data"] for e in events if e["event"] == "text").lower()
    assert "50,000" in text
    assert "booking code" in text
    assert any(e["event"] == "voucher_card" for e in events)


def test_english_special_menus_lunch_dessert_breakfast():
    engine = ChatEngine(force_mock_llm=True)
    for q in ["do you have a lunch menu", "do you have a dessert menu", "do you have a breakfast menu"]:
        events = list(engine.process_chat_stream(str(uuid.uuid4()), q))
        text = "\n".join(e["data"] for e in events if e["event"] == "text").lower()
        assert "0979880454" in text and "sorry" in text
        assert not any(e["event"] == "dish_card" for e in events)


def test_english_close_and_christmas_hours_fallbacks():
    engine = ChatEngine(force_mock_llm=True)
    for q in ["when do you close", "are you open on Christmas day"]:
        events = list(engine.process_chat_stream(str(uuid.uuid4()), q))
        text = "\n".join(e["data"] for e in events if e["event"] == "text").lower()
        assert "10:00" in text and "22:30" in text


def test_english_availability_check_without_party_size():
    engine = ChatEngine(force_mock_llm=True)
    d1 = engine._simulate_tool_decision("is table 01 free on Dec 21 at 7pm", session_id=str(uuid.uuid4()), update_state=False)
    assert d1 is not None and d1["name"] == "check_table_availability"
    assert d1["arguments"]["date"] == "2026-12-21" and d1["arguments"]["time"] == "19:00"

    d2 = engine._simulate_tool_decision("are there any free tables on Dec 22 at 7pm", session_id=str(uuid.uuid4()), update_state=False)
    assert d2 is not None and d2["name"] == "check_table_availability"
    assert d2["arguments"]["date"] == "2026-12-22" and d2["arguments"]["time"] == "19:00"


def test_direct_booking_with_any_table_and_parking_keeps_create_booking():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe không",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d is not None
    assert d["name"] == "create_booking"
    assert "parking" in (d.get("extra_policy_topics") or [])


def test_meatless_vietnamese_query_maps_to_chay():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision("món nào không có thịt", session_id=str(uuid.uuid4()), update_state=False)
    assert d is not None
    assert d["name"] == "search_menu"
    assert d["arguments"]["diet_preference"] == "chay"


def test_which_tables_are_free_triggers_availability_check():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision(
        "which tables are free on Dec 21 at 7pm",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d is not None
    assert d["name"] == "check_table_availability"
    assert d["arguments"]["date"] == "2026-12-21"
    assert d["arguments"]["time"] == "19:00"


def test_khong_dung_thit_maps_to_chay():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision("có món nào không dùng thịt không", session_id=str(uuid.uuid4()), update_state=False)
    assert d is not None
    assert d["name"] == "search_menu"
    assert d["arguments"]["diet_preference"] == "chay"


def test_english_cancel_booking_replies_in_english():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    list(engine.process_chat_stream(sid, "đặt bàn 22/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"))
    ev = list(engine.process_chat_stream(sid, "cancel my booking on Dec 22"))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "cancelled" in txt


def test_english_what_is_my_booking_code_replies_in_english():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    ev1 = list(engine.process_chat_stream(sid, "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"))
    b_code = json.loads([e["data"] for e in ev1 if e["event"] == "booking_card"][0])["booking_code"]
    ev2 = list(engine.process_chat_stream(sid, "what is my booking code"))
    txt = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "your booking code is" in txt
    assert b_code.lower() in txt


def test_rau_cu_maps_to_chay():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision("món nào làm từ rau củ", session_id=str(uuid.uuid4()), update_state=False)
    assert d is not None
    assert d["name"] == "search_menu"
    assert d["arguments"]["diet_preference"] == "chay"


def test_english_booking_lookup_table_and_time():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    list(engine.process_chat_stream(sid, "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"))
    ev_tbl = list(engine.process_chat_stream(sid, "what is my table number"))
    t_tbl = "\n".join(e["data"] for e in ev_tbl if e["event"] == "text").lower()
    assert "table:" in t_tbl and "21/12/2026" in t_tbl

    ev_time = list(engine.process_chat_stream(sid, "what time is my booking"))
    t_time = "\n".join(e["data"] for e in ev_time if e["event"] == "text").lower()
    assert "19:00" in t_time and "booking details" in t_time


def test_direct_booking_with_deposit_and_payment_card_topics():
    engine = ChatEngine(force_mock_llm=True)
    d1 = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, có cần đặt cọc không",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d1 is not None and d1["name"] == "create_booking" and "deposit" in (d1.get("extra_policy_topics") or [])

    d2 = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có nhận thanh toán thẻ không",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d2 is not None and d2["name"] == "create_booking" and "payment_card" in (d2.get("extra_policy_topics") or [])


def test_english_direct_booking_with_deposit_replies_english():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do I need a deposit",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "no deposit" in txt and "0 vnd" in txt
    assert any(e["event"] == "booking_card" for e in ev)


def test_lam_tu_rau_maps_to_chay():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision("món nào làm từ rau", session_id=str(uuid.uuid4()), update_state=False)
    assert d is not None and d["name"] == "search_menu" and d["arguments"]["diet_preference"] == "chay"


def test_what_table_did_i_book_lookup_in_english():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    list(engine.process_chat_stream(sid, "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"))
    ev = list(engine.process_chat_stream(sid, "what table did I book"))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "table:" in txt and "booking details" in txt


def test_booking_2_guests_plus_large_group_question_keeps_party_size_2():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, đoàn 10 người thì sao",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d is not None
    assert d["name"] == "create_booking"
    assert d["arguments"]["party_size"] == 2
    assert "large_group" in (d.get("extra_policy_topics") or [])


def test_english_direct_booking_with_wifi_replies_english_wifi():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there free wifi",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "wi-fi" in txt and "phoco2026" in txt and "về wifi" not in txt


def test_singular_vegetable_maps_to_chay():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision("are there any vegetable dishes", session_id=str(uuid.uuid4()), update_state=False)
    assert d is not None and d["name"] == "search_menu" and d["arguments"]["diet_preference"] == "chay"


def test_what_date_is_my_booking_lookup():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    list(engine.process_chat_stream(sid, "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"))
    ev = list(engine.process_chat_stream(sid, "what date is my booking"))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "21/12/2026" in txt and "booking details" in txt


def test_hypothetical_party_size_does_not_add_to_booking_party_size():
    engine = ChatEngine(force_mock_llm=True)
    for n in [4, 6, 8]:
        d = engine._simulate_tool_decision(
            f"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi {n} người thì sao",
            session_id=str(uuid.uuid4()),
            update_state=False,
        )
        assert d is not None
        assert d["name"] == "create_booking"
        assert d["arguments"]["party_size"] == 2
        assert d.get("hypothetical_party_size") == n


def test_english_direct_booking_with_parking_replies_english_parking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have parking",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "parking" in txt and "50m" in txt and "về chỗ để xe" not in txt


def test_direct_booking_with_dish_price_attaches_extra_menu_tool():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò giá bao nhiêu",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d is not None
    assert d["name"] == "create_booking"
    assert d.get("extra_menu_tool") is not None
    assert d["extra_menu_tool"]["name"] == "search_menu"


def test_on_what_date_did_i_book_lookup():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    list(engine.process_chat_stream(sid, "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"))
    ev = list(engine.process_chat_stream(sid, "on what date did I book"))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "21/12/2026" in txt and "booking details" in txt


def test_english_hypothetical_party_size_does_not_override_booking():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision(
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if we are 6 people",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d is not None
    assert d["name"] == "create_booking"
    assert d["arguments"]["party_size"] == 2
    assert d.get("hypothetical_party_size") == 6


def test_english_direct_booking_with_private_room_replies_english():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a private room",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "private room" in txt and "0979880454" in txt and "về phòng riêng" not in txt


def test_direct_booking_with_cheapest_dish_attaches_superlative():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào rẻ nhất",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "món rẻ nhất" in txt and "vnd" in txt


def test_direct_booking_with_pet_policy_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có cho mang thú cưng vào không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "thú cưng" in txt and "0979880454" in txt


def test_when_did_i_make_my_reservation_lookup():
    engine = ChatEngine(force_mock_llm=True)
    sid = str(uuid.uuid4())
    list(engine.process_chat_stream(sid, "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"))
    ev = list(engine.process_chat_stream(sid, "when did I make my reservation"))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "21/12/2026" in txt and "booking details" in txt


def test_english_hypothetical_of_us_parsed():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision(
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if there are 4 of us",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d is not None
    assert d["name"] == "create_booking"
    assert d["arguments"]["party_size"] == 2
    assert d.get("hypothetical_party_size") == 4


def test_vn_khong_gian_rieng_maps_to_private_room():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có không gian riêng cho đoàn không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "10–50" in txt and "0979880454" in txt


def test_english_superlative_cheapest_and_most_expensive_after_booking():
    engine = ChatEngine(force_mock_llm=True)
    ev1 = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, which dish is the cheapest",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "cheapest item" in txt1 and "vnd" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, what is the most expensive dish",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "most expensive item" in txt2 and "vnd" in txt2


def test_english_bring_my_dog_maps_to_pet_policy():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I bring my dog",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "pet policy" in txt and "0979880454" in txt and "về thú cưng" not in txt


def test_vn_khu_vuc_rieng_maps_to_private_room():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vực riêng cho đoàn không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "10–50" in txt and "0979880454" in txt


def test_en_separate_area_maps_to_private_room():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a separate area for groups",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "private room" in txt and "10–50" in txt and "0979880454" in txt


def test_vn_phong_vip_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng VIP không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "chưa có thông tin" in txt and "phòng vip" in txt and "0979880454" in txt


def test_vn_mon_nao_mac_nhat_maps_to_most_expensive():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào mắc nhất",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "món đắt nhất" in txt and "vnd" in txt


def test_policy_clause_party_size_excluded_from_booking():
    engine = ChatEngine(force_mock_llm=True)
    for clause in ["quán có phòng riêng cho 10 người không", "quán có bàn vip cho 4 người không"]:
        d = engine._simulate_tool_decision(
            f"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, {clause}",
            session_id=str(uuid.uuid4()),
            update_state=False,
        )
        assert d is not None
        assert d["name"] == "create_booking"
        assert d["arguments"]["party_size"] == 2


def test_en_vip_table_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a VIP table",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "vip" in txt and "0979880454" in txt and "về phòng" not in txt


def test_comparative_menu_price_in_direct_booking():
    engine = ChatEngine(force_mock_llm=True)
    d1 = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào mắc hơn Phở Bò",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d1 is not None and d1["extra_menu_tool"]["compare_op"] == "more_expensive"
    d2 = engine._simulate_tool_decision(
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào rẻ hơn Bún Chả",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d2 is not None and d2["extra_menu_tool"]["compare_op"] == "cheaper"


def test_direct_booking_with_spice_question_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có cay không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "độ cay" in txt and "0979880454" in txt


def test_direct_booking_with_calorie_question_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có bao nhiêu calo",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "calo" in txt and "0979880454" in txt


def test_en_vip_table_for_8_people_does_not_override_party_size():
    engine = ChatEngine(force_mock_llm=True)
    d = engine._simulate_tool_decision(
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a VIP table for 8 people",
        session_id=str(uuid.uuid4()),
        update_state=False,
    )
    assert d is not None
    assert d["name"] == "create_booking"
    assert d["arguments"]["party_size"] == 2


def test_en_is_bun_cha_spicy_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Bun Cha spicy",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "spiciness" in txt and "0979880454" in txt


def test_vn_sugar_question_after_booking_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có đường không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "đường" in txt and "0979880454" in txt


def test_en_gluten_free_question_after_booking_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Pho Bo gluten-free",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "gluten" in txt and "0979880454" in txt


def test_vn_tra_mang_cau_sweetness_grounded_in_description():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có ngọt không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "ngọt dịu mát" in txt


def test_peanut_allergy_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có chứa đậu phộng không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "đậu phộng" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Bun Cha contain peanuts",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "peanut" in txt2 and "0979880454" in txt2


def test_vn_nem_lui_meat_type_replies_no_info_and_hotline():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi làm từ thịt gì",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "loại thịt" in txt and "0979880454" in txt


def test_vn_bai_do_o_to_maps_to_parking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bãi đỗ ô tô không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "50m" in txt and "ô tô" in txt


def test_en_car_park_maps_to_parking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a car park",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "car parking" in txt and "50m" in txt and "về chỗ để xe" not in txt


def test_en_is_tra_mang_cau_sweet_grounded():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Tra Mang Cau sweet",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "sweetness" in txt and "ngọt dịu mát" in txt


def test_nem_lui_peanut_dipping_sauce_grounded_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có chứa đậu phộng không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "tương chấm đậu phộng" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Nem Lui contain peanuts",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "peanut dipping sauce" in txt2 and "0979880454" in txt2


def test_onion_info_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hành không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "hành" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo contain onions",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "onion" in txt2 and "0979880454" in txt2


def test_en_what_is_the_address_after_booking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is the address",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "12 hang be" in txt and "về địa chỉ" not in txt


def test_nem_lui_peanut_sauce_and_dipping_sauce_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có tương đậu phộng không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "tương chấm đậu phộng" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Nem Lui come with peanut sauce",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "peanut dipping sauce" in txt2 and "0979880454" in txt2

    engine3 = ChatEngine(force_mock_llm=True)
    ev3 = list(engine3.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234569, bàn nào cũng được, món Nem Lụi chấm gì",
    ))
    txt3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "tương chấm đậu phộng" in txt3 and "0979880454" in txt3


def test_herbs_info_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau thơm không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "rau thơm" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have herbs",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "herbs" in txt2 and "0979880454" in txt2


def test_bicycle_parking_unknown_after_booking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe đạp không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "xe đạp" in txt and "0979880454" in txt and "xe máy miễn phí" not in txt


def test_dipping_sauce_nem_lui_and_pho_bo_after_booking():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi chấm tương gì",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "tương chấm đậu phộng" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234568, bàn nào cũng được, món Phở Bò có nước chấm không",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "nước chấm" in txt2 and "0979880454" in txt2


def test_payment_cash_and_transfer_unknown_after_booking():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I pay in cash",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "cash payment" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234568, bàn nào cũng được, quán có nhận thanh toán chuyển khoản không",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "chuyển khoản" in txt2 and "0979880454" in txt2


def test_ice_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có đá không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "đá" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Tra Mang Cau have ice",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "ice" in txt2 and "0979880454" in txt2


def test_chili_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có ớt không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "ớt" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have chili",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "chili" in txt2 and "0979880454" in txt2


def test_outdoor_seating_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn ngoài trời không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "ngoài trời" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, do you have outdoor seating",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "outdoor seating" in txt2 and "0979880454" in txt2


def test_garden_seating_unknown_after_booking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có sân vườn không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "ngoài trời" in txt and "0979880454" in txt


def test_hanh_tay_onion_unknown_after_booking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hành tây không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "hành" in txt and "0979880454" in txt


def test_window_table_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn gần cửa sổ không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "cửa sổ" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, do you have window tables",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "window tables" in txt2 and "0979880454" in txt2


def test_khu_vuon_and_ngoai_vuon_unknown_after_booking():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vườn không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "ngoài trời" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234568, bàn nào cũng được, quán có chỗ ngồi ngoài vườn không",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "ngoài trời" in txt2 and "0979880454" in txt2


def test_shallots_onion_unknown_after_booking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have shallots",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "onions" in txt and "0979880454" in txt


def test_quiet_table_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn yên tĩnh không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "yên tĩnh" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, do you have quiet tables",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "quiet tables" in txt2 and "0979880454" in txt2


def test_kids_seating_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho trẻ em không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "trẻ em" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, do you have kids tables",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "kids tables" in txt2 and "0979880454" in txt2

    engine3 = ChatEngine(force_mock_llm=True)
    ev3 = list(engine3.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234569, bàn nào cũng được, quán có ghế trẻ em không",
    ))
    txt3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "trẻ em" in txt3 and "0979880454" in txt3


def test_co_vuon_khong_unknown_after_booking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có vườn không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "ngoài trời" in txt and "0979880454" in txt


def test_hanh_kho_onion_unknown_after_booking():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có hành khô không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "hành" in txt and "0979880454" in txt


def test_bar_seating_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn quầy bar không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "quầy bar" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, do you have bar seating",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "bar seating" in txt2 and "0979880454" in txt2


def test_wheelchair_access_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho người khuyết tật không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "khuyết tật" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, do you have wheelchair accessible tables",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "wheelchair" in txt2 and "0979880454" in txt2


def test_garlic_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có tỏi không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "tỏi" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have garlic",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "garlic" in txt2 and "0979880454" in txt2


def test_ginger_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có gừng không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "gừng" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have ginger",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "ginger" in txt2 and "0979880454" in txt2


def test_lemongrass_info_grounded_nem_lui_and_unknown_dishes():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có sả không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "nướng sả" in txt1 and "chưa ghi rõ" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Nem Lui have lemongrass",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "lemongrass" in txt2 and "does not specify" not in txt2

    engine3 = ChatEngine(force_mock_llm=True)
    ev3 = list(engine3.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234569, bàn nào cũng được, món Phở Bò có sả không",
    ))
    txt3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "sả" in txt3 and "0979880454" in txt3


def test_secondary_table_for_8_not_overwriting_party_size_en():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 8 people",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    cards = [json.loads(e["data"]) for e in ev if e["event"] == "booking_card"]
    assert len(cards) == 1 and cards[0]["party_size"] == 2
    assert "6 guests" in txt and "0979880454" in txt


def test_secondary_table_8_seats_vn():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn 8 chỗ không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    cards = [json.loads(e["data"]) for e in ev if e["event"] == "booking_card"]
    assert len(cards) == 1 and cards[0]["party_size"] == 2
    assert "6 chỗ" in txt and "0979880454" in txt


def test_cilantro_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau mùi không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "rau mùi" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have cilantro",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "cilantro" in txt2 and "0979880454" in txt2


def test_cinnamon_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có quế không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "quế" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have cinnamon",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "cinnamon" in txt2 and "0979880454" in txt2


def test_star_anise_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hồi không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "hồi" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have star anise",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "star anise" in txt2 and "0979880454" in txt2


def test_basil_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "húng quế" in txt1 and "0979880454" in txt1
    assert "thành phần quế" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have basil",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "basil" in txt2 and "0979880454" in txt2


def test_perilla_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có tía tô không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "tía tô" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have perilla",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "perilla" in txt2 and "0979880454" in txt2


def test_basil_and_cinnamon_dual_question_hu4():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế và quế không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "húng quế" in txt and "thành phần quế" in txt and "0979880454" in txt


def test_bean_sprouts_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có giá đỗ không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "giá đỗ" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have bean sprouts",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "bean sprouts" in txt2 and "0979880454" in txt2


def test_lime_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có chanh không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "chanh" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have lime",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "lime" in txt2 and "0979880454" in txt2


def test_secondary_table_30_guests_vn_hx1():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho 30 người không",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    cards = [json.loads(e["data"]) for e in ev if e["event"] == "booking_card"]
    assert len(cards) == 1 and cards[0]["party_size"] == 2
    assert "6 chỗ" in txt and "0979880454" in txt


def test_dual_ingredient_questions_ia1_ia3():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế và tía tô không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "húng quế" in txt1 and "tía tô" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234568, bàn nào cũng được, món Phở Bò có giá đỗ và chanh không",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "giá đỗ" in txt2 and "thành phần chanh" in txt2 and "0979880454" in txt2


def test_fish_sauce_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có nước mắm không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "nước mắm" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have fish sauce",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "fish sauce" in txt2 and "0979880454" in txt2


def test_fresh_greens_info_after_booking_bun_cha_vs_others():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có rau sống không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "bún chả" in txt1 and "rau sống" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234568, bàn nào cũng được, món Phở Bò có rau sống không",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "rau sống" in txt2 and "0979880454" in txt2


def test_pickled_veg_info_unknown_after_booking_vn_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có dưa góp không",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "dưa góp" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Bun Cha have pickled vegetables",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "pickled vegetables" in txt2 and "0979880454" in txt2


def test_round47_dipping_sauce_standalone_vi_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Bún Chả chấm với nước chấm gì?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "nước chấm truyền thống" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "Nem Lụi chấm với gì?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "tương chấm đậu phộng" in txt2 and "dị ứng" in txt2

    engine3 = ChatEngine(force_mock_llm=True)
    ev3 = list(engine3.process_chat_stream(str(uuid.uuid4()), "what dipping sauce comes with Bun Cha?"))
    txt3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "traditional dipping sauce" in txt3


def test_round47_charcoal_info_standalone_vi_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Bún Chả nướng bằng than hoa phải không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "có ạ" in txt1 and "than hoa" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "Phở Bò có nướng than hoa không?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "0979880454" in txt2 and "có ạ" not in txt2

    engine3 = ChatEngine(force_mock_llm=True)
    ev3 = list(engine3.process_chat_stream(str(uuid.uuid4()), "is the Bun Cha grilled over charcoal?"))
    txt3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "yes" in txt3 and "charcoal" in txt3


def test_round47_fresh_greens_and_pickled_veg_en_guards():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "does Bun Cha have fresh herbs?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "yes" in txt1 and "rau sống" in txt1 and "does not specify" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "does Pho Bo have fresh greens?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "0979880454" in txt2 and "yes" not in txt2

    engine3 = ChatEngine(force_mock_llm=True)
    ev3 = list(engine3.process_chat_stream(str(uuid.uuid4()), "does Bun Cha come with pickled vegetables?"))
    txt3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "pickled vegetables" in txt3 and "0979880454" in txt3 and "vegetarian" not in txt3


def test_round47_dual_no_info_fish_sauce_and_pickled_veg():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(str(uuid.uuid4()), "Bún Chả có nước mắm và dưa góp không?"))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "nước mắm" in txt and "dưa góp" in txt and "0979880454" in txt


def test_round47_address_fallback_without_chunks_or_llm():
    engine = ChatEngine(force_mock_llm=True)
    engine.retriever.retrieve = lambda *a, **kw: []
    ev = list(engine.process_chat_stream(str(uuid.uuid4()), "quán ở đâu"))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "12 hàng bè" in txt and "10:00" in txt and "lấy voucher" not in txt


def test_round48_fresh_noodles_info_vi_and_en_with_guards():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Bún Chả có bún tươi không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "có ạ" in txt1 and "bún tươi" in txt1 and "chưa có dữ liệu" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "Phở Bò có bún tươi không?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "0979880454" in txt2 and "có ạ" not in txt2

    engine3 = ChatEngine(force_mock_llm=True)
    ev3 = list(engine3.process_chat_stream(str(uuid.uuid4()), "does Bun Cha come with fresh rice noodles?"))
    txt3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "yes" in txt3 and "fresh rice noodles" in txt3 and "does not" not in txt3

    engine4 = ChatEngine(force_mock_llm=True)
    ev4 = list(engine4.process_chat_stream(str(uuid.uuid4()), "does Pho Bo come with fresh rice noodles?"))
    txt4 = "\n".join(e["data"] for e in ev4 if e["event"] == "text").lower()
    assert "0979880454" in txt4 and "yes" not in txt4


def test_round48_fresh_noodles_does_not_false_trigger_on_bun_cha_alone():
    engine = ChatEngine(force_mock_llm=True)
    dec = engine._simulate_tool_decision("Bún Chả giá bao nhiêu?", session_id=str(uuid.uuid4()), update_state=False)
    assert dec is not None and dec["name"] == "search_menu"
    assert "fresh_noodles_info" not in (dec.get("extra_policy_topics") or [])


def test_round48_sugar_info_standalone_vi_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Cà Phê Muối có đường không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "đường" in txt1 and "0979880454" in txt1 and "lấy voucher" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "does Ca Phe Muoi have sugar?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "sugar" in txt2 and "0979880454" in txt2 and "yes" not in txt2


def test_round48_combo_charcoal_and_dipping_sauce_en_and_vi():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Bún Chả nướng bằng than hoa và chấm với nước chấm gì?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "than hoa" in txt1 and "nước chấm truyền thống" in txt1 and "0979880454" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "is the Bun Cha grilled over charcoal and what dipping sauce does it come with?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "charcoal" in txt2 and "traditional dipping sauce" in txt2 and "0979880454" not in txt2


def test_round49_booking_ingredient_hotline_guard_enforces_hotline_on_live_reply():
    # Simulate Groq live_reply mentioning ingredient without hotline 0979880454 (root cause of 13 cases in R47/R48)
    engine_vi = ChatEngine(force_mock_llm=True)
    engine_vi._generate_live_reply = lambda *a, **kw: "Đặt bàn thành công! Phở Bò hiện chưa ghi rõ có rau sống hay không."
    ev_vi = list(engine_vi.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau sống không",
    ))
    txt_vi = "\n".join(e["data"] for e in ev_vi if e["event"] == "text").lower()
    assert "rau sống" in txt_vi and "0979880454" in txt_vi

    engine_en = ChatEngine(force_mock_llm=True)
    engine_en._generate_live_reply = lambda *a, **kw: "Đặt bàn thành công! Món Phở Bò chưa ghi rõ có húng quế hay không."
    ev_en = list(engine_en.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234568, any table is fine, does Pho Bo have basil",
    ))
    txt_en = "\n".join(e["data"] for e in ev_en if e["event"] == "text").lower()
    assert "basil" in txt_en and "0979880454" in txt_en


def test_round49_salt_info_vi_and_en_with_dish_name_guard():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Cà Phê Muối có muối không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "có ạ" in txt1 and "muối" in txt1 and "chưa có dữ liệu" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "Trà Mãng Cầu có muối không?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "0979880454" in txt2 and "có ạ" not in txt2

    engine3 = ChatEngine(force_mock_llm=True)
    ev3 = list(engine3.process_chat_stream(str(uuid.uuid4()), "does the salt coffee contain salt?"))
    txt3 = "\n".join(e["data"] for e in ev3 if e["event"] == "text").lower()
    assert "yes" in txt3 and "salt" in txt3 and "does not specify" not in txt3

    # Guard: asking price or sugar of Cà Phê Muối must NOT trigger salt_info
    dec = engine1._simulate_tool_decision("Cà Phê Muối giá bao nhiêu?", session_id=str(uuid.uuid4()), update_state=False)
    assert "salt_info" not in (dec.get("extra_policy_topics") or [])


def test_round49_egg_info_vi_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Bún Chả có trứng không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "trứng" in txt1 and "0979880454" in txt1 and "có ạ" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "does Pho Bo contain egg?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "egg" in txt2 and "0979880454" in txt2 and "yes" not in txt2


def test_round49_dual_salt_and_sugar_vi_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Cà Phê Muối có muối và đường không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "có ạ" in txt1 and "muối" in txt1 and "đường" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "does the salt coffee have salt and sugar?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "yes" in txt2 and "salt" in txt2 and "sugar" in txt2 and "0979880454" in txt2


def test_round49_booking_with_salt_info():
    engine = ChatEngine(force_mock_llm=True)
    ev = list(engine.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn 02, Cà Phê Muối có muối không?",
    ))
    txt = "\n".join(e["data"] for e in ev if e["event"] == "text").lower()
    assert "muối" in txt and "có ạ" in txt


def test_round50_msg_info_does_not_trigger_sweetness_vi_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Bún Chả có bột ngọt không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "bột ngọt" in txt1 and "0979880454" in txt1 and "độ ngọt" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "does Bun Cha contain MSG?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "msg" in txt2 and "0979880454" in txt2 and "yes" not in txt2


def test_round50_shrimp_info_vi_and_en():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Nem Lụi có tôm không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "tôm" in txt1 and "0979880454" in txt1 and "có ạ" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "does Pho Bo contain shrimp?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "shrimp" in txt2 and "0979880454" in txt2 and "yes" not in txt2


def test_round50_milk_info_and_salt_coffee_regex_guard():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Cà Phê Muối có sữa không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "sữa" in txt1 and "0979880454" in txt1 and "có ạ" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "does the salt coffee contain milk?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "milk" in txt2 and "0979880454" in txt2 and "yes" not in txt2 and "contains **salt**" not in txt2


def test_round50_dual_sugar_and_salt_and_msg_egg():
    engine1 = ChatEngine(force_mock_llm=True)
    ev1 = list(engine1.process_chat_stream(str(uuid.uuid4()), "Trà Mãng Cầu có đường và muối không?"))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "đường" in txt1 and "muối" in txt1 and "0979880454" in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    ev2 = list(engine2.process_chat_stream(str(uuid.uuid4()), "does Bun Cha have MSG and egg?"))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "msg" in txt2 and "egg" in txt2 and "0979880454" in txt2


def test_round50_booking_with_msg_and_milk_hotline_guard():
    engine1 = ChatEngine(force_mock_llm=True)
    engine1._generate_live_reply = lambda *a, **kw: "Đặt bàn thành công! Bún Chả chưa ghi rõ có bột ngọt không."
    ev1 = list(engine1.process_chat_stream(
        str(uuid.uuid4()),
        "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn 02, Bún Chả có bột ngọt không?",
    ))
    txt1 = "\n".join(e["data"] for e in ev1 if e["event"] == "text").lower()
    assert "bột ngọt" in txt1 and "0979880454" in txt1 and "độ ngọt" not in txt1

    engine2 = ChatEngine(force_mock_llm=True)
    engine2._generate_live_reply = lambda *a, **kw: "Booking confirmed! We don't have details on whether Salt Coffee has milk."
    ev2 = list(engine2.process_chat_stream(
        str(uuid.uuid4()),
        "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, table 02, does the salt coffee contain milk?",
    ))
    txt2 = "\n".join(e["data"] for e in ev2 if e["event"] == "text").lower()
    assert "milk" in txt2 and "0979880454" in txt2


def test_relative_date_uses_asia_ho_chi_minh_at_0357_vn(monkeypatch):
    """03:57 VN on 2026-12-19 (= 20:57 UTC on 2026-12-18) must resolve today=2026-12-19, tomorrow=2026-12-20."""
    import datetime as dt
    from zoneinfo import ZoneInfo
    import services.chat_engine as ce

    utc_now = dt.datetime(2026, 12, 18, 20, 57, 0, tzinfo=dt.timezone.utc)
    vn_date = utc_now.astimezone(ZoneInfo("Asia/Ho_Chi_Minh")).date()
    assert vn_date == dt.date(2026, 12, 19)

    monkeypatch.setattr(ce, "_today_vn", lambda: vn_date)
    engine = ce.ChatEngine(force_mock_llm=True)
    slots_today = engine._extract_slots_from_message("đặt bàn hôm nay lúc 20:00")
    slots_tomorrow = engine._extract_slots_from_message("đặt bàn ngày mai lúc 20:00")
    assert slots_today.get("date") == "2026-12-19"
    assert slots_tomorrow.get("date") == "2026-12-20"


def test_location_card_emitted_only_when_address_present():
    """Asking address emits exactly 1 location_card with fixed payload; unrelated query emits 0."""
    import json
    from services.chat_engine import ChatEngine, LOCATION_CARD_PAYLOAD

    engine = ChatEngine(force_mock_llm=True)
    ev_addr = list(engine.process_chat_stream(str(uuid.uuid4()), "quán ở đâu"))
    loc_events = [e for e in ev_addr if e["event"] == "location_card"]
    assert len(loc_events) == 1
    assert json.loads(loc_events[0]["data"]) == LOCATION_CARD_PAYLOAD

    ev_other = list(engine.process_chat_stream(str(uuid.uuid4()), "xin chào"))
    assert [e for e in ev_other if e["event"] == "location_card"] == []
