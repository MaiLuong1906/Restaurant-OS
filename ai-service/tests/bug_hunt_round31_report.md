# Báo Cáo Săn Bug Vòng 31 (Test + Fix) — AI Chat Widget Live

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head nhánh lúc chạy test (Phase A):** `79677ad` (commit fix vòng 30)
- **Head `origin/dev` lúc chạy:** `342dc0a`
- **Môi trường:** BE 8080 (`restaurant-os-backend`), `ai-service:8000` (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), PostgreSQL `restaurant-os-pgvector`, Playwright `/tmp/pw-runner` + system Chrome.
- **Warm-up trước Phase A (`"quán ở đâu"`):** lần 1 chạm cold-start (`AI trực tuyến tạm bận`), lần 2 vào live backend thành công (`totalColdHits=1`). Trong toàn bộ 17 case Phase A: **0 lần chạm cold-start**.
- **Kiểm tra dữ liệu thật trước khi chấm (`GET http://localhost:8080/api/v1/dishes`):** 5 món thật không có trường độ cay, calo, thành phần đường hay chứng nhận gluten (`Trà Mãng Cầu Đắk Lắk`: `"Trà lài ủ lạnh kết hợp mãng cầu xiêm tươi ngọt dịu mát"`, không ghi rõ lượng đường; `Phở Bò Đặc Biệt`: không ghi gluten/cay/calo; `Nem Lụi Nướng Sả` và `Bún Chả Hà Nội`: không ghi độ cay/calo).

---

## Phần A — Kết Quả Test 17 Case Qua Widget Live (Trước Fix)

