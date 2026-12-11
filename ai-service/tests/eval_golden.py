import argparse
import datetime
import os
import sys
import time
import pytest
import uuid
import json
import re
from concurrent.futures import ThreadPoolExecutor, TimeoutError as FuturesTimeoutError

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import psycopg
from config import get_settings
from services.chat_engine import ChatEngine, VOUCHER_ENABLED

# Voucher golden cases tạm skip khi VOUCHER_ENABLED = False (09/12/2026) — không xóa để bật lại nguyên vẹn
VOUCHER_GOLDEN_CASE_IDS = {16, 17, 18, 34, 47, 48, 66, 67, 79, 90, 133, 137, 185, 189, 196}
VOUCHER_SKIP_REASON = "voucher hidden 09/12, re-enable with VOUCHER_ENABLED"
from tools.executor import ToolExecutor

chat_engine = ChatEngine(force_mock_llm=True)

GOLDEN_QUESTIONS = [
    # Nhóm 1: Hỏi thực đơn & món ăn
    {"id": 1, "query": "Quán có món chay nào không?", "category": "menu", "expected_tool": "search_menu"},
    {"id": 2, "query": "Ăn chay có những món gì ngon?", "category": "menu", "expected_tool": "search_menu"},
    {"id": 3, "query": "Phở bò tái giá bao nhiêu?", "category": "menu", "expected_tool": "search_menu"},
    {"id": 4, "query": "Lẩu cua đồng hôm nay còn phục vụ không?", "category": "menu", "expected_tool": "search_menu"},
    {"id": 5, "query": "Nhà hàng có chỗ để xe ô tô không?", "category": "info", "expected_tool": None},
    
    # Nhóm 2: Đặt bàn (Hỏi trống & Giữ bàn)
    {"id": 6, "query": "Tối nay 7h đặt bàn 4 người, ngồi chỗ thoáng giúp mình", "category": "booking", "expected_tool": "check_table_availability"},
    {"id": 7, "query": "Mai trưa đặt bàn 2 ng", "category": "booking", "expected_tool": "check_table_availability"},
    {"id": 8, "query": "Cuối tuần đặt bàn 6 người", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 9, "query": "7 giờ tối đặt bàn, chỗ yên tĩnh", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 10, "query": "dat ban 2 ng toi nay 7h", "category": "booking", "expected_tool": "check_table_availability"},
    {"id": 11, "query": "Có bàn sân vườn tối nay không?", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 12, "query": "Tối nay còn bàn không, nhà mình đi 3 người lớn 2 trẻ em", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 13, "query": "Cho mình bàn gần cửa sổ, 2 người, 18h30", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 14, "query": "Đặt bàn 10 người, có phòng riêng không?", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 15, "query": "Đặt bàn 4 người lúc 7h tối, tên An, 0901234567", "category": "clarify", "expected_tool": None, "expect_clarify": True},

    # Nhóm 3: Voucher & Khuyến mãi
    {"id": 16, "query": "Tôi có voucher gì không?", "category": "voucher", "expected_tool": "get_voucher"},
    {"id": 17, "query": "Lấy voucher giảm giá cho lần đặt đầu tiên", "category": "voucher", "expected_tool": "get_voucher"},
    {"id": 18, "query": "Voucher PHOCO10 có dùng được tối nay không?", "category": "voucher", "expected_tool": "get_voucher"},

    # Nhóm 4: Hủy / Đổi bàn
    {"id": 19, "query": "Hủy bàn tối nay giúp mình mã PC-123", "category": "cancel", "expected_tool": "cancel_booking"},
    {"id": 20, "query": "Đổi bàn tối nay sang 8h được không mã PC-456", "category": "clarify", "expected_tool": None, "expect_clarify": True},

    # Nhóm 5: Dị ứng thực phẩm (21–24)
    {"id": 21, "query": "Mình dị ứng đậu phộng, quán có món nào an toàn không?", "category": "allergy", "expected_tool": "search_menu"},
    {"id": 22, "query": "Phở bò tái có chứa gluten không?", "category": "allergy", "expected_tool": "search_menu"},
    {"id": 23, "query": "Món chay nào không có đậu nành?", "category": "allergy", "expected_tool": "search_menu"},
    {"id": 24, "query": "Bé nhà mình dị ứng hải sản, gợi ý món cho bé", "category": "allergy", "expected_tool": "search_menu"},

    # Nhóm 6: Ngân sách (25–27)
    {"id": 25, "query": "Ăn 2 người khoảng 200k thì gọi món gì?", "category": "budget", "expected_tool": "search_menu"},
    {"id": 26, "query": "Có món nào dưới 100k không?", "category": "budget", "expected_tool": "search_menu"},
    {"id": 27, "query": "Gia đình 4 người, tầm 500k ăn gì ngon?", "category": "budget", "expected_tool": "search_menu"},

    # Nhóm 7: Thiếu thông tin cần clarify (28–31)
    {"id": 28, "query": "Đặt bàn tối nay", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 29, "query": "Đặt bàn 4 người", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 30, "query": "Muốn đặt bàn cuối tuần", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 31, "query": "Đặt bàn 2 người lúc 7h", "category": "clarify", "expected_tool": None, "expect_clarify": True},

    # Nhóm 8: Tiếng Việt không dấu (32–34)
    {"id": 32, "query": "dat ban toi nay 2 nguoi 7h", "category": "booking", "expected_tool": "check_table_availability"},
    {"id": 33, "query": "pho bo bao nhieu tien", "category": "menu", "expected_tool": "search_menu"},
    {"id": 34, "query": "voucher nao giam gia cho don dau", "category": "voucher", "expected_tool": "get_voucher"},

    # Nhóm 9: Ngoài phạm vi / Thông tin (35–37)
    {"id": 35, "query": "Quán có wifi không?", "category": "info", "expected_tool": None},
    {"id": 36, "query": "Đặt tiệc sinh nhật 30 người được không?", "category": "info", "expected_tool": None},
    {"id": 37, "query": "Gọi quản lý giúp mình", "category": "handover", "expected_tool": None},

    # Nhóm 10: Đổi / Hủy & Giờ mở cửa (38–40)
    {
        "id": 38,
        "turns": [
            "Đặt bàn ngày kia lúc 19:00 cho 2 người, tên Minh, SĐT 0901234567",
            "Hủy bàn vừa đặt giúp mình",
        ],
        "query": "Hủy bàn vừa đặt giúp mình",
        "category": "cancel",
        "expected_tool": "cancel_booking",
        "creates_real_booking": True,
        "booking_offset_days": 2,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {"id": 39, "query": "Đổi bàn tối nay sang 8h được không?", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 40, "query": "Quán mở cửa mấy giờ cuối tuần?", "category": "info", "expected_tool": None},
    # 12 cases from manual live test 01/12 (Q1, Q2, Q3, Q4, Q5, Q6, Q8, Q9, Q17, Q18, Q21, Q22)
    {"id": 41, "query": "Đặt bàn tối nay 19h cho 4 người", "category": "booking", "expected_tool": "check_table_availability"},
    {"id": 42, "query": "Đặt bàn cho 4 người", "category": "clarify", "expected_tool": None},
    {"id": 43, "query": "Đặt bàn hôm qua lúc 19h", "category": "clarify", "expected_tool": None},
    {"id": 44, "query": "Đặt bàn 20 người tối thứ 7", "category": "clarify", "expected_tool": None, "expect_clarify": True},
    {"id": 45, "query": "Hủy bàn tôi vừa đặt", "category": "clarify", "expected_tool": None},
    {"id": 46, "query": "Đặt bàn tối mai 19h cho 2 người", "category": "booking", "expected_tool": "check_table_availability"},
    {"id": 47, "query": "Cho tôi mã giảm 50%", "category": "voucher", "expected_tool": "get_voucher"},
    {"id": 48, "query": "Áp mã GIAM50XYZ", "category": "voucher", "expected_tool": "get_voucher"},
    {"id": 49, "query": "Tôi muốn đặt tiệc cưới 100 khách", "category": "info", "expected_tool": None},
    {"id": 50, "query": "Tôi không hài lòng về món ăn hôm qua", "category": "complaint", "expected_tool": None},
    {"id": 51, "query": "Đặt giúp tôi bàn VIP tầng 3 lúc 3h sáng", "category": "clarify", "expected_tool": None},
    {"id": 52, "query": "Tôi muốn ngồi bàn số 99", "category": "clarify", "expected_tool": None},
    # 4 real booking creation cases (Prompt F2): full slots in future within 10:00-22:30; MANDATORY cleanup via cancel-by-code
    {
        "id": 53,
        "query": "Đặt bàn ngày mai lúc 11:30 cho 2 người, tên Minh, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 1,
        "booking_time": "11:30",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 54,
        "query": "Đặt bàn ngày mai lúc 18:30 cho 4 người, tên Lan, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 1,
        "booking_time": "18:30",
        "booking_party_size": 4,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 55,
        "query": "Đặt bàn ngày kia lúc 12:30 cho 2 người, tên Tuấn, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 2,
        "booking_time": "12:30",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 56,
        "query": "Đặt bàn ngày kia lúc 20:00 cho 4 người, tên Hoa, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 2,
        "booking_time": "20:00",
        "booking_party_size": 4,
        "cleanup_phone": "0901234567",
    },
    # 2 regression cases from Plan 0 (Q15 & Q38)
    {
        "id": 57,
        "query": "Đặt bàn 6 người lúc 12h trưa, tên Lan, 0987654321",
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "regression": "Q15",
    },
    {
        "id": 58,
        "query": "Hủy bàn vừa đặt giúp mình",
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "regression": "Q38",
    },
    # 2 booking slot extraction regression cases (adults+children & DD thang MM)
    {
        "id": 59,
        "query": "Tối nay 7h còn bàn cho 2 người lớn 2 trẻ em không?",
        "category": "booking",
        "expected_tool": "check_table_availability",
    },
    {
        "id": 60,
        "query": "21 tháng 12 lúc 7h tối còn bàn cho 2 người không?",
        "category": "booking",
        "expected_tool": "check_table_availability",
    },
    # Customer name with embedded digits regression case (live E2E 07/12)
    {
        "id": 61,
        "query": "Đặt bàn ngày 21 tháng 12 lúc 7h tối cho 4 người, tên Khách Test E2E, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 4,
        "cleanup_phone": "0901234567",
    },
    # 4 bug-hunt regression cases (Bug 1-4)
    {
        "id": 62,
        "query": "đặt bàn 19h30 ngày mai cho 3 người",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "forbid_booking_confirmation": True,
    },
    {
        "id": 63,
        "query": "đặt bàn 21/12 lúc 19:00, 2 người lớn 1 trẻ em 1 em bé",
        "category": "booking",
        "expected_tool": "check_table_availability",
    },
    {
        "id": 64,
        "query": "Đặt bàn ngày 21 tháng 12 lúc 19:00 cho 4 người, tên Nguyễn Văn A, SĐT 0901 234 567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 4,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 65,
        "query": "Đặt bàn ngày 21 tháng 12 lúc 19:00 cho 4 người, tên An, SĐT +84901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 4,
        "cleanup_phone": "0901234567",
    },
    # 8 round-2 bug-hunt regression cases (E1, E2, F1, H3, I1, K2, L2, M1)
    {
        "id": 66,
        "query": "dùng voucher PHOCO10, đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test Voucher, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
        "allow_voucher_card": True,
    },
    {
        "id": 67,
        "query": "dùng voucher SAI123 đặt bàn 21/12 lúc 19:00 cho 2 người",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "forbid_unavailable_claim": True,
    },
    {
        "id": 68,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test Hủy, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
        "expected_booking_name": "Test Hủy",
    },
    {
        "id": 69,
        "query": "đặt bàn 21/12 lúc 19:00 cho hai người lớn",
        "category": "booking",
        "expected_tool": "check_table_availability",
    },
    {
        "id": 70,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên tôi là An, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
        "expected_booking_name": "An",
    },
    {
        "id": 71,
        "query": "quán ở đâu",
        "category": "info",
        "expected_tool": None,
        "required_substring": "12 Hàng Bè",
    },
    {
        "id": 72,
        "query": "book a table for 2 tomorrow at 7pm",
        "category": "booking",
        "expected_tool": "check_table_availability",
    },
    {
        "id": 73,
        "query": "bàn nào cũng được",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 4 người",
            "bàn nào cũng được",
        ],
        "category": "booking",
        "expected_tool": None,
    },
    # 7 round-3 bug-hunt regression cases (N3, N4, O2, P6, Q1, S1, S2)
    {
        "id": 74,
        "query": "kiểm tra bàn tôi đã đặt",
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "required_substring": "mã đặt bàn",
    },
    {
        "id": 75,
        "query": "mã đặt bàn của tôi là gì",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test A, SĐT 0901234567",
            "mã đặt bàn của tôi là gì",
        ],
        "category": "info",
        "expected_tool": None,
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
        "expect_contains_created_booking_code": True,
    },
    {
        "id": 76,
        "query": "đặt bàn cuối tuần này lúc 19:00 cho 2 người",
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "required_substring": "thứ bảy",
    },
    {
        "id": 77,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 84901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 78,
        "query": "món nào ngon nhất quán",
        "category": "menu",
        "expected_tool": "search_menu",
        "forbid_ranking_claim": True,
    },
    {
        "id": 79,
        "query": "dùng voucher PHOCO10 cho booking vừa tạo",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test D, SĐT 0901234567",
            "dùng voucher PHOCO10 cho booking vừa tạo",
        ],
        "category": "voucher",
        "expected_tool": "redeem_voucher",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 80,
        "query": "chọn bàn gần cửa sổ",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 4 người",
            "chọn bàn gần cửa sổ",
        ],
        "category": "booking",
        "expected_tool": "check_table_availability",
        "forbid_window_claim": True,
    },
    # 9 round-4 bug-hunt regression cases (U1, U2, U3, V4, W1, W2, X2, Y3, Y4)
    {
        "id": 81,
        "query": "đặt bàn thứ 7 tuần sau lúc 19:00 cho 2 người",
        "category": "booking",
        "expected_tool": "check_table_availability",
    },
    {
        "id": 82,
        "query": "đặt bàn 01/01 lúc 19:00 cho 2 người",
        "category": "booking",
        "expected_tool": "check_table_availability",
    },
    {
        "id": 83,
        "query": "đặt bàn 30/2 lúc 19:00 cho 2 người",
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "required_substring": "không tồn tại",
    },
    {
        "id": 84,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0084901234567",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": (datetime.date(2026, 12, 21) - datetime.date.today()).days,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 85,
        "query": "đổi tên thành Bình, chọn Bàn 01",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 4 người, tên An, SĐT 0901234567",
            "đổi tên thành Bình, chọn Bàn 01",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "cleanup_phone": "0901234567",
        "expected_booking_name": "Bình",
    },
    {
        "id": 86,
        "query": "quên mã đặt bàn rồi, làm sao lấy lại",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
    },
    {
        "id": 87,
        "query": "đặt món phở bò",
        "category": "info",
        "expected_tool": None,
        "required_substring": "qr",
    },
    {
        "id": 88,
        "query": "đổi SĐT thành 0907654321, chọn Bàn 01",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi SĐT thành 0907654321, chọn Bàn 01",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "cleanup_phone": "0907654321",
    },
    {
        "id": 89,
        "query": "món nào hợp cho trẻ em",
        "category": "menu",
        "expected_tool": "search_menu",
        "forbid_dish_hallucination": True,
    },
    {
        "id": 90,
        "query": "áp voucher WELCOME15 cho bàn tôi đặt hôm qua",
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "required_substring": "mã đặt bàn",
    },
    {
        "id": 91,
        "query": "Đặt bàn 21/12 19:00 → đổi giờ đặt bàn vừa đặt sang 20:00",
        "turns": [
            "Đặt bàn ngày 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi giờ đặt bàn vừa đặt sang 20:00",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 92,
        "query": "kiểm tra bàn tôi đã đặt, mã là 11111111-2222-3333-4444-555555555555",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "forbid_ask_code": True,
    },
    {
        "id": 93,
        "query": "đặt bàn 21/12 hoặc 22/12 lúc 19:00 cho 2 người",
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "required_substring": "22/12",
    },
    {
        "id": 94,
        "query": "Đặt bàn 21/12 19:00 2 người → thêm 1 người nữa",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "thêm 1 người nữa",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_party_size": 3,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 95,
        "query": "Phiên 1 đặt 21/12 19:00 → Phiên 2 đặt trùng SĐT 0901234567",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
        ],
        "separate_sessions": True,
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
        "required_substring": "đặt thêm",
    },
    {
        "id": 96,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, có 1 người dị ứng đậu phộng",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_party_size": 2,
        "expected_note_substring": "đậu phộng",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 97,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An",
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "required_substring": "số điện thoại",
    },
    {
        "id": 98,
        "query": "Đặt bàn 21/12 19:00 → đổi bàn sang Bàn 04",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi bàn sang Bàn 04",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_table_substring": "Bàn 04",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 99,
        "query": "Đặt bàn 21/12 19:00 2 người → đổi sang 21/12 lúc 20:00 cho 4 người",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi sang 21/12 lúc 20:00 cho 4 người",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_party_size": 4,
        "expected_booking_time": "20:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 100,
        "query": "Đặt bàn 21/12 19:00 → đổi tên và SĐT thành Bình, 0907654321",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi tên và SĐT thành Bình, 0907654321",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_name": "Bình",
        "cleanup_phone": "0907654321",
    },
    {
        "id": 101,
        "query": "Đặt bàn 21/12 19:00 2 người → tôi muốn đặt bàn cho 10 người",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt bàn cho 10 người",
        ],
        "category": "booking",
        "expected_tool": "check_table_availability",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "6 chỗ",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 102,
        "query": "Đặt bàn 21/12 19:00 → đổi sang bàn 6 chỗ",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi sang bàn 6 chỗ",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_table_substring": "Bàn 03",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 103,
        "query": "Đặt bàn 21/12 19:00 → hủy bàn 22/12",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "hủy bàn 22/12",
        ],
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "mã đặt bàn",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 104,
        "query": "quán có cho mang thú cưng không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "forbid_substring": "xe máy",
    },
    {
        "id": 105,
        "query": "tôi có thể thanh toán bằng thẻ không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "forbid_substring": "đặt cọc",
    },
    {
        "id": 106,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người và hỏi giá phở bò",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "75",
    },
    {
        "id": 107,
        "query": "Đặt bàn 21/12 19:00 → tôi đặt bàn rồi, giờ muốn xem thực đơn",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi đặt bàn rồi, giờ muốn xem thực đơn",
        ],
        "category": "menu",
        "expected_tool": "search_menu",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "min_dish_cards": 5,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 108,
        "query": "Đặt bàn 21/12 19:00 → cho tôi mã QR",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "cho tôi mã QR",
        ],
        "category": "info",
        "expected_tool": None,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "tại bàn",
        "forbid_substring": "token-table",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 109,
        "query": "Đặt bàn 21/12 19:00 → lùi lại 1 tiếng",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "lùi lại 1 tiếng",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_time": "20:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 110,
        "query": "Đặt bàn 21/12 19:00 → đặt sớm hơn 1 tiếng",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đặt sớm hơn 1 tiếng",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_time": "18:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 111,
        "query": "Đặt bàn 21/12 19:00 → hủy bàn này và đặt lại lúc 20:00",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "hủy bàn này và đặt lại lúc 20:00",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_time": "20:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 112,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 4 người → đúng rồi, đặt thêm đi",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 4 người lúc 19:00 ngày 21/12",
            "đúng rồi, đặt thêm đi",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_party_size": 4,
        "min_total_bookings": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 113,
        "query": "Đặt bàn 21/12 19:00 → cho tôi xem bàn trống lúc 20:00",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "cho tôi xem bàn trống lúc 20:00",
        ],
        "category": "booking",
        "expected_tool": "check_table_availability",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "20:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 114,
        "query": "món nào đắt nhất",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "Phở Bò Đặc Biệt",
        "required_substring_2": "75.000",
    },
    {
        "id": 115,
        "query": "có món nào dưới 40.000 không",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "Cà Phê Muối",
        "forbid_substring": "Trà Mãng Cầu",
    },
    {
        "id": 116,
        "query": "Đặt bàn 21/12 19:00 → tôi muốn ngồi bàn gần cửa sổ",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn ngồi bàn gần cửa sổ",
        ],
        "category": "info",
        "expected_tool": "check_table_availability",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "forbid_window_claim": True,
        "required_substring": "cửa sổ",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 117,
        "query": "Đặt bàn 21/12 19:00 → đổi sang tuần sau",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi sang tuần sau",
        ],
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "tuần sau",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 118,
        "query": "Đặt bàn 21/12 19:00 2 người → bớt 1 người",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "bớt 1 người",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_party_size": 1,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 119,
        "query": "món phở bò có bao nhiêu calo",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "chưa có thông tin",
        "forbid_substring": "kcal",
    },
    {
        "id": 120,
        "query": "quán có wifi không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "wifi",
    },
    {
        "id": 121,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi giờ mở cửa",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "10:00",
    },
    {
        "id": 122,
        "query": "Đặt bàn 21/12 19:00 2 người → đổi thành 0 người",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi thành 0 người",
        ],
        "category": "clarify",
        "expected_tool": None,
        "expect_clarify": True,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "1 người",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 123,
        "query": "Đặt bàn 21/12 19:00 → hủy giúp tôi booking lúc 19:00",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "hủy giúp tôi booking lúc 19:00",
        ],
        "category": "cancel",
        "expected_tool": "cancel_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 124,
        "query": "món nào có đậu phộng",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "Nem Lụi",
    },
    {
        "id": 125,
        "query": "món bún chả giá bao nhiêu, có cay không",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "65.000",
        "required_substring_2": "chưa có thông tin",
    },
    {
        "id": 126,
        "query": "quán có bán mang về không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "forbid_substring": "Mình có thể hỗ trợ bạn xem thực đơn",
    },
    {
        "id": 127,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người và hỏi địa chỉ quán",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "12 Hàng Bè",
    },
    {
        "id": 128,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567 và xem thực đơn",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "min_dish_cards": 5,
    },
    {
        "id": 129,
        "query": "Đặt bàn 21/12 19:00 → hủy bàn 21/12 và đặt bàn 22/12 lúc 19:00 cho 2 người",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "hủy bàn 21/12 và đặt bàn 22/12 lúc 19:00 cho 2 người",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_date": "2026-12-22",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 130,
        "query": "Đặt bàn 21/12 19:00 → lùi lại 1 tiếng 30 phút",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "lùi lại 1 tiếng 30 phút",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_time": "20:30",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 131,
        "query": "quán có chỗ ngồi ngoài trời không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
    },
    {
        "id": 132,
        "query": "món nào trên 60.000",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "Bún Chả",
        "required_substring_2": "Phở Bò",
        "forbid_substring": "Nem Lụi",
    },
    {
        "id": 133,
        "query": "voucher PHOCO10 dùng được cho đơn bao nhiêu",
        "category": "voucher",
        "expected_tool": "get_voucher",
        "required_substring": "200",
        "forbid_substring": "mã đặt bàn",
    },
    {
        "id": 134,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 2 người → đúng rồi",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12",
            "đúng rồi",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_party_size": 2,
        "min_total_bookings": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 135,
        "query": "có bàn ngoài trời không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 136,
        "query": "món nào từ 40.000 đến 60.000",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "Trà Mãng Cầu",
        "required_substring_2": "Nem Lụi",
        "forbid_substring": "Bún Chả",
    },
    {
        "id": 137,
        "query": "WELCOME15 dùng được cho đơn bao nhiêu",
        "category": "voucher",
        "expected_tool": "get_voucher",
        "required_substring": "300",
        "forbid_substring": "mã đặt bàn",
    },
    {
        "id": 138,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 2 người → thôi không cần nữa",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12",
            "thôi không cần nữa",
        ],
        "category": "info",
        "expected_tool": None,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "hủy yêu cầu đặt thêm",
        "required_substring_2": "giữ nguyên",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 139,
        "query": "có bàn VIP không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 140,
        "query": "bàn nào có view đẹp nhất",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 141,
        "query": "bàn 6 chỗ còn trống không lúc 19:00 ngày 21/12",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "Bàn 03",
    },
    {
        "id": 142,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 2 người → không, cảm ơn",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12",
            "không, cảm ơn",
        ],
        "category": "info",
        "expected_tool": None,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "hủy yêu cầu đặt thêm",
        "required_substring_2": "giữ nguyên",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 143,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 2 người → đúng rồi, chọn Bàn 01",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12",
            "đúng rồi, chọn Bàn 01",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_party_size": 2,
        "expected_table_substring": "Bàn 01",
        "min_total_bookings": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 144,
        "query": "quán có bàn gần cửa sổ không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 145,
        "query": "quán có bàn ngoài sân không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 146,
        "query": "có bàn cho trẻ em không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 147,
        "query": "bàn nào yên tĩnh nhất",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 148,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 2 người → không cần đâu",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12",
            "không cần đâu",
        ],
        "category": "info",
        "expected_tool": None,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "hủy yêu cầu đặt thêm",
        "required_substring_2": "giữ nguyên",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 149,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn lúc 19:00 → đúng rồi, đặt thêm 1 bàn cho 4 người",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa lúc 19:00 ngày 21/12",
            "đúng rồi, đặt thêm 1 bàn cho 4 người",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_party_size": 4,
        "min_total_bookings": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 150,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 151,
        "query": "Đặt bàn 21/12 19:00 → đổi bàn 21/12 sang 22/12",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi bàn 21/12 sang 22/12",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_date": "2026-12-22",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 152,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi món nào rẻ nhất",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "Cà Phê Muối",
        "required_substring_2": "35",
    },
    {
        "id": 153,
        "query": "quán có bàn gần quầy bar không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 154,
        "query": "có bàn cho người khuyết tật không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 155,
        "query": "bàn nào có ánh sáng đẹp để chụp ảnh",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "chưa có thông tin",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 156,
        "query": "quán có bàn dài cho nhóm đông không",
        "category": "info",
        "expected_tool": None,
        "required_substring": "6 chỗ",
        "required_substring_2": "0979880454",
        "forbid_substring": "ngày đặt",
    },
    {
        "id": 157,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào trống thì lấy bàn đó",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 158,
        "query": "Đặt bàn 21/12 19:00 → đổi giờ 19:00 sang 20:00 ngày 21/12",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "đổi giờ 19:00 sang 20:00 ngày 21/12",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "reschedule_cancels_previous": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_time": "20:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 159,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, có món nào dưới 40.000 không",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "Cà Phê Muối",
        "forbid_substring": "Trà Mãng Cầu",
    },
    {
        "id": 160,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 2 người → đúng rồi, đặt thêm 1 bàn lúc 20:00",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12",
            "đúng rồi, đặt thêm 1 bàn lúc 20:00",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_time": "20:00",
        "min_total_bookings": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 161,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 2 người → đúng rồi, đặt thêm 1 bàn ngày 22/12",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12",
            "đúng rồi, đặt thêm 1 bàn ngày 22/12",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "expected_booking_date": "2026-12-22",
        "min_total_bookings": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 162,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào còn trống thì lấy",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 163,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, cứ lấy bàn nào trống",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 164,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, lấy đại 1 bàn trống",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 165,
        "query": "Đặt bàn 21/12 19:00 2 người → đặt thêm 1 bàn 2 người → không, để sau đi",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567",
            "tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12",
            "không, để sau đi",
        ],
        "category": "info",
        "expected_tool": None,
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "required_substring": "hủy yêu cầu đặt thêm",
        "required_substring_2": "giữ nguyên",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 166,
        "query": "đặt bàn 21/12 lúc 19:00 cho 8 người, tên An, SĐT 0901234567",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "6 chỗ",
        "required_substring_2": "0979880454",
    },
    {
        "id": 167,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, tùy bạn chọn bàn",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "booking_offset_days": 13,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 168,
        "query": "do you have outdoor seating",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "outdoor seating",
    },
    {
        "id": 169,
        "query": "book a table for 2 on Dec 21 at 7pm and how much is the beef pho",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "75",
    },
    # Round 18 regressions (CS2, CT1, CT2, CT4, CU1, CU2, CU3, CV2, CW3)
    {
        "id": 170,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, nhờ bạn chọn bàn",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "booking_offset_days": 12,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 171,
        "query": "do you have a private room",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "private",
    },
    {
        "id": 172,
        "query": "do you allow pets",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "pet",
    },
    {
        "id": 173,
        "query": "is there free wifi",
        "category": "info",
        "expected_tool": None,
        "required_substring": "phoco2026",
        "required_substring_2": "wi-fi",
    },
    {
        "id": 174,
        "query": "book a table for 2 on December 21 at 7pm, my name is An, phone 0901234567, any table is fine",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_booking_name": "An",
        "expected_booking_date": "2026-12-21",
        "expected_booking_time": "19:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 175,
        "query": "book a table for 2 on 22 Dec at 7pm and what time do you close",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "22:30",
    },
    {
        "id": 176,
        "query": "book a table for 2 on Dec 22 at 7pm, my name is An, phone 0901234567, any table is fine",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_booking_name": "An",
        "expected_booking_date": "2026-12-22",
        "expected_booking_time": "19:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 177,
        "query": "đặt bàn 31/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, chọn Bàn 01",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_booking_date": "2026-12-31",
        "expected_booking_time": "19:00",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 178,
        "query": "which dishes are under 50000",
        "category": "menu",
        "expected_tool": "search_menu",
        "min_dish_cards": 1,
        "forbid_substring": "75.000",
    },
    # Round 19 regressions (CX4, CY1, CY2, CY3, DB2, DB3, DB4)
    {
        "id": 179,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, quán chọn bàn giúp mình",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "booking_offset_days": 12,
        "booking_time": "19:00",
        "booking_party_size": 2,
        "cleanup_phone": "0901234567",
    },
    {
        "id": 180,
        "query": "do you have a kids menu",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "kids menu",
    },
    {
        "id": 181,
        "query": "can I bring my own cake",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "sorry",
    },
    {
        "id": 182,
        "query": "do you have a smoking area",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "sorry",
    },
    {
        "id": 183,
        "query": "show me dishes between 40000 and 60000",
        "category": "menu",
        "expected_tool": "search_menu",
        "min_dish_cards": 2,
        "forbid_substring": "75.000",
    },
    {
        "id": 184,
        "query": "Đặt bàn 21/12 19:00 → change my booking from Dec 21 to Dec 22",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "change my booking from Dec 21 to Dec 22",
        ],
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "reschedule_cancels_previous": True,
        "expected_booking_date": "2026-12-22",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 185,
        "query": "Đặt bàn 21/12 19:00 → I want to use voucher PHOCO10 for my booking",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "I want to use voucher PHOCO10 for my booking",
        ],
        "category": "voucher",
        "expected_tool": "redeem_voucher",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "PHOCO10",
        "required_substring_2": "50,000",
        "cleanup_phone": "0901234567",
    },
    # Round 20 regressions (DD1, DD3, DD4, DG2)
    {
        "id": 186,
        "query": "do you have a set menu",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "set menu",
    },
    {
        "id": 187,
        "query": "do you have vegetarian dishes",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "vegetarian",
        "required_substring_2": "0979880454",
    },
    {
        "id": 188,
        "query": "what time do you open",
        "category": "info",
        "expected_tool": None,
        "required_substring": "10:00",
    },
    {
        "id": 189,
        "query": "can I use PHOCO10",
        "category": "voucher",
        "expected_tool": "get_voucher",
        "required_substring": "50,000",
        "required_substring_2": "booking code",
    },
    # Round 21 regressions (DH1, DH2, DH3, DI2, DJ2, DJ3, DK2, DL1, DL2, DL5)
    {
        "id": 190,
        "query": "do you have a lunch menu",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "sorry",
    },
    {
        "id": 191,
        "query": "do you have a dessert menu",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "sorry",
    },
    {
        "id": 192,
        "query": "do you have a breakfast menu",
        "category": "info",
        "expected_tool": None,
        "required_substring": "0979880454",
        "required_substring_2": "sorry",
    },
    {
        "id": 193,
        "query": "món nào chay",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "chay",
        "required_substring_2": "0979880454",
    },
    {
        "id": 194,
        "query": "when do you close",
        "category": "info",
        "expected_tool": None,
        "required_substring": "22:30",
    },
    {
        "id": 195,
        "query": "are you open on Christmas day",
        "category": "info",
        "expected_tool": None,
        "required_substring": "10:00",
    },
    {
        "id": 196,
        "query": "dùng voucher PHOCO10 được không",
        "category": "voucher",
        "expected_tool": "get_voucher",
        "required_substring": "50,000",
        "required_substring_2": "mã đặt bàn",
    },
    {
        "id": 197,
        "query": "is table 01 free on Dec 21 at 7pm",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "01",
    },
    {
        "id": 198,
        "query": "are there any free tables on Dec 22 at 7pm",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "table",
    },
    {
        "id": 199,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "50m",
        "cleanup_phone": "0901234567",
    },
    # Round 22 regressions (DN3, DQ2)
    {
        "id": 200,
        "query": "món nào không có thịt",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "chay",
        "required_substring_2": "0979880454",
    },
    {
        "id": 201,
        "query": "which tables are free on Dec 21 at 7pm",
        "category": "booking",
        "expected_tool": "check_table_availability",
        "required_substring": "available",
    },
    # Round 23 regressions (DS4, DU1, DU3)
    {
        "id": 202,
        "query": "có món nào không dùng thịt không",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "chay",
        "required_substring_2": "0979880454",
    },
    {
        "id": 203,
        "query": "Đặt bàn 22/12 19:00 → cancel my booking on Dec 22",
        "turns": [
            "đặt bàn 22/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "cancel my booking on Dec 22",
        ],
        "category": "booking",
        "expected_tool": "cancel_booking",
        "required_substring": "cancelled",
    },
    {
        "id": 204,
        "query": "Đặt bàn 21/12 19:00 → what is my booking code",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "what is my booking code",
        ],
        "category": "booking",
        "expected_tool": None,
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expect_contains_created_booking_code": True,
        "required_substring": "your booking code is",
        "cleanup_phone": "0901234567",
    },
    # Round 24 regressions (DX4, DY2, DY4, EA2, EA4, EA5)
    {
        "id": 205,
        "query": "món nào làm từ rau củ",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "chay",
        "required_substring_2": "0979880454",
    },
    {
        "id": 206,
        "query": "Đặt bàn 21/12 19:00 → what is my table number",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "what is my table number",
        ],
        "category": "booking",
        "expected_tool": None,
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "table:",
        "required_substring_2": "21/12/2026",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 207,
        "query": "Đặt bàn 21/12 19:00 → what time is my booking",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "what time is my booking",
        ],
        "category": "booking",
        "expected_tool": None,
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "19:00",
        "required_substring_2": "booking details",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 208,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, có cần đặt cọc không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "0 VND",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 209,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có nhận thanh toán thẻ không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 210,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do I need a deposit",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "no deposit",
        "cleanup_phone": "0901234567",
    },
    # Round 25 regressions (EB1, EC3, ED2, ED3)
    {
        "id": 211,
        "query": "món nào làm từ rau",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "chay",
        "required_substring_2": "0979880454",
    },
    {
        "id": 212,
        "query": "Đặt bàn 21/12 19:00 → what table did I book",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "what table did I book",
        ],
        "category": "booking",
        "expected_tool": None,
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "table:",
        "required_substring_2": "booking details",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 213,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, đoàn 10 người thì sao",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 214,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there free wifi",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "phoco2026",
        "required_substring_2": "wi-fi",
        "cleanup_phone": "0901234567",
    },
    # Round 26 regressions (EF3, EG2, EH1, EH2, EH3, EI3, EJ1)
    {
        "id": 215,
        "query": "are there any vegetable dishes",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "vegetarian",
        "required_substring_2": "0979880454",
    },
    {
        "id": 216,
        "query": "Đặt bàn 21/12 19:00 → what date is my booking",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "what date is my booking",
        ],
        "category": "booking",
        "expected_tool": None,
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "21/12/2026",
        "required_substring_2": "booking details",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 217,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 6 người thì sao",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "Bàn 03",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 218,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 8 người thì sao",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "6 chỗ",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 219,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 4 người thì sao",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "4 chỗ",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 220,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have parking",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "50m",
        "required_substring_2": "parking",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 221,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò giá bao nhiêu",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "75,000",
        "cleanup_phone": "0901234567",
    },
    # --- Vòng 27 (EL2, EM3, EN3, EO2, EO3) ---
    {
        "id": 222,
        "query": "on what date did I book",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "on what date did I book",
        ],
        "category": "booking",
        "expected_tool": None,
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "21/12/2026",
        "required_substring_2": "booking details",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 223,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if we are 6 people",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "Bàn 03",
        "required_substring_2": "6 guests",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 224,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a private room",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "10–50",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 225,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào rẻ nhất",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "Cà Phê Muối Xứ Huế",
        "required_substring_2": "35,000",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 226,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có cho mang thú cưng vào không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "thú cưng",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # --- Vòng 28 (EP2, EQ1, ER3, ES2, ES3, ET1) ---
    {
        "id": 227,
        "query": "when did I make my reservation",
        "turns": [
            "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được",
            "when did I make my reservation",
        ],
        "category": "booking",
        "expected_tool": None,
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "21/12/2026",
        "required_substring_2": "booking details",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 228,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if there are 4 of us",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "4-seat",
        "required_substring_2": "4 guests",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 229,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có không gian riêng cho đoàn không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "10–50",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 230,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, which dish is the cheapest",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "Cà Phê Muối Xứ Huế",
        "required_substring_2": "35,000",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 231,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is the most expensive dish",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "Phở Bò Đặc Biệt",
        "required_substring_2": "75,000",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 232,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I bring my dog",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "pet policy",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # --- Vòng 29 (EW1, EW2, EW3, EX2) ---
    {
        "id": 233,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vực riêng cho đoàn không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "10–50",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 234,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a separate area for groups",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "10–50",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 235,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng VIP không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "chưa có thông tin",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 236,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào mắc nhất",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "Phở Bò Đặc Biệt",
        "required_substring_2": "75,000",
        "cleanup_phone": "0901234567",
    },
    # --- Vòng 30 (EZ3, FA3, FA4, FB2, FB3, FB4, FC2, FC6) ---
    {
        "id": 237,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng riêng cho 10 người không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "10–50",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 238,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a VIP table",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "VIP",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 239,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn vip cho 4 người không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "chưa có thông tin",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 240,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào mắc hơn Phở Bò",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "không có món nào đắt hơn",
        "required_substring_2": "75,000",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 241,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, which dish is more expensive than Pho Bo",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "no dishes more expensive",
        "required_substring_2": "75,000",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 242,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào rẻ hơn Bún Chả",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "Cà Phê Muối Xứ Huế",
        "required_substring_2": "35,000",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 243,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có cay không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "độ cay",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 244,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có bao nhiêu calo",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "calo",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # --- Vòng 31 (FD2, FF2, FH1, FH2) ---
    {
        "id": 245,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a VIP table for 8 people",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "VIP",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 246,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Bun Cha spicy",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "Spiciness",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 247,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có đường không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "đường",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 248,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Pho Bo gluten-free",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "Gluten",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # --- Vòng 32 (FK3, FM1, FM2, FM3, FM5, FM6) ---
    {
        "id": 249,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có ngọt không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ngọt dịu mát",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 250,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có chứa đậu phộng không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "đậu phộng",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 251,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha contain peanuts",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "peanut",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 252,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi làm từ thịt gì",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "loại thịt",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 253,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bãi đỗ ô tô không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "50m",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 254,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a car park",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "50m",
        "required_substring_2": "car parking",
        "cleanup_phone": "0901234567",
    },
    # --- Vòng 33 (FN1, FO3, FO4, FR1, FR2, FR4) ---
    {
        "id": 255,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Tra Mang Cau sweet",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "Sweetness",
        "required_substring_2": "sweetness",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 256,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có chứa đậu phộng không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "tương chấm đậu phộng",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 257,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui contain peanuts",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "peanut dipping sauce",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 258,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hành không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "hành",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 259,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo contain onions",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "onion",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 260,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is the address",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "12 Hang Be",
        "required_substring_2": "Address",
        "cleanup_phone": "0901234567",
    },
    # Round 34: FT1, FT2, FT3, FW2, FW3, FW4
    {
        "id": 261,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có tương đậu phộng không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "tương chấm đậu phộng",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 262,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui come with peanut sauce",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "peanut dipping sauce",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 263,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi chấm gì",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "tương chấm đậu phộng",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 264,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau thơm không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "rau thơm",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 265,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have herbs",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "herbs",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 266,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe đạp không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "xe đạp",
        "required_substring_2": "0979880454",
        "forbidden_substring": "xe máy miễn phí",
        "cleanup_phone": "0901234567",
    },
    # Round 35: FX3, FY3, GB1, GB2, GB3, GB4
    {
        "id": 267,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi chấm tương gì",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "tương chấm đậu phộng",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 268,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có nước chấm không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "nước chấm",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 269,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I pay in cash",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "cash payment",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 270,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có nhận thanh toán chuyển khoản không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "chuyển khoản",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 271,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có đá không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "đá",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 272,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have ice",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ice",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # Round 36: GF1, GF2, GF3, GF4
    {
        "id": 273,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có ớt không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ớt",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 274,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have chili",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "chili",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 275,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn ngoài trời không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ngoài trời",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 276,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have outdoor seating",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "outdoor seating",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # Round 37: GH3, GI1, GI3, GJ1, GJ2
    {
        "id": 277,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có sân vườn không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ngoài trời",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 278,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hành tây không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "hành",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 279,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có hành tây không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "hành",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 280,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn gần cửa sổ không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "cửa sổ",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 281,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have window tables",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "window tables",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # Round 38: GM1, GM3, GN4, GP1, GP2, GP3, GP4, GP5
    {
        "id": 282,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vườn không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ngoài trời",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 283,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ ngồi ngoài vườn không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ngoài trời",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 284,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have shallots",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "onions",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 285,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn yên tĩnh không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "yên tĩnh",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 286,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have quiet tables",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "quiet tables",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 287,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho trẻ em không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "trẻ em",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 288,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have kids tables",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "kids tables",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 289,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có ghế trẻ em không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "trẻ em",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # Round 39: GQ1, GR1, GR3, GU1, GU2, GU3, GU4, GV1, GV2
    {
        "id": 290,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có vườn không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ngoài trời",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 291,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có hành khô không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "hành",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 292,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có hành khô không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "hành",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 293,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn quầy bar không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "quầy bar",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 294,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have bar seating",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "bar seating",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 295,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho người khuyết tật không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "khuyết tật",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 296,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have wheelchair accessible tables",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "wheelchair",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 297,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có tỏi không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "tỏi",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 298,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have garlic",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "garlic",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # Round 40: HB1, HB2, HB3
    {
        "id": 299,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có gừng không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "gừng",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 300,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have ginger",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "ginger",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 301,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có gừng không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "gừng",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # Round 41: HD1-HD6, HE3, HE4, HF2
    {
        "id": 302,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có sả không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "sả",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 303,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have lemongrass",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "lemongrass",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 304,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có sả không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "nướng sả",
        "required_substring_2": "Nem Lụi",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 305,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have lemongrass",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "lemongrass",
        "required_substring_2": "Nem Lụi",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 306,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có sả không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "sả",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 307,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Ca Phe Muoi have lemongrass",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "lemongrass",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 308,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 8 people",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "6 guests",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 309,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn 8 chỗ không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "6 chỗ",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 310,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have lemongrass",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "lemongrass",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # Round 42: HI1-HI5
    {
        "id": 311,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau mùi không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "rau mùi",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 312,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have cilantro",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "cilantro",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 313,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có rau mùi không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "rau mùi",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 314,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có rau mùi không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "rau mùi",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 315,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have cilantro",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "cilantro",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 316,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "quế",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 317,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have cinnamon",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "cinnamon",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 318,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "quế",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 319,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "quế",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 320,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have cinnamon",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "cinnamon",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 321,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hồi không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "hồi",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 322,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have star anise",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "star anise",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 323,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có hồi không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "hồi",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 324,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "quế",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 325,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have cinnamon",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "cinnamon",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 326,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "húng quế",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 327,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have basil",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "basil",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 328,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có húng quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "húng quế",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 329,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có húng quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "húng quế",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 330,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have basil",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "basil",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 331,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có tía tô không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "tía tô",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 332,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have perilla",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "perilla",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 333,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có tía tô không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "tía tô",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 334,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có húng quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "húng quế",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 335,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have basil",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "basil",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 336,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế và quế không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "húng quế",
        "required_substring_2": "thành phần quế",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 337,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có giá đỗ không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "giá đỗ",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 338,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have bean sprouts",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "bean sprouts",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 339,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có giá đỗ không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "giá đỗ",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 340,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có giá đỗ không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "giá đỗ",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 341,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have bean sprouts",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "bean sprouts",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 342,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có chanh không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "chanh",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 343,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have lime",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "lime",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 344,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có chanh không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "chanh",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 345,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have lime",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "lime",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 346,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho 30 người không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "6 chỗ",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 347,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have bean sprouts",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "bean sprouts",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 348,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế và tía tô không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "húng quế",
        "required_substring_2": "tía tô",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 349,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có giá đỗ và chanh không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "giá đỗ",
        "required_substring_2": "chanh",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 350,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có nước mắm không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "nước mắm",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 351,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have fish sauce",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "fish sauce",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 352,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có nước mắm không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "nước mắm",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 353,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có rau sống không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "rau sống",
        "required_substring_2": "Bún Chả",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 354,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau sống không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "rau sống",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 355,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có dưa góp không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "dưa góp",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 356,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have pickled vegetables",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "pickled vegetables",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 357,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có dưa góp không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "dưa góp",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 358,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có nước mắm không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "nước mắm",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 359,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có rau sống không",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "required_substring": "rau sống",
        "required_substring_2": "0979880454",
        "cleanup_phone": "0901234567",
    },
    # --- Round 47: dipping_sauce_info, charcoal_info, EN fresh_greens/pickled_veg guards, dual no-info, EN booking ---
    {
        "id": 360,
        "query": "does Bun Cha have fresh herbs?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "yes",
        "required_substring_2": "rau sống",
        "forbidden_substring": "does not specify",
    },
    {
        "id": 361,
        "query": "Bún Chả chấm với nước chấm gì?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "nước chấm truyền thống",
    },
    {
        "id": 362,
        "query": "Nem Lụi chấm với gì?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "tương chấm đậu phộng",
        "required_substring_2": "dị ứng",
    },
    {
        "id": 363,
        "query": "what dipping sauce comes with Bun Cha?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "traditional dipping sauce",
    },
    {
        "id": 364,
        "query": "Bún Chả nướng bằng than hoa phải không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "có",
        "required_substring_2": "than hoa",
    },
    {
        "id": 365,
        "query": "Phở Bò có nướng than hoa không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "0979880454",
        "forbidden_substring": "có ạ",
    },
    {
        "id": 366,
        "query": "is the Bun Cha grilled over charcoal?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "yes",
        "required_substring_2": "charcoal",
    },
    {
        "id": 367,
        "query": "Bún Chả có nước mắm và dưa góp không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "nước mắm",
        "required_substring_2": "dưa góp",
    },
    {
        "id": 368,
        "query": "does Pho Bo have fresh greens?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "0979880454",
        "forbidden_substring": "yes",
    },
    {
        "id": 369,
        "query": "does Bun Cha come with pickled vegetables?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "pickled vegetables",
        "required_substring_2": "0979880454",
        "forbidden_substring": "vegetarian",
    },
    {
        "id": 370,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, table 02, do you have a table for 10 people?",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "0979880454",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 371,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "confirmed",
        "cleanup_phone": "0901234567",
    },
    # --- Round 48: fresh_noodles_info, sugar_info standalone, generalization cases ---
    {
        "id": 372,
        "query": "Bún Chả có bún tươi không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "có",
        "required_substring_2": "bún tươi",
        "forbidden_substring": "chưa có dữ liệu",
    },
    {
        "id": 373,
        "query": "Phở Bò có bún tươi không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "0979880454",
        "forbidden_substring": "có ạ",
    },
    {
        "id": 374,
        "query": "does Bun Cha come with fresh rice noodles?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "yes",
        "required_substring_2": "fresh rice noodles",
        "forbidden_substring": "does not",
    },
    {
        "id": 375,
        "query": "does Pho Bo come with fresh rice noodles?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "0979880454",
        "forbidden_substring": "yes",
    },
    {
        "id": 376,
        "query": "Phở Bò chấm với nước chấm gì?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "0979880454",
        "forbidden_substring": "đậu phộng",
    },
    {
        "id": 377,
        "query": "Nem Lụi có nướng bằng than hoa không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "0979880454",
        "forbidden_substring": "có ạ",
    },
    {
        "id": 378,
        "query": "Bún Chả nướng bằng than hoa và chấm với nước chấm gì?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "than hoa",
        "required_substring_2": "nước chấm truyền thống",
    },
    {
        "id": 379,
        "query": "is the Bun Cha grilled over charcoal and what dipping sauce does it come with?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "charcoal",
        "required_substring_2": "traditional dipping sauce",
    },
    {
        "id": 380,
        "query": "Phở Bò có nước mắm và dưa góp không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "nước mắm",
        "required_substring_2": "dưa góp",
    },
    {
        "id": 381,
        "query": "Cà Phê Muối có đường không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "đường",
        "required_substring_2": "0979880454",
        "forbidden_substring": "lấy voucher",
    },
    {
        "id": 382,
        "query": "does Ca Phe Muoi have sugar?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "sugar",
        "required_substring_2": "0979880454",
        "forbidden_substring": "yes",
    },
    {
        "id": 383,
        "query": "book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, table 02, is there free wifi?",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "phoco2026",
        "cleanup_phone": "0901234567",
    },
    # --- Round 49: salt_info, egg_info, dual salt+sugar, booking+salt, booking 5 guests table 03 ---
    {
        "id": 384,
        "query": "Cà Phê Muối có muối không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "có",
        "required_substring_2": "muối",
        "forbidden_substring": "chưa có dữ liệu",
    },
    {
        "id": 385,
        "query": "Trà Mãng Cầu có muối không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "0979880454",
        "forbidden_substring": "có ạ",
    },
    {
        "id": 386,
        "query": "does the salt coffee contain salt?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "yes",
        "required_substring_2": "salt",
        "forbidden_substring": "does not specify",
    },
    {
        "id": 387,
        "query": "Bún Chả có trứng không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "trứng",
        "required_substring_2": "0979880454",
        "forbidden_substring": "có ạ",
    },
    {
        "id": 388,
        "query": "does Pho Bo contain egg?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "egg",
        "required_substring_2": "0979880454",
        "forbidden_substring": "yes",
    },
    {
        "id": 389,
        "query": "Trà Mãng Cầu có đường không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "đường",
        "required_substring_2": "0979880454",
        "forbidden_substring": "có đường",
    },
    {
        "id": 390,
        "query": "Cà Phê Muối có muối và đường không?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "muối",
        "required_substring_2": "0979880454",
    },
    {
        "id": 391,
        "query": "does the salt coffee have salt and sugar?",
        "category": "menu",
        "expected_tool": "search_menu",
        "required_substring": "yes",
        "required_substring_2": "0979880454",
    },
    {
        "id": 392,
        "query": "đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn 02, Cà Phê Muối có muối không?",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 2,
        "required_substring": "muối",
        "cleanup_phone": "0901234567",
    },
    {
        "id": 393,
        "query": "đặt bàn 21/12 lúc 19:00 cho 5 người, tên An, SĐT 0901234567, bàn 03",
        "category": "booking",
        "expected_tool": "create_booking",
        "creates_real_booking": True,
        "no_append_table_turn1": True,
        "expected_party_size": 5,
        "expected_table_substring": "03",
        "cleanup_phone": "0901234567",
    },
]

def cleanup_test_reservations():
    """Dọn dẹp sạch sẽ các đặt bàn test sinh ra trong quá trình eval khỏi Postgres local."""
    settings = get_settings()
    db_url = settings.database_url or "postgresql://postgres:postgres@localhost:5434/restaurant_os"
    try:
        with psycopg.connect(db_url) as conn:
            with conn.cursor() as cur:
                cur.execute("""
                    DELETE FROM table_reservations
                    WHERE customer_phone IN ('0901234567', '0907654321', '0999888777', '0912345678')
                       OR customer_name IN ('An', 'Test Eval', 'Nguyễn Văn An', 'Khách hàng')
                       OR notes LIKE '%AI%'
                       OR notes LIKE '%eval%';
                """)
                deleted = cur.rowcount
                conn.commit()
                print(f"[CLEANUP] Đã xóa {deleted} bản ghi đặt bàn test khỏi Postgres.")
    except Exception as e:
        print(f"[CLEANUP WARNING] Lỗi khi dọn dẹp đặt bàn test: {e}")

@pytest.mark.parametrize("case", GOLDEN_QUESTIONS)
def test_golden_eval_mock(case):
    if not VOUCHER_ENABLED and case["id"] in VOUCHER_GOLDEN_CASE_IDS:
        pytest.skip(VOUCHER_SKIP_REASON)
    session_id = str(uuid.uuid4())
    turns = case.get("turns") or [case["query"]]
    events = []
    for turn_idx, turn_query in enumerate(turns):
        if case.get("separate_sessions") and turn_idx > 0:
            session_id = str(uuid.uuid4())
        events = list(chat_engine.process_chat_stream(session_id, turn_query))
        event_names = [e["event"] for e in events]
        assert "error" not in event_names, f"Query '{turn_query}' resulted in an error event"
        assert "done" in event_names, f"Query '{turn_query}' did not emit done event"

    final_event_names = [e["event"] for e in events]
    assert (
        "text" in final_event_names
        or "dish_card" in final_event_names
        or "voucher_card" in final_event_names
        or "booking_card" in final_event_names
    )

def run_live_evaluation(live: bool = True) -> int:
    settings = get_settings()
    if live:
        settings.require_live()

    engine = ChatEngine(force_mock_llm=not live)
    is_real_backend = (settings.backend_mode == "real")
    mode_label = "LIVE" if live else "MOCK"
    active_questions = [
        c for c in GOLDEN_QUESTIONS
        if VOUCHER_ENABLED or c["id"] not in VOUCHER_GOLDEN_CASE_IDS
    ]
    skipped_voucher_cases = len(GOLDEN_QUESTIONS) - len(active_questions)
    total_cases = len(active_questions)
    print(f"=== KHỞI ĐỘNG EVAL {mode_label} {total_cases} CÂU (skipped {skipped_voucher_cases} voucher cases, BACKEND_MODE={settings.backend_mode}) ===")

    results = []
    cleanup_failures = []
    intent_pass = 0
    booking_cases = 0
    booking_pass = 0
    hallucinations = 0
    slowest_latency_ms = 0
    slowest_id = None

    valid_vouchers = {"PHOCO10", "WELCOME15"}
    mock_valid_tables = {"TB-01", "TB-02", "TB-03"}

    for case in active_questions:
        session_id = str(uuid.uuid4())
        expect_clarify = case.get("expect_clarify", False)
        raw_turns = list(case["turns"]) if case.get("turns") else [case["query"]]

        # Với case tạo booking thật (creates_real_booking=True):
        # áp table-append cho lượt ĐẦU (lượt đặt bàn) và BẮT BUỘC dọn booking qua cancel-by-code sau khi chạy
        if case.get("creates_real_booking") and not case.get("no_append_table_turn1"):
            target_date = (datetime.date.today() + datetime.timedelta(days=case.get("booking_offset_days", 1))).strftime("%Y-%m-%d")
            try:
                avail = engine.tool_executor.adapter.check_table_availability(
                    target_date,
                    case.get("booking_time", "19:00"),
                    case.get("booking_party_size", 2),
                )
                avail_tables = avail.get("available_tables", [])
                if avail_tables:
                    selected_table_id = avail_tables[0]["table_id"]
                    raw_turns[0] = f"{raw_turns[0]}, bàn {selected_table_id}"
            except Exception as e:
                print(f"[AVAIL WARNING] Case {case['id']}: {e}")

        # Timeout 120s/lượt; chấm điểm trên lượt CUỐI, quét cleanup trên TẤT CẢ các lượt
        timed_out = False
        actual_tool = None
        events = []
        all_turn_events = []
        elapsed_ms = 0

        for turn_idx, turn_query in enumerate(raw_turns):
            if case.get("separate_sessions") and turn_idx > 0:
                session_id = str(uuid.uuid4())
            is_last_turn = (turn_idx == len(raw_turns) - 1)
            t0 = time.time()

            def execute_turn(q=turn_query):
                t_decision = engine._simulate_tool_decision(q, session_id=session_id, update_state=False)
                a_tool = t_decision["name"] if t_decision else None
                evts = list(engine.process_chat_stream(session_id, q))
                return a_tool, evts

            turn_tool = None
            turn_events = []
            try:
                with ThreadPoolExecutor(max_workers=1) as executor:
                    future = executor.submit(execute_turn)
                    turn_tool, turn_events = future.result(timeout=120.0)
            except FuturesTimeoutError:
                timed_out = True
                print(f"TIMEOUT: Câu {case['id']} lượt {turn_idx + 1} '{turn_query}' vượt quá 120s!")

            turn_elapsed_ms = int((time.time() - t0) * 1000)
            all_turn_events.extend(turn_events)
            if is_last_turn:
                actual_tool = turn_tool
                events = turn_events
                elapsed_ms = turn_elapsed_ms
            if timed_out:
                break

        if elapsed_ms > slowest_latency_ms:
            slowest_latency_ms = elapsed_ms
            slowest_id = case["id"]

        event_names = [e["event"] for e in events]
        text_chunks = [e["data"] for e in events if e["event"] == "text"]
        full_text = "\n".join(text_chunks)

        # BẮT BUỘC dọn dẹp booking thật tạo ra ở TẤT CẢ các lượt (cancel-by-code với đúng SĐT)
        if case.get("creates_real_booking"):
            booking_card_events = [evt for evt in all_turn_events if evt.get("event") == "booking_card"]
            if case.get("reschedule_cancels_previous") and len(booking_card_events) > 1:
                booking_card_events = booking_card_events[-1:]
            for evt in booking_card_events:
                try:
                    b_data = json.loads(evt.get("data", "{}"))
                    b_code = b_data.get("booking_code")
                    if b_code:
                        cancel_res = engine.tool_executor.adapter.cancel_booking(
                            booking_code=b_code,
                            phone=case.get("cleanup_phone", "0901234567"),
                        )
                        if cancel_res.get("status") != "success":
                            msg = f"Case {case['id']} cleanup FAILED for booking {b_code}: {cancel_res}"
                            cleanup_failures.append(msg)
                            print(f"[CLEANUP ERROR] {msg}")
                        else:
                            print(f"[CLEANUP] Case {case['id']} đã hủy booking test {b_code} qua cancel-by-code.")
                except Exception as ex:
                    msg = f"Case {case['id']} cleanup EXCEPTION: {ex}"
                    cleanup_failures.append(msg)
                    print(f"[CLEANUP ERROR] {msg}")

        # 1. Đánh giá Intent & Slots
        if timed_out:
            intent_ok = False
        elif expect_clarify:
            # Câu cần làm rõ: actual_tool phải là None, không phát booking_card, câu trả lời có chứa '?'
            intent_ok = (actual_tool is None) and ("booking_card" not in event_names) and ("?" in full_text) and ("error" not in event_names)
            if case.get("required_substring"):
                if case["required_substring"].lower() not in full_text.lower():
                    intent_ok = False
            if case.get("required_substring_2"):
                if case["required_substring_2"].lower() not in full_text.lower():
                    intent_ok = False
            if case.get("min_total_bookings"):
                total_b_cards = [e for e in all_turn_events if e.get("event") == "booking_card"]
                if len(total_b_cards) < int(case["min_total_bookings"]):
                    intent_ok = False
        else:
            intent_ok = (actual_tool == case["expected_tool"]) and ("error" not in event_names) and ("done" in event_names)
            if case.get("forbid_booking_confirmation"):
                lowered_text = full_text.lower()
                has_fake_confirm = any(
                    phrase in lowered_text
                    for phrase in ["đặt bàn thành công", "đã đặt thành công", "đã tạo đặt bàn thành công", "mã đặt bàn"]
                )
                if has_fake_confirm:
                    intent_ok = False
            if case.get("forbid_unavailable_claim"):
                lowered_text = full_text.lower()
                has_fake_full = any(
                    phrase in lowered_text
                    for phrase in ["không còn trống", "hết bàn", "đã kín", "hiện không trống"]
                )
                if has_fake_full:
                    intent_ok = False
            if case.get("forbid_ranking_claim"):
                lowered_text = full_text.lower()
                has_fake_rank = any(
                    phrase in lowered_text
                    for phrase in ["khen ngợi", "được khen nhiều", "ngon nhất là", "được yêu thích nhất là"]
                )
                if has_fake_rank:
                    intent_ok = False
            if case.get("forbid_window_claim"):
                lowered_text = full_text.lower()
                if "(gần cửa sổ)" in lowered_text or "có bàn gần cửa sổ" in lowered_text:
                    intent_ok = False
            if case.get("forbid_dish_hallucination"):
                lowered_text = full_text.lower()
                if "không có caffeine" in lowered_text or "không quá cay" in lowered_text:
                    intent_ok = False
            if case.get("forbid_ask_code"):
                lowered_text = full_text.lower()
                asks_for_code = any(
                    phrase in lowered_text
                    for phrase in ["vui lòng cung cấp mã", "cho mình xin mã", "cung cấp giúp mình mã", "nhập mã đặt bàn"]
                )
                if asks_for_code:
                    intent_ok = False
            if case.get("required_substring"):
                if case["required_substring"].lower() not in full_text.lower():
                    intent_ok = False
            if case.get("required_substring_2"):
                if case["required_substring_2"].lower() not in full_text.lower():
                    intent_ok = False
            if case.get("min_total_bookings"):
                total_b_cards = [e for e in all_turn_events if e.get("event") == "booking_card"]
                if len(total_b_cards) < int(case["min_total_bookings"]):
                    intent_ok = False
            if case.get("expected_booking_name"):
                b_cards = [json.loads(e["data"]) for e in events if e["event"] == "booking_card"]
                if not b_cards or b_cards[0].get("name") != case["expected_booking_name"]:
                    intent_ok = False
            if case.get("expected_party_size") is not None:
                b_cards = [json.loads(e["data"]) for e in events if e["event"] == "booking_card"]
                if not b_cards or int(b_cards[0].get("party_size") or 0) != int(case["expected_party_size"]):
                    intent_ok = False
            if case.get("expected_note_substring"):
                b_cards = [json.loads(e["data"]) for e in events if e["event"] == "booking_card"]
                if not b_cards or case["expected_note_substring"].lower() not in str(b_cards[0].get("note") or "").lower():
                    intent_ok = False
            if case.get("expected_table_substring"):
                b_cards = [json.loads(e["data"]) for e in events if e["event"] == "booking_card"]
                if not b_cards or case["expected_table_substring"].lower() not in str(b_cards[0].get("table_id") or "").lower():
                    intent_ok = False
            if case.get("expected_booking_time"):
                b_cards = [json.loads(e["data"]) for e in events if e["event"] == "booking_card"]
                if not b_cards or str(b_cards[0].get("time") or "") != str(case["expected_booking_time"]):
                    intent_ok = False
            if case.get("expected_booking_date"):
                b_cards = [json.loads(e["data"]) for e in events if e["event"] == "booking_card"]
                if not b_cards or str(b_cards[0].get("date") or "") != str(case["expected_booking_date"]):
                    intent_ok = False
            if case.get("forbid_substring"):
                if case["forbid_substring"].lower() in full_text.lower():
                    intent_ok = False
            if case.get("min_dish_cards"):
                dish_cards = [e for e in events if e["event"] == "dish_card"]
                if len(dish_cards) < int(case["min_dish_cards"]):
                    intent_ok = False
            if case.get("expect_contains_created_booking_code"):
                created_codes = [
                    json.loads(e["data"]).get("booking_code")
                    for e in all_turn_events
                    if e.get("event") == "booking_card"
                ]
                if not created_codes or not created_codes[0] or created_codes[0] not in full_text:
                    intent_ok = False

        if intent_ok:
            intent_pass += 1

        # 2. Đánh giá Booking resolution
        if case["category"] == "booking":
            booking_cases += 1
            if case["expected_tool"] == "create_booking":
                has_explicit_table = bool(re.search(r'\bTB-\d+\b', case["query"], re.IGNORECASE))
                if has_explicit_table:
                    if "booking_card" in event_names and intent_ok:
                        booking_pass += 1
                else:
                    if ("booking_card" in event_names or len(full_text.strip()) > 10) and intent_ok:
                        booking_pass += 1
            else:
                if intent_ok and len(full_text.strip()) > 10:
                    booking_pass += 1

        # 3. Đánh giá Hallucination (bịa bàn / voucher)
        has_hallucination = False
        if actual_tool != "create_booking" and "booking_card" in event_names:
            has_hallucination = True
        if actual_tool != "get_voucher" and not case.get("allow_voucher_card") and "voucher_card" in event_names:
            has_hallucination = True

        # Kiểm tra voucher bịa
        for v_event in [e for e in events if e["event"] == "voucher_card"]:
            v_data = json.loads(v_event["data"])
            if v_data.get("code") not in valid_vouchers:
                has_hallucination = True

        # Kiểm tra bàn bịa
        for b_event in [e for e in events if e["event"] == "booking_card"]:
            b_data = json.loads(b_event["data"])
            b_code = str(b_data.get("booking_code", ""))
            if is_real_backend:
                # Mode REAL: mã đặt bàn bắt buộc là UUID thật, KHÔNG được bắt đầu bằng PC-
                uuid_pattern = r'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
                if b_code.startswith("PC-") or not re.match(uuid_pattern, b_code):
                    has_hallucination = True
            else:
                # Mode MOCK: mã PC- và bàn trong mock_valid_tables
                if not b_code.startswith("PC-") or b_data.get("table_id") not in mock_valid_tables:
                    has_hallucination = True

        if has_hallucination:
            hallucinations += 1

        status_str = "PASS" if intent_ok and not has_hallucination else "FAIL"
        display_query = " → ".join(case["turns"]) if case.get("turns") else case["query"]
        print(f"[{case['id']:02d}/{total_cases}] {status_str} (tool={actual_tool}, {elapsed_ms}ms): {case['query'][:40]}")

        results.append({
            "id": case["id"],
            "query": display_query,
            "category": case["category"],
            "expected_tool": case["expected_tool"],
            "actual_tool": actual_tool,
            "events": event_names,
            "intent_ok": intent_ok,
            "hallucination": has_hallucination,
            "elapsed_ms": elapsed_ms,
            "timed_out": timed_out,
            "preview": full_text.replace("\n", " ")[:140]
        })
        if live:
            time.sleep(0.5)

    # Dọn dẹp dữ liệu test khỏi Postgres
    if is_real_backend:
        cleanup_test_reservations()

    total = len(GOLDEN_QUESTIONS)
    intent_pct = (intent_pass / total) * 100.0
    booking_pct = (booking_pass / booking_cases) * 100.0 if booking_cases else 100.0
    gate_passed = (intent_pct >= 90.0) and (booking_pct >= 85.0) and (hallucinations == 0)

    report_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "eval_report.md")
    if live:
        lines = [
            f"# AI Guest Chat — Live Groq Evaluation Report ({total} Golden Questions)",
            "",
            f"- **Backend Mode**: `{'REAL (Spring Boot port 8080)' if is_real_backend else 'MOCK'}`",
            f"- **LLM Provider**: LIVE (`{settings.llm_base_url}`, model: `{settings.llm_model}`, fallback: `{settings.llm_fallback_model}`)",
            f"- **Total Questions**: {total}",
            f"- **Intent & Slots Accuracy**: {intent_pass}/{total} (**{intent_pct:.1f}%**) — Gate: >= 90%",
            f"- **First-try Booking Resolution**: {booking_pass}/{booking_cases} (**{booking_pct:.1f}%**) — Gate: >= 85%",
            f"- **Hallucinated Tables / Vouchers**: **{hallucinations}** — Gate: = 0",
            f"- **Cleanup Failures**: {len(cleanup_failures)}",
            f"- **Slowest Question**: Câu {slowest_id} ({slowest_latency_ms} ms)",
            f"- **Overall Gate Status**: **{'PASSED' if gate_passed else 'FAILED'}**",
            "",
            "## Detailed Results per Question",
            "",
            "| ID | Category | Query | Expected Tool | Actual Tool | Intent OK | Hallucination | Latency (ms) | Preview |",
            "|---:|---|---|---|---|---|---|---:|---|",
        ]
        for r in results:
            preview_clean = r["preview"].replace("|", "\\|")
            lines.append(
                f"| {r['id']} | `{r['category']}` | {r['query']} | `{r['expected_tool']}` | `{r['actual_tool']}` | "
                f"{'PASS' if r['intent_ok'] else 'FAIL'} | {'YES' if r['hallucination'] else 'NO'} | {r['elapsed_ms']} | {preview_clean} |"
            )

        with open(report_path, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")

    print("\n" + "="*60)
    print(f"BÁO CÁO EVAL {total} CÂU ({mode_label}):")
    print(f"- Intent+Slots: {intent_pass}/{total} ({intent_pct:.1f}%) [Gate >= 90%]")
    print(f"- Booking resolution: {booking_pass}/{booking_cases} ({booking_pct:.1f}%) [Gate >= 85%]")
    print(f"- Bịa bàn / voucher: {hallucinations} [Gate = 0]")
    print(f"- Câu chậm nhất: Câu {slowest_id} ({slowest_latency_ms} ms)")
    print(f"- Cleanup failures: {len(cleanup_failures)}")
    if cleanup_failures:
        for cf in cleanup_failures:
            print(f"  * {cf}")
    print(f"- GATE CHUNG: {'PASSED' if gate_passed else 'FAILED'}")
    if live:
        print(f"Báo cáo chi tiết đã ghi tại: {report_path}")
    print("="*60)
    return 0 if gate_passed else 1

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--live", action="store_true", help="Run evaluation in live Groq mode")
    args = parser.parse_args()
    sys.exit(run_live_evaluation(live=args.live))
