# Báo cáo Vòng 19 (Test + Fix) — AI Chat Live Widget

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head trước khi chạy:** `80fd6b8` (`origin/dev` tại `342dc0a`)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), Postgres 5434 (`restaurant-os-pgvector`), `ai-service` 8000 (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright + system Chrome.
- **Ngày hệ thống:** Thứ Tư 09/12/2026.

---

## Phần A — Kết quả test 17 case (trước khi sửa)

- **PASS:** 10/17 (`CX1, CX2, CX3, CY4, CZ1, CZ2, CZ3, DA1, DA2, DB1`)
- **FAIL:** 7/17 (`CX4, CY1, CY2, CY3, DB2, DB3, DB4`)
- **NEEDS_MUSE_DECISION:** 0/17
- **Dọn DB sau Phần A:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.

| Case | Input | Kết quả thực tế (trước khi sửa) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| CX1 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, nhờ quán chọn bàn` | Tạo đơn `CONFIRMED` trên Bàn 02 (21/12 19:00, 2 người). | PASS | Lần gọi đầu chạm timeout cold-start embedding, gọi lại sau warm-up pass đúng. |
| CX2 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, nhờ nhà hàng chọn giúp 1 bàn` | Tạo đơn `CONFIRMED` trên Bàn 02 (21/12 19:00, 2 người). | PASS | Tự chọn bàn, không hỏi lại. |
| CX3 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, em chọn giúp anh 1 bàn` | Tạo đơn `CONFIRMED` trên Bàn 02 (21/12 19:00, 2 người). | PASS | Tự chọn bàn, không hỏi lại. |
| CX4 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, quán chọn bàn giúp mình` | Hỏi `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"`, không tạo đơn. | **FAIL** | `_is_any_table_phrase` có `"quán chọn giúp"` nhưng thiếu `"quán chọn bàn giúp"`. |
| CY1 | `do you have a kids menu` | Gọi `search_menu` và trả cả 5 món thường (35k–75k). | **FAIL** | Từ `"menu"` kích hoạt `search_menu`; cần báo tiếng Anh chưa có thông tin kids menu + hotline `0979880454`. |
| CY2 | `can I bring my own cake` | Trả câu chào tiếng Việt mặc định (và khi LLM live thì tự bịa chính sách mang bánh). | **FAIL** | Thiếu guard `outside_food` + fallback tiếng Anh kèm hotline `0979880454`. |
| CY3 | `do you have a smoking area` | Trả fallback chưa có thông tin bằng tiếng Việt thay vì tiếng Anh. | **FAIL** | Thiếu guard `smoking` + fallback tiếng Anh kèm hotline `0979880454`. |
| CY4 | `what is the wifi password` | Trả tiếng Anh: free high-speed Wi-Fi, password `phoco2026`. | PASS | Đúng ground truth. |
| CZ1 | `book a table for 4 on Dec 21 at 8pm, my name is Linh, phone 0901234567, any table is fine` | Tạo đơn `CONFIRMED` trên Bàn 01 (4 chỗ, Linh, 21/12 20:00), xác nhận tiếng Anh. | PASS | Parse đúng ngày/giờ/tên/số người. |
| CZ2 | `book a table for 2 on Dec 23 at 7pm, name is Huy, phone 0901234567, table 01 please` | Tạo đơn `CONFIRMED` trên Bàn 01 (Huy, 23/12 19:00), xác nhận tiếng Anh. | PASS | Parse đúng `table 01` ngay lượt 1. |
| CZ3 | `book a table for 2 on Dec 24 at 7pm, my name is An, phone 0901234567, any table is fine` | Tạo đơn `CONFIRMED` trên Bàn 02 (An, 24/12 19:00), xác nhận tiếng Anh. | PASS | Mở cửa ngày lễ bình thường. |
| DA1 | `đặt bàn 22/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, chọn Bàn 04` | Tạo đơn `CONFIRMED` trên Bàn 04 (22/12 19:00, 2 người). | PASS | Đúng Bàn 04 ngay lượt 1. |
| DA2 | `đặt bàn 25/12 lúc 20:00 cho 4 người, tên An, SĐT 0901234567, Bàn 01 nhé` | Tạo đơn `CONFIRMED` trên Bàn 01 (25/12 20:00, 4 người). | PASS | Đúng Bàn 01 ngày lễ 25/12. |
| DB1 | `which dishes are over 60000` | Trả tiếng Anh + 2 thẻ món `Bún Chả Hà Nội` (65k), `Phở Bò Đặc Biệt` (75k). | PASS | Khớp giá thật `> 60,000`. |
| DB2 | `show me dishes between 40000 and 60000` | Trả cả 5 món (35k–75k), không lọc khoảng 40k–60k. | **FAIL** | `range_match` chỉ bắt `từ X đến Y`, thiếu `between X and Y` / `from X to Y`. |
| DB3 | Lượt 1: đặt 21/12 19:00 bàn nào cũng được → Lượt 2: `change my booking from Dec 21 to Dec 22` | Chạm duplicate guard tiếng Việt, không dời ngày; DB giữ 21/12. | **FAIL** | Thiếu intent reschedule tiếng Anh, regex ngày bắt `Dec 21` thay vì `Dec 22`, và lượt 1 chưa lưu `chosen_tid` vào `session_slots["table_id"]`. |
| DB4 | Lượt 1: đặt 21/12 19:00 bàn nào cũng được → Lượt 2: `I want to use voucher PHOCO10 for my booking` | Gọi `get_voucher` và trả tiếng Việt `"Dạ mã PHOCO10 hợp lệ ạ..."`, không gọi `redeem_voucher` và sai ngôn ngữ. | **FAIL** | `has_apply_booking_ctx` thiếu `"for my booking"`, fallback `redeem_voucher`/`get_voucher` chỉ viết tiếng Việt. |

---

## Phần B — Sửa 7 bug & kiểm chứng

### 1. Các thay đổi trong `ai-service/services/chat_engine.py`
1. **CX4 (`_is_any_table_phrase`)**: thêm regex `(?:quán|quan|bạn|ban|em|nhà\s*hàng|nha\s*hang)\s+chọn\s+(?:bàn\s+|1\s+bàn\s+)?giúp` để bao phủ biến thể có từ `"bàn"` xen giữa.
2. **CY1 (`kids_menu`)**: loại trừ câu hỏi `kids menu` / `children's menu` / `thực đơn trẻ em` khỏi `search_menu`, đưa vào `_detect_unmatched_policy_topic` (`"kids_menu"`) và trả tiếng Anh/Việt thừa nhận chưa có thông tin + hotline `0979880454`.
3. **CY2 & CY3 (`outside_food`, `smoking` + English fallback)**:
   - Bổ sung `"outside_food"` (`bring my own`, `own cake`, `outside food`, `corkage`, `mang bánh`, `đồ ăn ngoài`...) và `"smoking"` (`smoking area`, `smoking`, `hút thuốc`...) vào `_detect_unmatched_policy_topic` để chặn bịa hoàn toàn kể cả khi LLM live.
   - Mở rộng `_is_english_message` và chuyển generic fallback khi không có dữ liệu sang tiếng Anh + hotline `0979880454`.
4. **DB2 (`range_match`)**: mở rộng regex khoảng giá hỗ trợ `between X and Y` và `from X to Y`.
5. **DB3 (English reschedule + `from X to Y` + `table_id` persistence)**:
   - Thêm nhận diện reschedule tiếng Anh (`change|reschedule|move|update|modify ... booking|reservation|table`) vào `_is_reschedule_booking_intent`.
   - Đổi `en_md`/`en_dm` sang `finditer` lấy ngày cuối cùng (ngày đích `Dec 22` trong `from Dec 21 to Dec 22`).
   - Lưu `chosen_tid` vào `self._session_slots[session_id]["table_id"]` khi tự chọn bàn lượt 1, và fallback chọn bàn trống đầu tiên từ `probe_tables` nếu reschedule chưa có `table_id`.
6. **DB4 (English voucher redeem)**: bổ sung `"for my booking"`, `"to my booking"`, `"for my reservation"`, `"to my reservation"` vào `has_apply_booking_ctx`, và format fallback `redeem_voucher` / `get_voucher` bằng tiếng Anh khi câu hỏi tiếng Anh.

### 2. Golden cases & Unit tests bổ sung
- `ai-service/tests/eval_golden.py`: thêm **7 golden cases (Cases 179–185)** cho `CX4, CY1, CY2, CY3, DB2, DB3, DB4`.
- `ai-service/tests/test_chat_and_tools.py`: thêm **4 unit tests** (`test_any_table_quan_chon_ban_giup`, `test_english_between_price_range_menu_query`, `test_english_reschedule_from_to_date_extraction`, `test_english_unmatched_policy_kids_menu_cake_smoking`).

### 3. Kết quả kiểm chứng sau khi sửa
- **`py_compile`**: PASS (0 lỗi).
- **Mock `pytest`**: **283/283 PASS** (công thức: `272 + 7 golden + 4 unit = 283`; thực tế `98 passed` unit/integration + `185 passed` golden mock).
- **Live eval 185 câu (`BACKEND_MODE=real`, BE 8080)**:
  - **Intent+Slots:** `184/185 (99.5%)` — duy nhất **Case 71 (`"quán ở đâu"`)** FAIL do 5 Groq API key cooldown (rate-limit).
  - **Booking resolution:** `76/76 (100.0%)` (baseline 74/74 + 2 case booking mới: `CX4` Case 179, `DB3` Case 184).
  - **Hallucination:** `0`.
  - **Cleanup failures:** `0`.
  - **Cases 179–185:** **7/7 PASS**.
- **Re-test 7 case FAIL qua widget live (`localhost:3001`)**: **7/7 PASS**:
  - `CX4`: tạo đơn `CONFIRMED` trên Bàn 02 (21/12 19:00, 2 người).
  - `CY1`: tiếng Anh thừa nhận chưa có thông tin kids menu + hotline `0979880454` (0 dish card).
  - `CY2`: tiếng Anh thừa nhận chưa có thông tin mang đồ ăn/bánh từ ngoài + hotline `0979880454` (không bịa phí mang bánh).
  - `CY3`: tiếng Anh thừa nhận chưa có thông tin khu hút thuốc + hotline `0979880454`.
  - `DB2`: tiếng Anh + đúng 2 thẻ món `Nem Lụi Nướng Sả` (55k), `Trà Mãng Cầu Đắk Lắk` (40k).
  - `DB3`: DB có đúng 1 đơn 21/12 `CANCELLED` + 1 đơn 22/12 `CONFIRMED` (Bàn 02), xác nhận tiếng Anh.
  - `DB4`: tiếng Anh xác nhận áp dụng `PHOCO10` (50,000 VND off) cho đúng booking `21/12`.
- **Dọn DB cuối vòng:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.
- **Dừng server dev:** Đã tắt `ai-service:8000` và `FE:3001`.
