# Báo cáo Vòng 24 (Test + Fix) — AI Chat Live Widget

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head trước khi chạy:** `210b87f` (`origin/dev` tại `342dc0a`)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), Postgres 5434 (`restaurant-os-pgvector`), `ai-service` 8000 (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright + system Chrome.
- **Ngày hệ thống:** Thứ Tư 09/12/2026.
- **Warm-up §0 (`"quán ở đâu"`):** Lần 1 và retry chạm timeout cold-start trong lúc embedding model nạp; ngay sau đó toàn bộ 17 case (`DX1–EA6`) vào thẳng live backend, không chạm cold-start.

---

## Phần A — Kết quả test 17 case (trước khi sửa)

- **PASS:** 11/17 (`DX1, DX2, DX3, DY1, DY3, DZ1, DZ2, DZ3, EA1, EA3, EA6`)
- **FAIL:** 6/17 (`DX4, DY2, DY4, EA2, EA4, EA5`)
- **NEEDS_MUSE_DECISION:** 0/17
- **Dọn DB sau Phần A:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.

| Case | Input | Kết quả thực tế (trước khi sửa) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| DX1 | `món nào không ăn thịt` | Trả tiếng Việt thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DS4. |
| DX2 | `dishes without meat` | Trả tiếng Anh thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DS4. |
| DX3 | `có món nào không chứa thịt không` | Trả tiếng Việt thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DS4. |
| DX4 | `món nào làm từ rau củ` | Gọi `search_menu` với `diet_preference=None`, trả cả 5 món mặn (Nem Lụi, Bún Chả, Phở Bò...) kèm dish card. | **FAIL** | Thiếu `"rau củ"` / `"plant-based"` / `"vegetables"` trong điều kiện `diet = "chay"`. |
| DY1 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `cancel my booking` | Hủy đúng đơn 21/12 (`CANCELLED`), trả lời tiếng Anh `"Your reservation ... has been cancelled"`. | PASS | Khái quát tốt từ DU1. |
| DY2 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `what is my table number` | Chạm duplicate-booking guard tiếng Việt (`"Bạn có chắc muốn đặt thêm một bàn nữa..."`). | **FAIL** | `_is_booking_lookup_intent` thiếu mẫu tiếng Anh (`what is my table number`) và thiếu phản hồi tiếng Anh. |
| DY3 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `hủy booking của tôi` | Hủy đúng đơn 21/12 (`CANCELLED`), trả lời tiếng Việt. | PASS | Đúng kỳ vọng. |
| DY4 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `what time is my booking` | Rơi về fallback tiếng Anh chung (`"Sorry, our system currently does not have specific information..."`). | **FAIL** | `_is_booking_lookup_intent` thiếu mẫu tiếng Anh (`what time is my booking`) và thiếu phản hồi tiếng Anh. |
| DZ1 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `đổi sang ngày 22/12` | DB có 1 đơn 21/12 `CANCELLED` + 1 đơn 22/12 `CONFIRMED`. | PASS | Đúng kỳ vọng. |
| DZ2 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `đổi giờ sang 20:00` | DB có 1 đơn 21/12 19:00 `CANCELLED` + 1 đơn 21/12 20:00 `CONFIRMED`. | PASS | Đúng kỳ vọng. |
| DZ3 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `đổi sang Bàn 01` | DB có 1 đơn Bàn 02 `CANCELLED` + 1 đơn Bàn 01 `CONFIRMED`. | PASS | Chỉ còn 1 đơn `CONFIRMED` trên Bàn 01. |
| EA1 | `đặt bàn ngày mai lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` | Tạo đơn `CONFIRMED` đúng ngày `10/12/2026 19:00` trên Bàn 02. | PASS | Parse `"ngày mai"` = `10/12` chính xác. |
| EA2 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, có cần đặt cọc không` | Tạo đơn `CONFIRMED` Bàn 02, nhưng **bỏ sót ý đặt cọc**. | **FAIL** | `extra_policy_topics` thiếu `"deposit"` và `create_booking` chưa nối thông tin đặt cọc `0 VND`. |
| EA3 | `quán có nhận đặt bàn trước không` | Mời cung cấp ngày, giờ, số khách để hỗ trợ đặt bàn ngay. | PASS | Khẳng định nhận đặt bàn trước và đề nghị đặt luôn. |
| EA4 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có nhận thanh toán thẻ không` | Tạo đơn `CONFIRMED` Bàn 02, nhưng **bỏ sót ý thanh toán thẻ**. | **FAIL** | `extra_policy_topics` thiếu `"payment_card"` và `create_booking` chưa nối no-info thanh toán thẻ + hotline `0979880454`. |
| EA5 | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do I need a deposit` | Tạo đơn `CONFIRMED` Bàn 02 bằng tiếng Anh, nhưng **bỏ sót ý đặt cọc**. | **FAIL** | `extra_policy_topics` thiếu `"deposit"` và nhánh tiếng Anh chưa nối `"No deposit (0 VND)"`. |
| EA6 | `quán có chỗ ngồi ngoài trời không` | Trả tiếng Việt chưa có thông tin chỗ ngồi ngoài trời + hotline `0979880454`. | PASS | Không bịa, đúng ground truth. |

---

## Phần B — Sửa 6 bug & kiểm chứng

### 1. Các thay đổi trong `ai-service/services/chat_engine.py`
1. **DX4 (`món nào làm từ rau củ`)**: bổ sung `"rau củ"`, `"rau cu"`, `"plant-based"`, `"vegetables"` vào điều kiện `diet = "chay"` → lọc chặt món chay, trả rõ chưa có món chay kèm hotline `0979880454` (0 dish card món mặn).
2. **DY2 & DY4 (`what is my table number`, `what time is my booking`)**:
   - Thêm mẫu tiếng Anh (`what is/what's/check/show/view my table/booking/reservation`, `what time/when is my booking`, `which table did i book/is my booking`) vào `_is_booking_lookup_intent`.
   - Bổ sung nhánh phản hồi tiếng Anh trong `_is_booking_lookup_intent` hiển thị đủ `Booking code`, `Table`, `Date`, `Time`, `Guests`, `Status`.
3. **EA2, EA4, EA5 (direct `create_booking` + `deposit` / `payment_card`)**:
   - Bổ sung `"deposit"` (`đặt cọc`, `dat coc`, `deposit`) và `"payment_card"` (`thanh toán thẻ`, `quẹt thẻ`, `pay by card`, `credit card`) vào `extra_policy_topics`.
   - Trong `create_booking` success handler, nối thông tin đặt cọc (`0 VND` / `No deposit (0 VND)` cho nhóm dưới 10 người) và no-info thanh toán thẻ + hotline `0979880454` đúng ngôn ngữ Việt/Anh.

### 2. Golden cases & Unit tests bổ sung
- `ai-service/tests/eval_golden.py`: thêm **6 golden cases (Cases 205–210)** cho `DX4, DY2, DY4, EA2, EA4, EA5`.
- `ai-service/tests/test_chat_and_tools.py`: thêm **4 unit tests** (`test_rau_cu_maps_to_chay`, `test_english_booking_lookup_table_and_time`, `test_direct_booking_with_deposit_and_payment_card_topics`, `test_english_direct_booking_with_deposit_replies_english`).

### 3. Kết quả kiểm chứng sau khi sửa
- **`py_compile`**: PASS (0 lỗi).
- **Mock `pytest`**: **324/324 PASS** (công thức: `314 + 6 golden + 4 unit = 324`; thực tế `114 passed` unit/integration + `210 passed` golden mock).
- **Live eval 210 câu (`BACKEND_MODE=real`, BE 8080)**:
  - **Intent+Slots:** `209/210 (99.5%)` — duy nhất **Case 71 (`"quán ở đâu"`)** FAIL do 5 Groq API key cooldown (rate-limit).
  - **Booking resolution:** `87/87 (100.0%)` (baseline 82/82 + 5 case booking mới: `DY2` Case 206, `DY4` Case 207, `EA2` Case 208, `EA4` Case 209, `EA5` Case 210).
  - **Hallucination:** `0`.
  - **Cleanup failures:** `0`.
  - **Cases 205–210:** **6/6 PASS**.
- **Re-test 6 case FAIL qua widget live (`localhost:3001`)**: **6/6 PASS**:
  - `DX4`: tiếng Việt chưa có món chay + `0979880454` (0 dish card món mặn).
  - `DY2`: tiếng Anh `Here are your current booking details` hiển thị đúng `Table: Bàn 02 (Tầng 1 - Sảnh Chính)`, `21/12/2026 19:00`, `CONFIRMED`.
  - `DY4`: tiếng Anh `Here are your current booking details` hiển thị đúng `Date: 21/12/2026`, `Time: 19:00`, `Bàn 02`, `CONFIRMED`.
  - `EA2`: tạo đơn `CONFIRMED` Bàn 02 + `"Về đặt cọc: Đặt bàn qua chat / nhóm dưới 10 người không cần đặt cọc (0 VND) ạ."`.
  - `EA4`: tạo đơn `CONFIRMED` Bàn 02 + `"Về thanh toán thẻ: ... chưa có thông tin chi tiết ... hotline 0979880454"`.
  - `EA5`: tạo đơn `CONFIRMED` Bàn 02 bằng tiếng Anh + `"Deposit policy: No deposit (0 VND) is required for bookings under 10 guests."`.
- **Dọn DB cuối vòng:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.
- **Dừng server dev:** Đã tắt `ai-service:8000` và `FE:3001`.