**Tổng kết Phase A:** **13/17 PASS**, **4/17 FAIL** (`FD2, FF2, FH1, FH2`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **FD1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng riêng cho 6 người không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả không gian riêng `10–50 người` + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát EZ3 OK. |
| **FD2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a VIP table for 8 people` | Bắt nhầm `8 people` thay vì `for 2` → cảnh báo vượt tối đa 6 chỗ (bằng tiếng Việt), không tạo booking 2 người (`DB: none`). | **FAIL** | Regex loại trừ số người trong vế chính sách phụ chỉ có tiếng Việt, thiếu tiếng Anh `do you have a VIP table for 8 people`. |
| **FD3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have VIP tables` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có thông tin VIP room/table + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FA3 OK. |
| **FD4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn vip cho 10 người không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin phòng/bàn VIP + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát FA4 OK. |
| **FE1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào rẻ hơn Phở Bò` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả đủ 4 món rẻ hơn (`Nem Lụi 55k, Cà Phê Muối 35k, Trà Mãng Cầu 40k, Bún Chả 65k`) + 4 thẻ món. Đã hủy + xóa DB. | PASS | Khái quát FB4 OK. |
| **FE2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, which dish is cheaper than Bun Cha` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả đủ 3 món rẻ hơn (`Nem Lụi 55k, Cà Phê Muối 35k, Trà Mãng Cầu 40k`) bằng tiếng Anh + 3 thẻ món. Đã hủy + xóa DB. | PASS | Khái quát FB3/FB4 OK. |
| **FE3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào đắt hơn Bún Chả` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả `Phở Bò Đặc Biệt (75,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Khái quát FB2 OK. |
| **FE4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, which dish is more expensive than Nem Lui` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả đủ 2 món (`Bún Chả 65k, Phở Bò 75k`) bằng tiếng Anh + 2 thẻ món. Đã hủy + xóa DB. | PASS | Khái quát FB3 OK. |
| **FF1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có cay không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin độ cay + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát FC2 OK. |
| **FF2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Bun Cha spicy` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót câu trả lời độ cay bằng tiếng Anh. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics["spice_info"]` chỉ khớp `"is it spicy"`, sót `r'\bspicy\b'` khi tên món nằm giữa. |
| **FF3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có cay không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin độ cay + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát FC2 OK. |
| **FG1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, how many calories does Bun Cha have` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có dữ liệu calo + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FC6 OK. |
| **FG2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi bao nhiêu calo` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có dữ liệu calo + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát FC6 OK. |
| **FH1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có đường không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót câu hỏi về thành phần đường. Đã hủy + xóa DB. | **FAIL** | Thiếu topic `"sugar_info"` để báo rõ chưa có thông tin lượng đường + hotline `0979880454`. |
| **FH2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Pho Bo gluten-free` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót câu hỏi về gluten. Đã hủy + xóa DB. | **FAIL** | Thiếu topic `"gluten_info"` để báo rõ chưa có thông tin chứng nhận gluten + hotline `0979880454`. |
| **FH3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe máy không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả chỗ để xe máy miễn phí trước cửa có bảo vệ. Đã hủy + xóa DB. | PASS | Đúng. |
| **FH4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have free wifi` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả Wi-Fi miễn phí `phoco2026` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Đúng. |

### Danh sách 4 bug tìm được ở Phase A
1. **FD2:** `"..., do you have a VIP table for 8 people"` bắt nhầm `8 people` thành số khách đặt bàn → báo vượt tối đa 6 chỗ, không tạo đơn 2 người.
2. **FF2:** `"..., is Bun Cha spicy"` bỏ sót câu trả lời chưa có thông tin độ cay + hotline `0979880454` bằng tiếng Anh.
3. **FH1:** `"..., món Trà Mãng Cầu có đường không"` bỏ sót câu trả lời chưa có thông tin lượng đường + hotline `0979880454`.
4. **FH2:** `"..., is Pho Bo gluten-free"` bỏ sót câu trả lời chưa có thông tin gluten + hotline `0979880454` bằng tiếng Anh.

---

## Phần B — Sửa Bug & Kiểm Chứng Sau Sửa

### Chi tiết 4 bug đã sửa (0 `NEEDS_MUSE_DECISION`)

| Bug | Root Cause | File sửa | Golden Case mới | Unit Test mới |
| :--- | :--- | :--- | :--- | :--- |
| **FD2** | Regex loại trừ số khách trong vế hỏi chính sách phụ mới có tiếng Việt, thiếu tiếng Anh `do you have (?:a\|an\|any)? (?:private room\|...\|vip table)s? for N people`. | `ai-service/services/chat_engine.py` | **Case 245** | `test_en_vip_table_for_8_people_does_not_override_party_size` |
| **FF2** | `extra_policy_topics["spice_info"]` chỉ kiểm `"is it spicy"`, thiếu `re.search(r'\bspicy\b', msg)`. | `ai-service/services/chat_engine.py` | **Case 246** | `test_en_is_bun_cha_spicy_replies_no_info_and_hotline` |
| **FH1** | Thiếu topic `"sugar_info"` trong `extra_policy_topics` để báo rõ chưa có thông tin lượng đường + hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Case 247** | `test_vn_sugar_question_after_booking_replies_no_info_and_hotline` |
| **FH2** | Thiếu topic `"gluten_info"` trong `extra_policy_topics` để báo rõ chưa có thông tin xác nhận gluten + hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Case 248** | `test_en_gluten_free_question_after_booking_replies_no_info_and_hotline` |

### Số liệu kiểm chứng sau sửa
- **`py_compile`:** PASS (`chat_engine.py`, `eval_golden.py`, `test_chat_and_tools.py` — 0 lỗi cú pháp).
- **Mock `pytest`:** **394/394 PASS** (`386 baseline + 4 golden cases mới + 4 unit tests mới = 394`).
- **Live eval (`BACKEND_MODE=real`, BE 8080):** **247/248 (99.6%)** (`244 + 4 = 248` kỳ vọng; case rớt duy nhất là **Case 71 `"quán ở đâu"`** do Groq rate-limit cooldown; **Cases 245–248 PASS 4/4**).
- **Booking resolution:** **123/123 (100.0%)** (`119 baseline + 4 mới: FD2, FF2, FH1, FH2`).
- **Hallucination / Fabrication:** **0**.
- **Cleanup failures:** **0**.
- **DB cuối run (`SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'`):** **0**.
- **Dừng tiến trình dev & kiểm tra cổng:** Đã dừng `ai-service:8000` và `FE:3001`, kiểm tra `lsof -i :8000 -i :3001` trống hoàn toàn trước khi kết thúc run.

### Kết quả Re-test Live qua Widget (4/4 PASS)
1. **FD2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"VIP room/table: Sorry, our system currently does not have specific information about VIP rooms or VIP tables. Please contact our hotline at 0979880454 for confirmation!"`. **PASS**.
2. **FF2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Spiciness: Sorry, our menu data currently does not include spiciness details for this dish. Please contact our hotline at 0979880454 for confirmation!"`. **PASS**.
3. **FH1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về thành phần đường: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin chi tiết về lượng đường của món này ạ... hotline 0979880454"`. **PASS**.
4. **FH2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Gluten info: Sorry, our menu data currently does not include gluten-free or allergen certification details for this dish. Please contact our hotline at 0979880454 for confirmation!"`. **PASS**.
