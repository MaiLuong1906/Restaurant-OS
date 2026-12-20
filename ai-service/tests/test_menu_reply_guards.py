"""Chốt chặn gợi ý món: tối đa 3 món, khớp tên món trong câu hỏi."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from services.chat_engine import apply_final_text_guards
from tools.backend_adapter import MockBackendAdapter


def test_browse_menu_returns_at_most_three_dishes():
    result = MockBackendAdapter().search_menu("các món ngon ở quán")
    assert len(result["dishes"]) <= 3


def test_specific_dish_name_inside_question_matches():
    adapter = MockBackendAdapter()
    dishes = adapter._get_dishes_data()
    if not dishes:
        return
    name = dishes[0]["name"]
    result = adapter.search_menu(f"{name} giá bao nhiêu")
    assert any(d["name"] == name for d in result["dishes"])


def test_unknown_specific_dish_returns_empty_not_first_dishes():
    result = MockBackendAdapter().search_menu("món không tồn tại xyz giá bao nhiêu")
    assert result["dishes"] == []


def test_generic_what_is_good_question_returns_three_dishes():
    result = MockBackendAdapter().search_menu("Quán có món gì ngon?")
    assert len(result["dishes"]) == 3


def test_hotline_guard_appends_number_when_asked_and_missing():
    reply = apply_final_text_guards(
        "Quán mở cửa mấy giờ, số điện thoại bao nhiêu? Quán có chỗ để xe không?",
        "Quán mở cửa từ 10:00 đến 22:30 hàng ngày. Xe máy miễn phí trước cửa.",
    )
    assert "0979880454" in reply


def test_hotline_guard_skips_when_number_present_or_not_asked():
    present = apply_final_text_guards(
        "Số điện thoại của quán là gì?",
        "Hotline của quán là 0979 880 454 ạ.",
    )
    assert present.count("0979") == 1
    not_asked = apply_final_text_guards(
        "Quán mở cửa mấy giờ?",
        "Quán mở cửa từ 10:00 đến 22:30 hàng ngày.",
    )
    assert "0979880454" not in not_asked


def test_final_text_guard_strips_markdown_heading():
    reply = apply_final_text_guards(
        "Quán mở cửa mấy giờ?",
        "## 1. Địa chỉ & Giờ mở cửa\nQuán mở cửa từ 10:00 đến 22:30 hàng ngày.",
    )
    assert "##" not in reply
    assert "10:00" in reply


from services.chat_engine import (
    apply_booking_single_question_guard,
    allergy_safe_lead,
    apply_booking_single_question_guard,
    detect_declared_allergen,
)


def test_english_recommend_question_returns_three_dishes():
    result = MockBackendAdapter().search_menu("What dishes do you recommend?")
    assert len(result["dishes"]) == 3


def test_detect_declared_allergen_peanut_and_shrimp_paste():
    assert detect_declared_allergen("Tôi bị dị ứng đậu phộng, gợi ý món an toàn")[0] == "đậu phộng"
    assert detect_declared_allergen("Tôi dị ứng mắm tôm, ăn chả cá được không?")[0] == "mắm tôm"
    assert detect_declared_allergen("Quán có món gì ngon?") is None


def test_allergy_safe_lead_states_exclusion():
    lead = allergy_safe_lead(("đậu phộng", "peanut"), False)
    assert "đã loại" in lead and "đậu phộng" in lead


def test_booking_guard_asks_one_question_only():
    tables = [
        {"name": "Bàn 01 (Tầng 1)", "capacity": 4},
        {"name": "Bàn 04 (Tầng 1)", "capacity": 4},
        {"name": "Bàn 10 (Tầng 2)", "capacity": 4},
    ]
    reply = apply_booking_single_question_guard(
        "Có 3 bàn trống phù hợp: Bàn 01, Bàn 04, Bàn 10. Bạn muốn chọn bàn nào và cho mình tên, số điện thoại nhé?",
        tables, "19:00", 4, False,
    )
    assert "Bạn muốn chọn bàn nào" in reply
    assert "số điện thoại" not in reply
    assert "họ tên" not in reply


def test_final_guard_strips_demo_sample_claim():
    reply = apply_final_text_guards(
        "Gợi ý món cho 2 người",
        "Dạ AI tạm bận, đặt bàn trong bản demo chỉ là mẫu, chưa phải đặt thật. Bạn thử Bánh Cuốn nhé.",
    )
    assert "chưa phải đặt thật" not in reply
    assert "Bánh Cuốn" in reply


from services.chat_engine import dish_contains_allergen


def test_shrimp_paste_allergy_also_excludes_shrimp_dishes():
    assert dish_contains_allergen({"name": "Bánh Tôm Hồ Tây", "description": "Tôm tươi chiên giòn"}, "mắm tôm")
    assert dish_contains_allergen({"name": "Nộm Bò Khô", "description": "lạc rang"}, "đậu phộng")
    assert not dish_contains_allergen({"name": "Bánh Cuốn", "description": "hành phi"}, "đậu phộng")


from services.chat_engine import (
    append_policy_topics_text,
    dish_mentioned_in_message,
    is_abandon_booking_request,
    is_dish_suggestion_intent,
    normalize_vn_text,
    strip_booking_uuid_from_text,
    strip_party_size_question,
)

FAKE_UUID = "123e4567-e89b-12d3-a456-426614174000"


def test_normalize_vn_text_expands_abbreviations():
    assert normalize_vn_text("quan co mon j ngon ko") == "quan co mon gi ngon khong"
    assert normalize_vn_text("Quán có món gì ngon không") == "quan co mon gi ngon khong"


def test_dish_suggestion_intent_no_diacritics_and_two_intents():
    assert is_dish_suggestion_intent("quan co mon j ngon ko")
    assert is_dish_suggestion_intent("Quán mở cửa đến mấy giờ và có món gì ngon?")
    assert not is_dish_suggestion_intent("Quán mở cửa đến mấy giờ?")


def test_no_diacritic_abbrev_question_returns_three_dishes():
    result = MockBackendAdapter().search_menu("quan co mon j ngon ko")
    assert len(result["dishes"]) == 3


def test_append_policy_topics_adds_opening_hours_once():
    reply = append_policy_topics_text(
        "Bạn thử Bánh Cuốn nhé.", ["opening_hours"], False
    )
    assert "10:00" in reply and "22:30" in reply
    again = append_policy_topics_text(reply, ["opening_hours"], False)
    assert again.count("10:00") == 1


def test_strip_booking_uuid_from_confirm_and_cancel_text():
    confirm = strip_booking_uuid_from_text(
        f"Đã xác nhận giữ bàn lúc 19:00 ngày 21/12/2026! Mã đặt bàn của bạn là {FAKE_UUID}."
    )
    assert FAKE_UUID not in confirm and "19:00" in confirm
    cancel = strip_booking_uuid_from_text(f"Đã hủy đặt bàn {FAKE_UUID}. Bàn đã được hoàn lại.")
    assert FAKE_UUID not in cancel and "Đã hủy" in cancel
    guard = apply_final_text_guards(
        "Hủy đặt bàn giúp mình", f"Đã hủy đặt bàn **{FAKE_UUID}** rồi ạ."
    )
    assert FAKE_UUID not in guard


def test_strip_party_size_question():
    reply = strip_party_size_question(
        "Bạn thử Bánh Cuốn, Bánh Tôm nhé. Bạn đi mấy người để mình gợi ý sát hơn?"
    )
    assert "mấy người" not in reply and "Bánh Cuốn" in reply


def test_dish_mentioned_in_message_specific_dish():
    dish = {"name": "Bún Chả Hà Nội", "description": "Chả nướng than hoa"}
    assert dish_mentioned_in_message(dish, "Bún chả còn không?")
    assert dish_mentioned_in_message(dish, "bun cha ha noi the nao")
    assert not dish_mentioned_in_message(dish, "Quán có món gì ngon?")


def test_abandon_booking_request_intent():
    assert is_abandon_booking_request("Thôi không đặt nữa")
    assert is_abandon_booking_request("không đặt nữa đâu")
    assert is_abandon_booking_request("hủy yêu cầu giúp mình")
    assert not is_abandon_booking_request("Đặt bàn tối nay cho 4 người")


def test_dish_card_keeps_original_large_base64_image_url():
    """Thẻ món phải giữ imageUrl gốc kể cả base64 >20KB, không bỏ thành None
    (widget sẽ hiện ảnh fallback chung thay vì ảnh món thật)."""
    import json

    from services.chat_engine import prepare_stream_item

    image_url = "data:image/jpeg;base64," + "A" * 30000
    item = {
        "event": "dish_card",
        "data": json.dumps(
            {"name": "Phở Bò Tái", "imageUrl": image_url}, ensure_ascii=False
        ),
    }
    prepared = prepare_stream_item("Quán có món gì ngon?", item)
    assert prepared["event"] == "dish_card"
    assert json.loads(prepared["data"])["imageUrl"] == image_url


from services.chat_engine import ChatEngine


def test_booking_lookup_with_guest_code_is_not_voucher_intent():
    engine = object.__new__(ChatEngine)
    msg = f"kiểm tra giúp tôi đặt bàn mã {FAKE_UUID} còn hiệu lực không?"
    assert engine._is_booking_lookup_intent(msg)
    assert engine._is_booking_lookup_intent(
        f"tra cứu đặt bàn mã {FAKE_UUID} trạng thái thế nào"
    )
    # Hỏi voucher thật vẫn không bị kéo sang tra cứu đặt bàn
    assert not engine._is_booking_lookup_intent("voucher phoco10 còn hiệu lực không?")
    assert not engine._is_booking_lookup_intent("quán có khuyến mãi gì không?")


def test_strip_booking_uuid_removes_dangling_code_label():
    reply = strip_booking_uuid_from_text(
        f"Dạ đã xác nhận đặt bàn lúc 19:00, mã đặt: {FAKE_UUID}."
    )
    assert FAKE_UUID not in reply
    assert "mã đặt:" not in reply
    assert "19:00" in reply
    reply2 = strip_booking_uuid_from_text(
        f"Dạ đã xác nhận đặt bàn (mã đặt: {FAKE_UUID}). Hẹn gặp bạn!"
    )
    assert "mã đặt" not in reply2 and "Hẹn gặp bạn" in reply2


def test_final_guard_keeps_guest_provided_booking_code_in_lookup_reply():
    reply = apply_final_text_guards(
        f"Kiểm tra giúp tôi đặt bàn mã {FAKE_UUID} còn hiệu lực không?",
        f"Dạ đơn đặt bàn mã {FAKE_UUID} của bạn trạng thái CONFIRMED ạ.",
    )
    assert FAKE_UUID in reply


# --- Email xác nhận đặt bàn + UUID không phải ID bàn + chọn bàn theo tên ---

import datetime as _dt
from types import SimpleNamespace as _NS


class _FakeBookingAdapter:
    """Adapter giả: danh sách bàn trống cố định, không trùng SĐT phiên khác."""

    def __init__(self, tables):
        self.tables = tables

    def check_table_availability(self, date, time, party_size, area_preference=None):
        return {"status": "available", "available_tables": list(self.tables)}

    def find_active_booking_by_phone_and_slot(self, phone, date, time):
        return None


_TABLES_01_02 = [
    {"table_id": "id-ban-01", "name": "Bàn 01 (Tầng 1)", "capacity": 4},
    {"table_id": "id-ban-02", "name": "Bàn 02 (Tầng 1)", "capacity": 4},
]


def _booking_engine(tables=None):
    engine = object.__new__(ChatEngine)
    engine._session_slots = {}
    engine.chat_logger = _NS(get_session_history=lambda session_id, limit=12: [])
    engine.tool_executor = _NS(adapter=_FakeBookingAdapter(tables or _TABLES_01_02))
    return engine


def _preset_booking_session(engine, session_id="s1", **extra):
    future = (_dt.date.today() + _dt.timedelta(days=7)).strftime("%Y-%m-%d")
    slots = {
        "date": future,
        "time": "19:00",
        "party_size": 4,
        "table_id": "id-ban-01",
        "selected_table_name": "Bàn 01 (Tầng 1)",
        "last_available_tables": list(_TABLES_01_02),
    }
    slots.update(extra)
    engine._session_slots[session_id] = slots
    return slots


def test_extract_email_and_uuid_is_not_table_id():
    engine = _booking_engine()
    slots = engine._extract_slots_from_message(
        f"Đặt bàn giúp tôi, email an.nguyen@example.com, mã cũ {FAKE_UUID}"
    )
    assert slots["email"] == "an.nguyen@example.com"
    assert "table_id" not in slots
    # Mã TB-xx khách gõ vẫn là ID bàn
    assert engine._extract_slots_from_message("chọn TB-02")["table_id"] == "TB-02"


def test_asks_email_after_name_phone_table_then_uses_email():
    engine = _booking_engine()
    _preset_booking_session(engine)
    # Họ tên trước, chưa có SĐT -> hỏi SĐT, chưa hỏi email/tạo đơn
    assert engine._simulate_tool_decision("Tên tôi là Nguyễn Văn An", session_id="s1") is None
    # Đủ họ tên + SĐT + bàn -> hỏi email tùy chọn một lần, chưa tạo đơn
    assert engine._simulate_tool_decision("Số điện thoại 0901234567", session_id="s1") is None
    assert engine._session_slots["s1"].get("ask_email_for_booking") is True
    # Khách để lại email -> tạo đơn kèm email
    decision = engine._simulate_tool_decision(
        "Email của tôi là an.nguyen@example.com", session_id="s1"
    )
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["email"] == "an.nguyen@example.com"
    assert decision["arguments"]["table_id"] == "id-ban-01"


def test_skip_email_still_creates_booking():
    engine = _booking_engine()
    _preset_booking_session(engine, name="Nguyễn Văn An", phone="0901234567")
    assert engine._simulate_tool_decision("chọn Bàn 01", session_id="s1") is None
    assert engine._session_slots["s1"].get("ask_email_for_booking") is True
    decision = engine._simulate_tool_decision("bỏ qua", session_id="s1")
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["email"] is None
    assert decision["arguments"]["table_id"] == "id-ban-01"


def test_choosing_table_02_by_name_overrides_table_01():
    engine = _booking_engine()
    _preset_booking_session(
        engine, name="Nguyễn Văn An", phone="0901234567", email="an.nguyen@example.com"
    )
    decision = engine._simulate_tool_decision("chọn Bàn 02", session_id="s1")
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["table_id"] == "id-ban-02"
    assert decision["arguments"]["email"] == "an.nguyen@example.com"


def test_named_table_unavailable_returns_available_list_not_old_table():
    fresh_tables = [
        {"table_id": "id-ban-01", "name": "Bàn 01 (Tầng 1)", "capacity": 4},
        {"table_id": "id-ban-03", "name": "Bàn 03 (Tầng 1)", "capacity": 4},
    ]
    engine = _booking_engine(tables=fresh_tables)
    _preset_booking_session(
        engine,
        name="Nguyễn Văn An",
        phone="0901234567",
        email="an.nguyen@example.com",
        last_available_tables=[fresh_tables[0]],
    )
    decision = engine._simulate_tool_decision("chọn Bàn 02", session_id="s1")
    assert decision["name"] == "check_table_availability"
    assert "table_id" not in engine._session_slots["s1"]


def test_mock_adapter_booking_carries_email_and_short_code():
    future = (_dt.date.today() + _dt.timedelta(days=7)).strftime("%Y-%m-%d")
    result = MockBackendAdapter().create_booking(
        name="Nguyễn Văn An", phone="0901234567", date=future, time="19:00",
        party_size=4, table_id="TB-01", email="an.nguyen@example.com",
    )
    booking = result["booking"]
    assert booking["email"] == "an.nguyen@example.com"
    assert booking["short_code"] == booking["booking_code"]


def test_real_adapter_sends_customer_email_and_reads_short_code():
    from tools.real_backend_adapter import RealBackendAdapter

    captured = {}

    class _Resp:
        status_code = 201

        def json(self):
            return {"data": {
                "id": FAKE_UUID, "shortCode": "ABC234",
                "customerEmail": "an.nguyen@example.com",
                "tableNumber": "Bàn 01", "zoneName": "Tầng 1",
            }}

    class _Client:
        def post(self, url, json=None, headers=None):
            captured["url"] = url
            captured["payload"] = json
            return _Resp()

    adapter = object.__new__(RealBackendAdapter)
    adapter.base_url = "http://backend.test/api"
    adapter._client = _Client()
    future = (_dt.date.today() + _dt.timedelta(days=7)).strftime("%Y-%m-%d")
    result = adapter.create_booking(
        name="Nguyễn Văn An", phone="0901234567", date=future, time="19:00",
        party_size=4, table_id="id-ban-01", email="an.nguyen@example.com",
    )
    assert captured["payload"]["customerEmail"] == "an.nguyen@example.com"
    assert result["booking"]["short_code"] == "ABC234"
    assert result["booking"]["email"] == "an.nguyen@example.com"


def test_location_card_survives_nbsp_and_intent_keywords():
    """LLM phat dia chi voi NBSP giua cac tu van phai phat the vi tri."""
    from services.chat_engine import should_emit_location_card

    nbsp_text = "Quán nằm tại số\u00a012\u00a0Hàng\u00a0Bè, quận Hoàn Kiếm, Hà Nội."
    assert should_emit_location_card("quán ở vị trí nào", nbsp_text) is True
    assert should_emit_location_card("hello", nbsp_text) is True
    assert should_emit_location_card("quán ở đâu", "Dạ quán ở trung tâm Hà Nội ạ.") is True
    assert should_emit_location_card("chỉ đường giúp tôi", "Dạ bạn xem bản đồ nhé.") is True
    assert should_emit_location_card("quán có món gì ngon", "Bạn thử phở bò nhé.") is False
    assert should_emit_location_card("quán ở đâu", "") is False


def test_proxy_booking_name_keeps_full_name():
    engine = _booking_engine()
    assert engine._extract_slots_from_message("Bạn tôi tên Minh Anh")["name"] == "Minh Anh"
    assert engine._extract_slots_from_message(
        "Bạn tôi tên Minh Anh, số điện thoại 0901234567"
    )["name"] == "Minh Anh"
    assert engine._extract_slots_from_message("Tôi tên Minh Anh")["name"] == "Minh Anh"
    assert engine._extract_slots_from_message("Tên tôi là Nguyễn Xuân Huy")["name"] == "Nguyễn Xuân Huy"


def test_info_question_is_never_guest_name_and_name_step_asks_again():
    engine = _booking_engine()
    _preset_booking_session(engine)
    # Câu hỏi thông tin trong lúc đang đặt bàn không thành họ tên
    engine._simulate_tool_decision("quán ở vị trí nào", session_id="s1")
    assert "name" not in engine._session_slots["s1"]
    # Chọn bàn khi chưa có tên -> hỏi họ tên đúng bước, chờ trả lời tên
    assert engine._simulate_tool_decision("chọn Bàn 02", session_id="s1") is None
    assert engine._session_slots["s1"].get("missing_name_for_booking") is True
    assert engine._session_slots["s1"].get("awaiting_name_for_booking") is True
    # Hỏi thông tin chen giữa vẫn không thành tên
    engine._simulate_tool_decision("quán ở vị trí nào", session_id="s1")
    assert "name" not in engine._session_slots["s1"]
    # Trả lời đúng bước hỏi tên -> nhận nguyên họ tên
    assert engine._simulate_tool_decision("Minh Anh", session_id="s1") is None
    assert engine._session_slots["s1"].get("name") == "Minh Anh"


def test_bare_name_without_name_step_is_not_inferred():
    engine = _booking_engine()
    _preset_booking_session(engine)
    engine._simulate_tool_decision("Minh Anh", session_id="s1")
    assert "name" not in engine._session_slots["s1"]


def test_short_code_lookup_keeps_short_code():
    engine = _booking_engine()
    msg = "Kiểm tra giúp tôi đặt bàn mã Q3ESD4 còn hiệu lực không?"
    assert engine._extract_booking_code_from_message(msg) == "Q3ESD4"
    assert engine._is_booking_lookup_intent(msg.lower())
    reply = apply_final_text_guards(
        msg,
        f"Dạ đơn đặt bàn mã {FAKE_UUID} của bạn trạng thái CONFIRMED ạ.",
    )
    assert "Q3ESD4" in reply
    assert FAKE_UUID not in reply


def test_cancel_by_short_code_with_phone_decision():
    engine = _booking_engine()
    decision = engine._simulate_tool_decision(
        "Tôi muốn hủy đặt bàn mã Q3ESD4, số điện thoại 0901234567",
        session_id="s-cancel-short",
    )
    assert decision["name"] == "cancel_booking"
    assert decision["arguments"]["booking_code"] == "Q3ESD4"
    assert decision["arguments"]["phone"] == "0901234567"


def test_saved_personal_info_needs_confirmation_before_new_booking():
    engine = _booking_engine()
    _preset_booking_session(
        engine,
        name="Minh Anh",
        phone="0901234567",
        email="old@example.com",
        personal_info_needs_confirmation=True,
        last_booking_code=FAKE_UUID,
        last_booking_snapshot={"booking_code": FAKE_UUID, "short_code": "Q3ESD4"},
    )
    # Chọn bàn mới: chưa tạo đơn, phải xác nhận thông tin cũ trước
    assert engine._simulate_tool_decision("chọn Bàn 02", session_id="s1") is None
    assert engine._session_slots["s1"].get("confirm_saved_info_prompt") is True
    assert engine._session_slots["s1"].get("awaiting_saved_info_confirmation") is True
    # Khách xác nhận dùng lại -> mới tạo đơn với thông tin đã xác nhận
    decision = engine._simulate_tool_decision("xác nhận dùng lại", session_id="s1")
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["name"] == "Minh Anh"
    assert decision["arguments"]["phone"] == "0901234567"
    assert decision["arguments"]["email"] == "old@example.com"
    assert decision["arguments"]["table_id"] == "id-ban-02"


def test_new_identity_replaces_saved_info_and_asks_email_again():
    engine = _booking_engine()
    _preset_booking_session(
        engine,
        name="Minh Anh",
        phone="0901234567",
        email="old@example.com",
        personal_info_needs_confirmation=True,
        awaiting_saved_info_confirmation=True,
        last_booking_code=FAKE_UUID,
    )
    assert engine._simulate_tool_decision(
        "Tên tôi là Nguyễn Xuân Huy, số điện thoại 0912345678", session_id="s1"
    ) is None
    assert engine._session_slots["s1"].get("ask_email_for_booking") is True
    assert engine._session_slots["s1"].get("personal_info_needs_confirmation") is False
    decision = engine._simulate_tool_decision("bỏ qua", session_id="s1")
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["name"] == "Nguyễn Xuân Huy"
    assert decision["arguments"]["phone"] == "0912345678"
    assert decision["arguments"]["email"] is None




def test_second_booking_lists_tables_before_saved_info_prompt():
    engine = _booking_engine()
    slots = _preset_booking_session(
        engine,
        name="Minh Anh",
        phone="0901234567",
        email="old@example.com",
        personal_info_needs_confirmation=True,
        last_booking_code=FAKE_UUID,
    )
    slots.pop("table_id")
    slots.pop("selected_table_name")
    decision = engine._simulate_tool_decision(
        "Tôi muốn đặt bàn ngày mai lúc 19 giờ cho 4 người", session_id="s1"
    )
    assert decision["name"] == "check_table_availability"


def test_decline_saved_info_clears_identity_and_asks_name():
    engine = _booking_engine()
    _preset_booking_session(
        engine,
        name="Minh Anh",
        phone="0901234567",
        email="old@example.com",
        personal_info_needs_confirmation=True,
        awaiting_saved_info_confirmation=True,
        last_booking_code=FAKE_UUID,
    )
    assert engine._simulate_tool_decision("không dùng lại", session_id="s1") is None
    slots = engine._session_slots["s1"]
    assert "name" not in slots and "phone" not in slots and "email" not in slots
    assert slots.get("personal_info_cleared") is True
    assert slots.get("awaiting_name_for_booking") is True
    # Lịch sử cũ còn trong logger cũng không tái tạo thông tin đã xóa
    engine.chat_logger = _NS(get_session_history=lambda session_id, limit=12: [
        {"role": "user", "content": "Tên tôi là Minh Anh, số điện thoại 0901234567, email old@example.com"}
    ])
    restored = engine._get_session_slots("s1")
    assert "name" not in restored and "phone" not in restored and "email" not in restored


def test_new_identity_with_do_not_reuse_old_email_creates_booking():
    engine = _booking_engine()
    _preset_booking_session(
        engine,
        name="Minh Anh",
        phone="0901234567",
        email="old@example.com",
        personal_info_needs_confirmation=True,
        awaiting_saved_info_confirmation=True,
        last_booking_code=FAKE_UUID,
    )
    decision = engine._simulate_tool_decision(
        "Họ tên Nguyễn Xuân Huy, số điện thoại 0912345678, email new@example.com. Không dùng lại email cũ.",
        session_id="s1",
    )
    assert decision["name"] == "create_booking"
    assert decision["arguments"]["name"] == "Nguyễn Xuân Huy"
    assert decision["arguments"]["phone"] == "0912345678"
    assert decision["arguments"]["email"] == "new@example.com"


def test_reset_session_clears_slots_and_history():
    engine = _booking_engine()
    deleted = []
    engine.chat_logger = _NS(
        get_session_history=lambda session_id, limit=12: [],
        delete_session=lambda session_id: deleted.append(session_id),
    )
    engine._session_slots["s1"] = {"name": "Minh Anh", "phone": "0901234567"}
    engine.reset_session("s1")
    assert "s1" not in engine._session_slots
    assert deleted == ["s1"]


def test_booking_reply_without_table_list_forces_table_choices():
    tables = [
        {"name": "Bàn 01 (Tầng 1 - Sảnh Chính)", "capacity": 4},
        {"name": "Bàn 02 (Tầng 1 - Sảnh Chính)", "capacity": 4},
    ]
    out = apply_booking_single_question_guard(
        "Dạ còn nhiều bàn trống, bạn cho mình biết họ tên nhé?", tables, "20:00", 2, False
    )
    assert "Bàn 01" in out and "chọn bàn nào" in out
    assert "họ tên" not in out
