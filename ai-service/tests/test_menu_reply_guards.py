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
