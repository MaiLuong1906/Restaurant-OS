# Báo cáo Vòng 18 (Test + Fix) — AI Chat Live Widget

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Commit trước khi sửa:** `431167b` (`origin/dev` tại `342dc0a`)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), Postgres 5434 (`restaurant-os-pgvector`), `ai-service` 8000 (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright + system Chrome.
- **Ngày hệ thống:** Thứ Tư 09/12/2026.

---

## Phần A — Kết quả test 17 case (trước khi sửa)

- **PASS:** 8/17 (`CS1, CS3, CS4, CT3, CV1, CV3, CW1, CW2`)
- **FAIL:** 9/17 (`CS2, CT1, CT2, CT4, CU1, CU2, CU3, CV2, CW3`)
- **NEEDS_MUSE_DECISION:** 0/17
- **Dọn DB sau Phần A:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.

| Case | Nhóm | Kết quả | Tóm tắt hành vi thực tế (trước khi sửa) |
| :--- | :--- | :--- | :--- |
| CS1 | Cụm từ nhờ chọn bàn | PASS | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, quán chọn giúp mình"` → tạo đơn trên Bàn 02. |
| CS2 | Cụm từ nhờ chọn bàn | **FAIL** | `"nhờ bạn chọn bàn"` không khớp `_is_any_table_phrase` → hỏi chọn bàn thay vì tạo đơn. |
| CS3 | Cụm từ nhờ chọn bàn | PASS | `"tùy quán chọn bàn"` → tạo đơn trên Bàn 02. |
| CS4 | Cụm từ nhờ chọn bàn | PASS | 2 bước không nói chọn bàn → kiểm tra bàn trống, sau đó `"chọn đại 1 bàn"` → tạo đơn. |
| CT1 | Hỏi chính sách tiếng Anh | **FAIL** | `"do you have a private room"` → rơi về câu chào tiếng Việt mặc định. |
| CT2 | Hỏi chính sách tiếng Anh | **FAIL** | `"do you allow pets"` → trả tiếng Việt thay vì tiếng Anh. |
| CT3 | Hỏi chính sách tiếng Anh | PASS | `"do you have outdoor seating"` → trả tiếng Anh + hotline `0979880454`. |
| CT4 | Hỏi chính sách tiếng Anh | **FAIL** | `"is there free wifi"` → khi Groq cooldown rơi về chunk RAG tiếng Việt thay vì tiếng Anh (`phoco2026`). |
| CU1 | Đặt bàn tiếng Anh | **FAIL** | `"my name is An"` chưa được trích xuất → hỏi lại tên/SĐT/bàn. |
| CU2 | Đặt bàn + chính sách tiếng Anh | **FAIL** | `"book a table for 2 on 22 Dec at 7pm and what time do you close"` → bỏ sót ý giờ đóng cửa `22:30` và trả tiếng Việt. |
| CU3 | Đặt bàn tiếng Anh | **FAIL** | `"book a table for 2 on Dec 22 at 7pm, my name is An, phone 0901234567, any table is fine"` → chưa trích xuất `"my name is An"`. |
| CV1 | Năm mới / giáp Tết | PASS | `"đặt bàn 01/01 lúc 19:00..."` → lăn sang `2027-01-01` đúng. |
| CV2 | Chọn bàn ngay lượt 1 | **FAIL** | `"đặt bàn 31/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, chọn Bàn 01"` → hỏi chọn bàn do phiên mới chưa có `last_available_tables` và regex bắt nhầm `bàn 31` trong `31/12`. |
| CV3 | Đặt bàn 2 bước 31/12 | PASS | Lượt 1 kiểm tra bàn trống 31/12, lượt 2 chọn Bàn 04 → tạo đơn đúng. |
| CW1 | Hỏi thực đơn tiếng Anh | PASS | `"what vegetarian dishes do you have"` → trả kết quả đúng. |
| CW2 | Hỏi giá món tiếng Anh | PASS | `"how much is the beef pho"` → trả `Phở Bò Đặc Biệt` 75.000 VND. |
| CW3 | Lọc giá tiếng Anh | **FAIL** | `"which dishes are under 50000"` → rơi về fallback tiếng Việt chung, không gọi `search_menu`. |

---

## Phần B — Sửa 9 bug & kiểm chứng

### 1. Các thay đổi trong `ai-service/services/chat_engine.py`
1. **CS2 (`_is_any_table_phrase`)**: bổ sung `"nhờ bạn chọn"`, `"nhờ quán chọn"`, `"nhờ em chọn"`, `"nhờ nhà hàng chọn"` (có dấu & không dấu).
2. **Helper `_is_english_message`**: nhận diện câu hỏi thuần tiếng Anh (không dấu/từ tiếng Việt, có từ khóa tiếng Anh) để trả lời đúng ngôn ngữ khi fallback hoặc không gọi LLM.
3. **CT1, CT2, CT4**:
   - `private room` / `private dining` → trả tiếng Anh theo `policy_faq.md` (private space & long tables for 10–50 guests, max 6 per standard table, hotline `0979880454`).
   - `pets` → trả tiếng Anh thừa nhận chưa có thông tin + hotline `0979880454`.
   - `wifi` fallback khi Groq cooldown → trả tiếng Anh (`free high-speed Wi-Fi, password: phoco2026`).
4. **CU1 & CU3**: trích xuất tên tiếng Anh `(?:my\s+name\s+is|name\s+is|name\s*:)` và bổ sung stop word `phone|tel|any table`; format câu xác nhận `create_booking` fallback bằng tiếng Anh khi câu hỏi là tiếng Anh.
5. **CU2**: bổ sung cụm tiếng Anh (`what time do you close`, `closing time`, `opening hours`, `open until`, `where are you`, `your address`) vào `extra_policy_topics`, và format fallback `check_table_availability` + policy suffix bằng tiếng Anh (`10:00 – 22:30`).
6. **CV2**:
   - Sửa `_resolve_table_id_by_name`: loại trừ ngày/giờ theo sau số (vd `31/12`) và duyệt ngược `finditer` để ưu tiên `"chọn Bàn 01"`.
   - Khi đủ thông tin khách và tin nhắn có tên bàn (`bàn 01` / `table 1`) nhưng `chosen_tid` còn rỗng ở lượt 1 → chủ động tra `check_table_availability` và ánh xạ sang `table_id` thật để đặt ngay đúng bàn.
7. **CW3**: bổ sung `dish|dishes|menu` vào `menu_word_regex`, bổ sung `under|below|less than` & `over|above|more than` vào `strict_under`/`strict_over`/`budget_vnd_match`/`min_vnd_match`, và format fallback `search_menu` bằng tiếng Anh.

### 2. Golden cases & Unit tests bổ sung
- `ai-service/tests/eval_golden.py`: thêm **9 golden cases (Cases 170–178)** cho `CS2, CT1, CT2, CT4, CU1, CU2, CU3, CV2, CW3`.
- `ai-service/tests/test_chat_and_tools.py`: thêm **4 unit tests** (`test_english_name_extraction_and_any_table_nho_ban_chon`, `test_turn1_named_table_resolves_for_create_booking`, `test_english_under_price_menu_query`, `test_english_policy_fallbacks_private_room_pets_wifi`).

### 3. Kết quả kiểm chứng sau khi sửa
- **`py_compile`**: PASS (0 lỗi).
- **Mock `pytest`**: **272/272 PASS** (`94 passed` unit/integration + `178 passed` golden mock).
- **Live eval 178 câu (`BACKEND_MODE=real`, BE 8080)**:
  - **Intent+Slots:** `177/178 (99.4%)` — duy nhất **Case 71 (`"quán ở đâu"`)** FAIL do cả 5 Groq API key cooldown (rate-limit).
  - **Booking resolution:** `74/74 (100.0%)`.
  - **Hallucination:** `0`.
  - **Cleanup failures:** `0`.
  - **Cases 170–178:** **9/9 PASS**.
- **Re-test 9 case FAIL qua widget live (`localhost:3001`)**: **9/9 PASS** (`CS2` Bàn 02, `CT1` English private space + `0979880454`, `CT2` English pets + `0979880454`, `CT4` English Wi-Fi `phoco2026`, `CU1` Bàn 02 `2026-12-21 19:00`, `CU2` English 4 tables 22/12 + `10:00 – 22:30`, `CU3` Bàn 02 `2026-12-22 19:00`, `CV2` đúng **Bàn 01** `2026-12-31 19:00`, `CW3` English + 2 dish cards 35k/40k).
- **Dọn DB cuối vòng:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.
- **Dừng server dev:** Đã tắt `ai-service:8000` và `FE:3001`.
