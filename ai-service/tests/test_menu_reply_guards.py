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
