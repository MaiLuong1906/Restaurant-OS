# Báo cáo Vòng 21 (Test + Fix) — AI Chat Live Widget

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head trước khi chạy:** `571737b` (`origin/dev` tại `342dc0a`)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), Postgres 5434 (`restaurant-os-pgvector`), `ai-service` 8000 (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright + system Chrome.
- **Ngày hệ thống:** Thứ Tư 09/12/2026.
- **Theo dõi cold-start:** Lần gọi live đầu tiên sau khi khởi động `ai-service` (`DH1`, call #1) chạm timeout cold-start embedding rơi về demo fallback; gọi lại lần 2 vào thẳng live backend.

---

## Phần A — Kết quả test 17 case (trước khi sửa)

- **PASS:** 7/17 (`DH4, DI1, DI3, DJ1, DK1, DL3, DL4`)
- **FAIL:** 10/17 (`DH1, DH2, DH3, DI2, DJ2, DJ3, DK2, DL1, DL2, DL5`)
- **NEEDS_MUSE_DECISION:** 0/17
- **Dọn DB sau Phần A:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.

| Case | Input | Kết quả thực tế (trước khi sửa) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| DH1 | `do you have a lunch menu` | Gọi `search_menu`, trả cả 5 món thường (35k–75k). | **FAIL** | Call #1 chạm cold-start, retry vào live nhưng vẫn bị từ `"menu"` kích hoạt `search_menu`. |
| DH2 | `do you have a dessert menu` | Gọi `search_menu`, trả cả 5 món thường (35k–75k). | **FAIL** | Từ `"menu"` kích hoạt `search_menu` thay vì báo tiếng Anh chưa có thông tin + `0979880454`. |
| DH3 | `do you have a breakfast menu` | Gọi `search_menu`, trả cả 5 món thường (35k–75k). | **FAIL** | Từ `"menu"` kích hoạt `search_menu` thay vì báo tiếng Anh chưa có thông tin + `0979880454`. |
| DH4 | `is there a happy hour` | Trả tiếng Anh chưa có thông tin + hotline `0979880454`. | PASS | Không bịa, đúng tiếng Anh. |
| DI1 | `do you have vegan dishes` | Trả tiếng Anh thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DD3. |
| DI2 | `món nào chay` | Trả cả 5 món mặn (Nem Lụi, Bún Chả, Phở Bò...) kèm dish card. | **FAIL** | Bộ lọc chay vòng 20 chỉ chạy cho tiếng Anh, chưa chạy cho tiếng Việt. |
| DI3 | `which dishes are vegetarian` | Trả tiếng Anh thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Đúng kỳ vọng. |
| DJ1 | `what are your opening hours` | Trả tiếng Anh `10:00 – 22:30` hàng ngày. | PASS | Đúng ground truth. |
| DJ2 | `when do you close` | Khi Groq cooldown rơi về fallback chưa có thông tin + hotline. | **FAIL** | Fallback `opening_hours` tiếng Anh thiếu mẫu `"when do you close"`. |
| DJ3 | `are you open on Christmas day` | Khi Groq cooldown rơi về fallback chưa có thông tin + hotline. | **FAIL** | Fallback `opening_hours` tiếng Anh thiếu mẫu `"are you open"`. |
| DK1 | `can I use WELCOME15` | Trả tiếng Anh `WELCOME15` (70k off, min 300k) + hỏi `booking code` + voucher card. | PASS | Đúng kỳ vọng. |
| DK2 | `dùng voucher PHOCO10 được không` | Trả tiếng Việt `PHOCO10` (50k off, min 200k) + voucher card, nhưng chưa hỏi mã đặt bàn. | **FAIL** | Nhánh `get_voucher` tiếng Việt chưa bổ sung câu hỏi `mã đặt bàn` khi phiên chưa có booking. |
| DL1 | `is table 01 free on Dec 21 at 7pm` | Trả tiếng Việt hỏi thêm số lượng khách, không kiểm tra bàn 01. | **FAIL** | Thiếu nhận diện kiểm tra bàn tiếng Anh (`is table 01 free`) và cho phép kiểm tra khi chưa có `party_size`. |
| DL2 | `are there any free tables on Dec 22 at 7pm` | Hỏi thêm số lượng khách, không liệt kê bàn trống 22/12 19:00. | **FAIL** | Thiếu nhận diện kiểm tra bàn tiếng Anh (`free tables`) và mặc định `party_size=1` khi chỉ hỏi xem bàn trống. |
| DL3 | `đặt bàn 21/12 lúc 19:00 cho 1 người, tên An, SĐT 0901234567, bàn nào cũng được` | Tạo đơn `CONFIRMED` Bàn 02 (1 người, 21/12 19:00), không cảnh báo vượt sức chứa. | PASS | Đúng kỳ vọng. |
| DL4 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào ngon nhất` | Tạo đơn `CONFIRMED` Bàn 02 (2 người, 21/12 19:00), không bịa xếp hạng "món ngon nhất". | PASS | Đúng kỳ vọng. |
| DL5 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe không` | Chỉ gọi `check_table_availability` + trả lời chỗ để xe, KHÔNG tạo booking dù đã có tên, SĐT và "bàn nào cũng được". | **FAIL** | Nhánh `extra_policy_topics` chặn trước `create_booking` cả khi khách đã cung cấp đủ thông tin + chọn bàn/bàn nào cũng được. |

---

## Phần B — Sửa 10 bug & kiểm chứng

### 1. Các thay đổi trong `ai-service/services/chat_engine.py`
1. **DH1, DH2, DH3 (`special_menu`)**: tổng quát hóa `is_special_menu_policy` và `_detect_unmatched_policy_topic` bằng regex `(?:kids?|children'?s?|set|combo|tasting|lunch|dinner|breakfast|brunch|dessert|drink|wine|bar|buffet|special) menu` (và bản tiếng Việt) → trả tiếng Anh/Việt thừa nhận chưa có thông tin + hotline `0979880454` (0 dish card).
2. **DI2 (`món nào chay`)**: mở rộng bộ lọc `diet_pref == "chay"` trong `search_menu` cho cả tiếng Việt lẫn tiếng Anh; nếu thực đơn hiện chưa có món chay thì trả rõ ràng kèm hotline `0979880454` và không bắn dish card món mặn.
3. **DJ2 & DJ3 (`opening_hours` English fallback)**: tổng quát hóa regex fallback tiếng Anh bắt `(?:what time|when) do you (?:open|close)`, `(?:opening|closing) hours?`, `closing time`, `open until`, `are you open` → trả `"Yes, Pho Co Restaurant is open daily from **10:00 – 22:30** (including weekends and holidays)."`.
4. **DK2 (`get_voucher` Vietnamese ask booking code)**: bổ sung câu hỏi `mã đặt bàn` ở nhánh tiếng Việt khi `not has_session_booking` và không phải câu hỏi thuần điều kiện (`đơn bao nhiêu`, `điều kiện`, `hạn sử dụng`...) để không hồi quy Cases 133/137.
5. **DL1 & DL2 (English availability check without party size)**:
   - Bổ sung `free table(s)`, `available table(s)`, `is table 0?\d{1,2} (?:free|available)` vào `_is_availability_check_intent`.
   - Khi `is_avail_check` có đủ `date` + `time` nhưng không có `party_size`, dùng `party_size = 1` để gọi `check_table_availability` và trả đủ bàn trống bằng tiếng Anh (riêng `is table 01 free` nêu rõ trạng thái `Bàn 01`).
6. **DL5 (direct booking + `extra_policy_topics`)**:
   - Không chặn nhánh `create_booking` khi `has_name_and_phone` và khách đã nói `bàn nào cũng được` hoặc chỉ định tên bàn (loại trừ ngày dạng `21/12` ngay sau từ `bàn` để không hồi quy Cases 121/128/152/159).
   - Truyền `extra_policy_topics` vào `create_booking` để sau khi tạo đơn thành công vẫn nối đầy đủ thông tin chỗ để xe / giờ mở cửa / địa chỉ / Wifi.

### 2. Golden cases & Unit tests bổ sung
- `ai-service/tests/eval_golden.py`: thêm **10 golden cases (Cases 190–199)** cho `DH1, DH2, DH3, DI2, DJ2, DJ3, DK2, DL1, DL2, DL5`.
- `ai-service/tests/test_chat_and_tools.py`: thêm **4 unit tests** (`test_english_special_menus_lunch_dessert_breakfast`, `test_english_close_and_christmas_hours_fallbacks`, `test_english_availability_check_without_party_size`, `test_direct_booking_with_any_table_and_parking_keeps_create_booking`).

### 3. Kết quả kiểm chứng sau khi sửa
- **`py_compile`**: PASS (0 lỗi).
- **Mock `pytest`**: **304/304 PASS** (công thức: `290 + 10 golden + 4 unit = 304`; thực tế `105 passed` unit/integration + `199 passed` golden mock).
- **Live eval 199 câu (`BACKEND_MODE=real`, BE 8080)**:
  - **Intent+Slots:** `198/199 (99.5%)` — duy nhất **Case 71 (`"quán ở đâu"`)** FAIL do 5 Groq API key cooldown (rate-limit).
  - **Booking resolution:** `79/79 (100.0%)` (baseline 76/76 + 3 case booking mới: `DL1` Case 197, `DL2` Case 198, `DL5` Case 199).
  - **Hallucination:** `0`.
  - **Cleanup failures:** `0`.
  - **Cases 190–199:** **10/10 PASS**.
- **Re-test 10 case FAIL qua widget live (`localhost:3001`)**: **10/10 PASS** (`DH1/DH2/DH3` tiếng Anh chưa có thông tin + `0979880454` 0 dish card; `DI2` tiếng Việt chưa có món chay + `0979880454` 0 dish card; `DJ2/DJ3` tiếng Anh `10:00 – 22:30` kể cả cuối tuần/ngày lễ; `DK2` `PHOCO10` 50k/200k + hỏi `mã đặt bàn` + voucher card; `DL1` tiếng Anh `Bàn 01` available `19:00 21/12/2026`; `DL2` tiếng Anh 4 bàn trống `19:00 22/12/2026`; `DL5` `CONFIRMED` Bàn 02 `21/12 19:00` + đầy đủ thông tin chỗ để xe máy/ô tô 50m).
- **Dọn DB cuối vòng:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.
- **Dừng server dev:** Đã tắt `ai-service:8000` và `FE:3001`.
