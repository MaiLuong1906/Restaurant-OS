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
