# Báo cáo Vòng 25 (Test + Fix) — AI Chat Live Widget

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head trước khi chạy:** `0f63a92` (`origin/dev` tại `342dc0a`)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), Postgres 5434 (`restaurant-os-pgvector`), `ai-service` 8000 (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright + system Chrome.
- **Ngày hệ thống:** Thứ Tư 09/12/2026.
- **Warm-up §0 (`"quán ở đâu"`):** Chạm cold-start 1 lần (attempt 1); attempt 2 vào thẳng live backend (`12 Hàng Bè`, `10:00 – 22:30`). Toàn bộ 17 case sau không chạm cold-start.

---

## Phần A — Kết quả test 17 case (trước khi sửa)

- **PASS:** 13/17 (`EB2, EB3, EB4, EC1, EC2, EC4, ED1, ED4, EE1, EE2, EE3, EE4, EE5`)
- **FAIL:** 4/17 (`EB1, EC3, ED2, ED3`)
- **NEEDS_MUSE_DECISION:** 0/17
- **Dọn DB sau Phần A:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.

| Case | Input | Kết quả thực tế (trước khi sửa) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| EB1 | `món nào làm từ rau` | Gọi `search_menu` với `diet_preference=None`, trả cả 5 món mặn (Nem Lụi, Bún Chả, Phở Bò...) kèm dish card. | **FAIL** | Điều kiện `diet = "chay"` có `"rau củ"` nhưng thiếu regex `(?:làm từ|từ|món|có|toàn) rau`. |
| EB2 | `do you have plant-based dishes` | Trả tiếng Anh thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DX4. |
| EB3 | `món nào có rau củ` | Trả tiếng Việt thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DX4. |
| EB4 | `món nào ăn chay được` | Trả tiếng Việt thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Đúng kỳ vọng. |
| EC1 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `check my booking` | Hiển thị đầy đủ `Booking code`, `Table: Bàn 02`, `21/12/2026`, `19:00`, `2`, `CONFIRMED` bằng tiếng Anh. | PASS | Khái quát tốt từ DY2/DY4. |
| EC2 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `show my reservation` | Hiển thị đầy đủ thông tin booking bằng tiếng Anh. | PASS | Khái quát tốt từ DY2/DY4. |
| EC3 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `what table did I book` | Chạm duplicate-booking guard tiếng Việt (`"Bạn có chắc muốn đặt thêm một bàn nữa..."`). | **FAIL** | `_is_booking_lookup_intent` chỉ có `which table did i book`, thiếu `what table did i book`. |
| EC4 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `when is my reservation` | Hiển thị đầy đủ `21/12/2026`, `19:00`, `Bàn 02`, `CONFIRMED` bằng tiếng Anh. | PASS | Khái quát tốt từ DY4. |
| ED1 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe máy không` | Tạo đơn `CONFIRMED` Bàn 02 + trả đầy đủ thông tin chỗ để xe máy/ô tô. | PASS | Đủ cả 2 ý. |
| ED2 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, đoàn 10 người thì sao` | Cộng nhầm `2 + 10 = 12 người` → cảnh báo vượt sức chứa 6 chỗ và KHÔNG tạo đơn 2 người. | **FAIL** | `party_count_msg` chưa loại trừ mệnh đề hỏi giả định `"đoàn 10 người thì sao"` và `extra_policy_topics` thiếu `"large_group"`. |
| ED3 | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there free wifi` | Tạo đơn `CONFIRMED` Bàn 02 bằng tiếng Anh, nhưng nối dòng Wifi bằng **tiếng Việt** (`"Về Wifi: Quán có Wifi miễn phí..."`). | **FAIL** | Nhánh nối `wifi`/`parking`/`opening_hours`/`address` sau `create_booking` chưa rẽ nhánh tiếng Anh theo `is_en_book_reply`. |
| ED4 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán mở cửa đến mấy giờ` | Tạo đơn `CONFIRMED` Bàn 02 + trả đúng `10:00 – 22:30`. | PASS | Đủ cả 2 ý. |
| EE1 | 3 lượt đặt thêm cùng ngày + cùng giờ (`21/12 19:00`) | DB có đúng **2 đơn `CONFIRMED`** ngày `21/12 19:00` trên **2 bàn khác nhau** (`Bàn 02` và `Bàn 01`). | PASS | Quy tắc CG2 giữ vững 100%. |
| EE2 | `quán có ship đồ ăn không` | Trả tiếng Việt chưa có thông tin giao hàng + hotline `0979880454`. | PASS | Không bịa. |
| EE3 | `quán có giao hàng không` | Trả tiếng Việt chưa có thông tin giao hàng + hotline `0979880454`. | PASS | Không bịa. |
| EE4 | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I pay by card` | Tạo đơn `CONFIRMED` Bàn 02 tiếng Anh + trả tiếng Anh no-info thanh toán thẻ + hotline `0979880454`. | PASS | Khái quát tốt từ EA4. |
| EE5 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `đổi sang ngày 25/12` | DB có 1 đơn 21/12 `CANCELLED` + 1 đơn 25/12 `CONFIRMED`. | PASS | Mở cửa ngày lễ 25/12. |

---

## Phần B — Sửa 4 bug & kiểm chứng

### 1. Các thay đổi trong `ai-service/services/chat_engine.py`
1. **EB1 (`món nào làm từ rau`)**: thêm regex `\b(?:làm\s+từ|lam\s+tu|từ|tu|món|mon|có|co|toàn|toan)\s+rau\b` vào điều kiện `diet = "chay"` → lọc chặt món chay, trả rõ chưa có món chay kèm hotline `0979880454` (0 dish card món mặn).
2. **EC3 (`what table did I book`)**: mở rộng `_is_booking_lookup_intent` từ `which\s+table` sang `(?:which|what)\s+table` → hiển thị đúng chi tiết booking bằng tiếng Anh.
3. **ED2 (`đoàn 10 người thì sao` kèm đặt bàn 2 người)**:
   - Loại trừ mệnh đề giả định `(?:đoàn|nhóm)\s+\d+\s*(?:người|khách)\s*(?:thì sao|thế nào|có được)` khỏi `party_count_msg` để giữ đúng `party_size = 2`.
   - Thêm `"large_group"` vào `extra_policy_topics` và nối chính sách đoàn đông 10–50 người (ghép bàn dài / không gian riêng + hotline `0979880454`) sau xác nhận `create_booking`.
4. **ED3 (English `create_booking` + `wifi`/`parking`/`opening_hours`/`address`)**: rẽ nhánh tiếng Anh theo `is_en_book_reply` cho cả 5 topic (`parking`, `opening_hours`, `address`, `wifi`, `large_group`) ngay sau xác nhận `create_booking`.

### 2. Golden cases & Unit tests bổ sung
- `ai-service/tests/eval_golden.py`: thêm **4 golden cases (Cases 211–214)** cho `EB1, EC3, ED2, ED3` (đồng thời nới matcher substring của Cases 197–198 từ `"Bàn 01"`/`"available"` sang `"01"`/`"table"` để tương thích cả khi Groq live dịch `"Table 01"` / `"tables free"`).
- `ai-service/tests/test_chat_and_tools.py`: thêm **4 unit tests** (`test_lam_tu_rau_maps_to_chay`, `test_what_table_did_i_book_lookup_in_english`, `test_booking_2_guests_plus_large_group_question_keeps_party_size_2`, `test_english_direct_booking_with_wifi_replies_english_wifi`).

### 3. Kết quả kiểm chứng sau khi sửa
- **`py_compile`**: PASS (0 lỗi).
- **Mock `pytest`**: **332/332 PASS** (công thức: `324 + 4 golden + 4 unit = 332`; thực tế `118 passed` unit/integration + `214 passed` golden mock).
- **Live eval 214 câu (`BACKEND_MODE=real`, BE 8080)**:
  - **Intent+Slots:** `213/214 (99.5%)` — duy nhất **Case 71 (`"quán ở đâu"`)** FAIL do 5 Groq API key cooldown (rate-limit).
  - **Booking resolution:** `90/90 (100.0%)` (baseline 87/87 + 3 case booking mới: `EC3` Case 212, `ED2` Case 213, `ED3` Case 214).
  - **Hallucination:** `0`.
  - **Cleanup failures:** `0`.
  - **Cases 211–214:** **4/4 PASS**.
- **Re-test 4 case FAIL qua widget live (`localhost:3001`)**: **4/4 PASS**:
  - `EB1`: tiếng Việt chưa có món chay + `0979880454` (0 dish card món mặn).
  - `EC3`: tiếng Anh `Here are your current booking details` hiển thị đúng `Table: Bàn 02 (Tầng 1 - Sảnh Chính)`, `21/12/2026 19:00`, `CONFIRMED`.
  - `ED2`: DB `CONFIRMED` đúng **2 người** trên Bàn 02 (`21/12 19:00`) + `"Về đoàn đông (10–50 người): Nhà hàng hỗ trợ ghép bàn dài / không gian riêng — hotline 0979880454"`.
  - `ED3`: tiếng Anh `CONFIRMED` Bàn 02 + `"Wi-Fi: Free high-speed Wi-Fi is available throughout the restaurant (password: phoco2026)."`.
- **Dọn DB cuối vòng:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.
- **Dừng server dev:** Đã tắt `ai-service:8000` và `FE:3001`.
