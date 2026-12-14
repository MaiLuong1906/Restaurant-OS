# Báo cáo Vòng 23 (Test + Fix) — AI Chat Live Widget

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head trước khi chạy:** `3da31ac` (`origin/dev` tại `342dc0a`)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), Postgres 5434 (`restaurant-os-pgvector`), `ai-service` 8000 (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright + system Chrome.
- **Ngày hệ thống:** Thứ Tư 09/12/2026.
- **Warm-up §0 (`"quán ở đâu"`):** Lần 1 chạm timeout cold-start embedding rơi về demo fallback (`hitColdStart=true`); retry lần 2 vào thẳng live backend (`12 Hàng Bè`, `10:00 – 22:30`). Toàn bộ 17 case sau không chạm cold-start.

---

## Phần A — Kết quả test 17 case (trước khi sửa)

- **PASS:** 14/17 (`DS1, DS2, DS3, DT1, DT2, DT3, DT4, DU2, DV1, DV2, DV3, DW1, DW2, DW3`)
- **FAIL:** 3/17 (`DS4, DU1, DU3`)
- **NEEDS_MUSE_DECISION:** 0/17
- **Dọn DB sau Phần A:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.

| Case | Input | Kết quả thực tế (trước khi sửa) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| DS1 | `món nào không thịt` | Trả tiếng Việt thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DN3. |
| DS2 | `do you have meat-free dishes` | Trả tiếng Anh thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DN3. |
| DS3 | `món chay có không` | Trả tiếng Việt thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Đúng kỳ vọng. |
| DS4 | `có món nào không dùng thịt không` | Gọi `search_menu` với `diet_preference=None`, trả cả 5 món mặn (Nem Lụi, Bún Chả, Phở Bò...) kèm dish card. | **FAIL** | Danh sách từ khóa chay thiếu mẫu tổng quát `không (?:có|dùng|ăn|chứa|làm từ)? thịt`. |
| DT1 | `what tables are available on Dec 22 at 7pm` | Trả tiếng Anh 4 bàn trống 22/12 19:00 (`Bàn 02, Bàn 01, Bàn 04, Bàn 03`). | PASS | Không hỏi thêm số khách. |
| DT2 | `are any tables free on Dec 21 at 7pm` | Trả tiếng Anh 4 bàn trống 21/12 19:00. | PASS | Không hỏi thêm số khách. |
| DT3 | `bàn nào trống ngày 22/12 lúc 19:00` | Trả tiếng Việt 4 bàn trống 22/12 19:00. | PASS | Không hỏi thêm số khách. |
| DT4 | `show me free tables on Dec 22 at 7pm` | Trả tiếng Anh 4 bàn trống 22/12 19:00. | PASS | Không hỏi thêm số khách. |
| DU1 | L1 đặt 22/12 19:00 bàn nào cũng được → L2 `cancel my booking on Dec 22` | Hủy đúng đơn 22/12 trong DB (`CANCELLED`), nhưng trả lời bằng **tiếng Việt** (`Đã ghi nhận yêu cầu hủy đặt bàn...`). | **FAIL** | Fallback `cancel_booking` viết cứng tiếng Việt, chưa kiểm tra `_is_english_message`. |
| DU2 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `kiểm tra booking của tôi ngày 21/12` | Hiển thị đúng mã đặt bàn, Bàn 02, 21/12/2026, 19:00, 2 người, `CONFIRMED`. | PASS | Đúng kỳ vọng. |
| DU3 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `what is my booking code` | Trả đúng mã đặt bàn trong DB, nhưng trả lời bằng **tiếng Việt** (`Dạ mã đặt bàn vừa tạo của bạn là...`). | **FAIL** | Nhánh `_is_booking_code_query` viết cứng tiếng Việt, chưa kiểm tra `_is_english_message`. |
| DV1 | L1 đặt 21/12 19:00 4 người chọn Bàn 01 → L2 `đổi thành 2 người` | Đơn 4 người chuyển `CANCELLED`, tạo đơn 2 người `CONFIRMED` trên đúng Bàn 01 (21/12 19:00). | PASS | DB chỉ còn 1 đơn `CONFIRMED` 2 người trên Bàn 01 (kiến trúc cancel-and-recreate do BE không có PATCH). |
| DV2 | `đặt bàn 21/12 lúc 22:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` | Tạo đơn `CONFIRMED` Bàn 02 lúc `22:00` (trong giờ 10:00–22:30). | PASS | Đúng giờ biên trong. |
| DV3 | `đặt bàn 21/12 lúc 23:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` | Báo quán chỉ mở `10:00 đến 22:30`, không tạo booking (DB trống). | PASS | Đúng giờ biên ngoài. |
| DW1 | `quán đóng cửa lúc mấy giờ` | Trả đúng giờ mở cửa `10:00 - 22:30` hàng ngày. | PASS | Đúng ground truth. |
| DW2 | `đặt bàn 21/12 lúc 10:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` | Tạo đơn `CONFIRMED` Bàn 02 lúc `10:00`. | PASS | Đúng giờ mở cửa. |
| DW3 | `are you open late` | Trả tiếng Anh `Yes, Pho Co Restaurant is open daily from 10:00 – 22:30 (including weekends and holidays).`. | PASS | Đúng ground truth. |

---

## Phần B — Sửa 3 bug & kiểm chứng

### 1. Các thay đổi trong `ai-service/services/chat_engine.py`
1. **DS4 (`có món nào không dùng thịt không`)**: mở rộng điều kiện `diet = "chay"` bằng regex `\b(?:không|khong)\s+(?:(?:có|co|dùng|dung|ăn|an|chứa|chua|làm\s+từ|lam\s+tu)\s+)?(?:thịt|thit)\b` + `"without meat"` → lọc chặt món chay, trả rõ chưa có món chay kèm hotline `0979880454` (0 dish card món mặn).
2. **DU1 (`cancel_booking` English fallback)**: khi `cancel_booking` thành công và `self._is_english_message(user_message.lower())`, trả lời tiếng Anh `"Your reservation **{booking_code}** has been cancelled, and the table has been released back to the system."`.
3. **DU3 (`_is_booking_code_query` English reply)**: khi `self._is_english_message(msg_lower)`, trả lời tiếng Anh `"Your booking code is **{last_code}** (on {b_date} at {b_time}, {b_party} guests)."`.

### 2. Golden cases & Unit tests bổ sung
- `ai-service/tests/eval_golden.py`: thêm **3 golden cases (Cases 202–204)** cho `DS4, DU1, DU3`.
- `ai-service/tests/test_chat_and_tools.py`: thêm **3 unit tests** (`test_khong_dung_thit_maps_to_chay`, `test_english_cancel_booking_replies_in_english`, `test_english_what_is_my_booking_code_replies_in_english`).

### 3. Kết quả kiểm chứng sau khi sửa
- **`py_compile`**: PASS (0 lỗi).
- **Mock `pytest`**: **314/314 PASS** (công thức: `308 + 3 golden + 3 unit = 314`; thực tế `110 passed` unit/integration + `204 passed` golden mock).
- **Live eval 204 câu (`BACKEND_MODE=real`, BE 8080)**:
  - **Intent+Slots:** `203/204 (99.5%)` — duy nhất **Case 71 (`"quán ở đâu"`)** FAIL do 5 Groq API key cooldown (rate-limit).
  - **Booking resolution:** `82/82 (100.0%)` (baseline 80/80 + 2 case booking mới: `DU1` Case 203, `DU3` Case 204).
  - **Hallucination:** `0`.
  - **Cleanup failures:** `0`.
  - **Cases 202–204:** **3/3 PASS**.
- **Re-test 3 case FAIL qua widget live (`localhost:3001`)**: **3/3 PASS**:
  - `DS4`: trả rõ `"Dạ hiện tại trong thực đơn hệ thống chưa có món chay ạ... 0979880454"` (0 dish card món mặn).
  - `DU1`: hủy đúng đơn 22/12 trong DB (`CANCELLED`), trả tiếng Anh `"Your reservation **32fae357-...** has been cancelled..."`.
  - `DU3`: trả tiếng Anh `"Your booking code is **a37e4d8d-...** (on 21/12/2026 at 19:00, 2 guests)."` khớp chính xác UUID trong DB.
- **Dọn DB cuối vòng:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.
- **Dừng server dev:** Đã tắt `ai-service:8000` và `FE:3001`.
