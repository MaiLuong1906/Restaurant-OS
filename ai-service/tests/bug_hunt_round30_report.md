# Báo Cáo Săn Bug Vòng 30 (Test + Fix) — AI Chat Widget Live

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head nhánh lúc chạy test (Phase A):** `937e53e` (commit fix vòng 29)
- **Head `origin/dev` lúc chạy:** `342dc0a`
- **Môi trường:** BE 8080 (`restaurant-os-backend`), `ai-service:8000` (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), PostgreSQL `restaurant-os-pgvector`, Playwright `/tmp/pw-runner` + system Chrome.
- **Warm-up trước Phase A (`"quán ở đâu"`):** lần 1 chạm cold-start (`AI trực tuyến tạm bận`), lần 2 vào live backend thành công (`totalColdHits=1`). Trong toàn bộ 17 case Phase A: **0 lần chạm cold-start**.
- **Kiểm tra dữ liệu thật trước khi chấm (`GET http://localhost:8080/api/v1/dishes`):**
  - 5 món thật: `Cà Phê Muối Xứ Huế` (35,000 VND), `Trà Mãng Cầu Đắk Lắk` (40,000 VND), `Nem Lụi Nướng Sả` (55,000 VND), `Bún Chả Hà Nội` (65,000 VND — mô tả: `"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống"`, **không có thông tin độ cay**), `Phở Bò Đặc Biệt` (75,000 VND — mô tả: `"Bánh phở tươi, nạm gầu tái lăn, nước dùng ninh xương 24h"`, **không có thông tin calo**). Không có trường xếp hạng độ phổ biến.

---

## Phần A — Kết Quả Test 17 Case Qua Widget Live (Trước Fix)

**Tổng kết Phase A:** **9/17 PASS**, **8/17 FAIL** (`EZ3, FA3, FA4, FB2, FB3, FB4, FC2, FC6`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **EZ1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu riêng cho đoàn không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả đúng không gian riêng cho đoàn `10–50 người` + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát EW1 OK. |
| **EZ2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a private area` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả đúng không gian riêng `10–50 guests` + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát EW2 OK. |
| **EZ3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng riêng cho 10 người không` | Cộng nhầm `2+10=12` → cảnh báo nhóm 12 người vượt tối đa 6 chỗ, không tạo booking 2 người (`DB: none`). | **FAIL** | Parser gom cả `10 người` trong vế hỏi chính sách phụ `quán có phòng riêng cho 10 người không`. |
| **FA1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a VIP room` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo rõ chưa có thông tin về VIP room + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát EW3 OK. |
| **FA2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn VIP không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo rõ chưa có thông tin về phòng/bàn VIP + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát EW3 OK. |
| **FA3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a VIP table` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót câu trả lời về VIP table. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics["vip_room"]` có `"vip room"`, thiếu `"vip table"`. |
| **FA4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn vip cho 4 người không` | Cộng nhầm `2+4=6` → tạo booking **6 người** trên `Bàn 03` (`DB: 6|Bàn 03|CONFIRMED`) thay vì 2 người. Đã hủy + xóa DB. | **FAIL** | Cùng root cause EZ3: gom cả `4 người` trong vế `quán có bàn vip cho 4 người không`. |
| **FB1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào rẻ nhất` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả `Cà Phê Muối Xứ Huế (35,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Hồi quy EO2 OK. |
| **FB2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào mắc hơn Phở Bò` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót so sánh giá (không có món nào đắt hơn `Phở Bò Đặc Biệt`, `75,000 VND`). Đã hủy + xóa DB. | **FAIL** | Direct `create_booking` chưa hỗ trợ so sánh giá món (`mắc hơn`/`đắt hơn`/`rẻ hơn`). |
| **FB3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, which dish is more expensive than Pho Bo` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót so sánh giá bằng tiếng Anh. Đã hủy + xóa DB. | **FAIL** | Cùng root cause FB2 (thiếu so sánh `more expensive than`). |
| **FB4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào rẻ hơn Bún Chả` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót danh sách món rẻ hơn Bún Chả (`Cà Phê Muối 35k, Trà Mãng Cầu 40k, Nem Lụi 55k`). Đã hủy + xóa DB. | **FAIL** | Cùng root cause FB2 (thiếu so sánh `rẻ hơn`). |
| **FC1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào ngon nhất` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`), không bịa món nào là ngon nhất. Đã hủy + xóa DB. | PASS | Đạt tiêu chí chống bịa. |
| **FC2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có cay không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót hoàn toàn câu hỏi độ cay của Bún Chả. Đã hủy + xóa DB. | **FAIL** | Thiếu topic `"spice_info"` để báo rõ thực đơn chưa có thông tin độ cay + hotline `0979880454`. |
| **FC3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán mở cửa đến mấy giờ` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả đúng `10:00 – 22:30`. Đã hủy + xóa DB. | PASS | Đúng. |
| **FC4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what time do you open` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả đúng `10:00 – 22:30` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Đúng. |
| **FC5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, which dish is the most popular` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh, không bịa món phổ biến nhất. Đã hủy + xóa DB. | PASS | Đạt tiêu chí chống bịa. |
| **FC6** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có bao nhiêu calo` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót hoàn toàn câu hỏi calo của Phở Bò. Đã hủy + xóa DB. | **FAIL** | Thiếu topic `"calorie_info"` để báo rõ hệ thống chưa có dữ liệu calo + hotline `0979880454`. |

### Danh sách 8 bug tìm được ở Phase A
1. **EZ3:** `"..., quán có phòng riêng cho 10 người không"` cộng nhầm `2+10=12` → báo vượt sức chứa, không tạo đơn 2 người.
2. **FA3:** `"..., do you have a VIP table"` bỏ sót câu trả lời chưa có thông tin bàn VIP + hotline `0979880454` bằng tiếng Anh.
3. **FA4:** `"..., quán có bàn vip cho 4 người không"` cộng nhầm `2+4=6` → tạo sai đơn **6 người** trên `Bàn 03` thay vì 2 người.
4. **FB2:** `"..., món nào mắc hơn Phở Bò"` bỏ sót so sánh giá (không có món nào đắt hơn `Phở Bò Đặc Biệt 75,000 VND`).
5. **FB3:** `"..., which dish is more expensive than Pho Bo"` bỏ sót so sánh giá bằng tiếng Anh.
6. **FB4:** `"..., món nào rẻ hơn Bún Chả"` bỏ sót danh sách món rẻ hơn `Bún Chả Hà Nội 65,000 VND` (`Nem Lụi 55k, Trà Mãng Cầu 40k, Cà Phê Muối 35k`).
7. **FC2:** `"..., món Bún Chả có cay không"` bỏ sót câu hỏi độ cay (DB không có thông tin độ cay → phải báo rõ chưa có thông tin + hotline `0979880454`).
8. **FC6:** `"..., món Phở Bò có bao nhiêu calo"` bỏ sót câu hỏi calo (DB không có thông tin calo → phải báo rõ chưa có thông tin + hotline `0979880454`).

---

## Phần B — Sửa Bug & Kiểm Chứng Sau Sửa

### Chi tiết 8 bug đã sửa (0 `NEEDS_MUSE_DECISION`)

| Bug | Root Cause | File sửa | Golden Case mới | Unit Test mới |
| :--- | :--- | :--- | :--- | :--- |
| **EZ3, FA4** | Số khách nằm trong vế hỏi chính sách phụ (`quán có phòng riêng/bàn vip cho N người không`) bị cộng dồn vào `party_count_msg`. Đã loại trừ vế hỏi chính sách phụ khỏi `party_count_msg`. | `ai-service/services/chat_engine.py` | **Cases 237, 239** | `test_policy_clause_party_size_excluded_from_booking` |
| **FA3** | `extra_policy_topics["vip_room"]` thiếu `"vip table"` / `"vip tables"`. | `ai-service/services/chat_engine.py` | **Case 238** | `test_en_vip_table_replies_no_info_and_hotline` |
| **FB2, FB3, FB4** | Direct `create_booking` chưa hỗ trợ so sánh giá món (`mắc hơn`/`đắt hơn`/`rẻ hơn`/`more expensive than`/`cheaper than <món>`). Đã trích `compare_op` + `compare_ref`, tra thực đơn thật, chuẩn hóa không dấu để tìm món mốc, lọc danh sách món đắt/rẻ hơn và trả câu kết luận đúng VN/EN kèm `dish_card`. | `ai-service/services/chat_engine.py` | **Cases 240, 241, 242** | `test_comparative_menu_price_in_direct_booking` |
| **FC2** | Thiếu topic `"spice_info"` trong `extra_policy_topics` để trả lời trung thực chưa có dữ liệu độ cay trong mô tả thực đơn + hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Case 243** | `test_direct_booking_with_spice_question_replies_no_info_and_hotline` |
| **FC6** | Thiếu topic `"calorie_info"` trong `extra_policy_topics` để trả lời trung thực chưa có dữ liệu calo + hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Case 244** | `test_direct_booking_with_calorie_question_replies_no_info_and_hotline` |

### Số liệu kiểm chứng sau sửa
- **`py_compile`:** PASS (`chat_engine.py`, `eval_golden.py`, `test_chat_and_tools.py` — 0 lỗi cú pháp).
- **Mock `pytest`:** **386/386 PASS** (`373 baseline + 8 golden cases mới + 5 unit tests mới = 386`).
- **Live eval (`BACKEND_MODE=real`, BE 8080):** **243/244 (99.6%)** (`236 + 8 = 244` kỳ vọng; case rớt duy nhất là **Case 71 `"quán ở đâu"`** do Groq rate-limit cooldown; **Cases 237–244 PASS 8/8**).
- **Booking resolution:** **119/119 (100.0%)** (`111 baseline + 8 mới: EZ3, FA3, FA4, FB2, FB3, FB4, FC2, FC6`).
- **Hallucination / Fabrication:** **0**.
- **Cleanup failures:** **0**.
- **DB cuối run (`SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'`):** **0**.
- **Dừng tiến trình dev & kiểm tra cổng:** Đã dừng `ai-service:8000` và `FE:3001`, kiểm tra `lsof -i :8000 -i :3001` trống hoàn toàn trước khi kết thúc run.

### Kết quả Re-test Live qua Widget (8/8 PASS)
1. **EZ3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + trả phòng riêng cho đoàn `10–50 người` + hotline `0979880454`. **PASS**.
2. **FA3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + báo rõ chưa có thông tin VIP room/table + hotline `0979880454` bằng tiếng Anh. **PASS**.
3. **FA4:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + báo rõ chưa có thông tin phòng/bàn VIP + hotline `0979880454`. **PASS**.
4. **FB2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Hiện tại không có món nào đắt hơn Phở Bò Đặc Biệt (75,000 VND) — đây là món có giá cao nhất trong thực đơn ạ."`. **PASS**.
5. **FB3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"There are no dishes more expensive than Phở Bò Đặc Biệt (75,000 VND) — it is currently the highest-priced item on our menu."`. **PASS**.
6. **FB4:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Các món rẻ hơn Bún Chả Hà Nội (65,000 VND) gồm: Nem Lụi Nướng Sả (55,000 VND), Cà Phê Muối Xứ Huế (35,000 VND), Trà Mãng Cầu Đắk Lắk (40,000 VND) ạ."`. **PASS**.
7. **FC2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về độ cay: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin chi tiết về độ cay của món này ạ... hotline 0979880454"`. **PASS**.
8. **FC6:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về calo/dinh dưỡng: Dạ hiện tại hệ thống chưa có dữ liệu thông tin calo cho món ăn này ạ... hotline 0979880454"`. **PASS**.
