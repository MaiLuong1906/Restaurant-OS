# Báo Cáo Săn Bug Vòng 32 (Test + Fix) — AI Chat Widget Live

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head nhánh lúc chạy test (Phase A):** `a899cf8` (commit fix vòng 31)
- **Head `origin/dev` lúc chạy:** `342dc0a`
- **Môi trường:** BE 8080 (`restaurant-os-backend`), `ai-service:8000` (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), PostgreSQL `restaurant-os-pgvector`, Playwright `/tmp/pw-runner` + system Chrome.
- **Warm-up trước Phase A (`"quán ở đâu"`):** lần 1 chạm cold-start (`AI trực tuyến tạm bận`), lần 2 vào live backend thành công (`totalColdHits=1`). Trong toàn bộ 17 case Phase A: **0 lần chạm cold-start**.
- **Kiểm tra dữ liệu thật trước khi chấm (`GET http://localhost:8080/api/v1/dishes`):**
  - `Trà Mãng Cầu Đắk Lắk`: mô tả `"Trà lài ủ lạnh kết hợp mãng cầu xiêm tươi ngọt dịu mát"` → **có ghi vị `"ngọt dịu mát"`**.
  - `Nem Lụi Nướng Sả`: mô tả `"Set 5 xiên nem lụi nướng sả, bánh tráng và tương chấm đậu phộng"` → **không ghi rõ loại thịt**.
  - `Phở Bò Đặc Biệt` và `Bún Chả Hà Nội`: mô tả **không có chứng nhận dị ứng đậu phộng**.

---

## Phần A — Kết Quả Test 17 Case Qua Widget Live (Trước Fix)

**Tổng kết Phase A:** **11/17 PASS**, **6/17 FAIL** (`FK3, FM1, FM2, FM3, FM5, FM6`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **FI1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a private room for 10 people` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả phòng riêng `10–50 guests` + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FD2 OK. |
| **FI2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng riêng cho 4 người không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả phòng riêng `10–50 người` + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Đúng. |
| **FI3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a private room for 4 people` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả phòng riêng `10–50 guests` + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FD2 OK. |
| **FJ1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Pho Bo spicy` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có thông tin độ cay + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FF2 OK. |
| **FJ2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có cay không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin độ cay + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Đúng. |
| **FJ3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Nem Lui spicy` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có thông tin độ cay + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FF2 OK. |
| **FK1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Ca Phe Muoi have sugar` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có thông tin lượng đường + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FH1 OK. |
| **FK2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Cà Phê Muối có đường không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin lượng đường + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Đúng. |
| **FK3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có ngọt không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót câu trả lời về độ ngọt của Trà Mãng Cầu (`ngọt dịu mát`). Đã hủy + xóa DB. | **FAIL** | Thiếu topic `"sweetness_info"` trong `extra_policy_topics`. |
| **FL1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có gluten không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin gluten + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát FH2 OK. |
| **FL2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Nem Lui gluten-free` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có thông tin gluten + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FH2 OK. |
| **FM1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có chứa đậu phộng không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót câu hỏi dị ứng đậu phộng. Đã hủy + xóa DB. | **FAIL** | Thiếu topic `"peanut_info"` (khớp riêng cụm câu hỏi, không khớp ghi chú `dị ứng đậu phộng`). |
| **FM2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha contain peanuts` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót câu hỏi dị ứng đậu phộng. Đã hủy + xóa DB. | **FAIL** | Cùng root cause FM1 (`"peanut_info"`). |
| **FM3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi làm từ thịt gì` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót câu hỏi loại thịt của Nem Lụi. Đã hủy + xóa DB. | **FAIL** | Thiếu topic `"ingredient_info"` báo mô tả chưa ghi rõ loại thịt + hotline `0979880454`. |
| **FM4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there parking for motorbikes` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả chỗ để xe máy miễn phí trước cửa có bảo vệ bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Đúng. |
| **FM5** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bãi đỗ ô tô không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót thông tin bãi đỗ ô tô (`cách 50m có bảo vệ`). Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics["parking"]` thiếu `"bãi đỗ"` / `"đỗ ô tô"`. |
| **FM6** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a car park` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót thông tin bãi đỗ ô tô bằng tiếng Anh. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics["parking"]` thiếu `"car park"`. |

### Danh sách 6 bug tìm được ở Phase A
1. **FK3:** `"..., món Trà Mãng Cầu có ngọt không"` bỏ sót độ ngọt (mô tả thật có ghi `"ngọt dịu mát"`).
2. **FM1:** `"..., món Phở Bò có chứa đậu phộng không"` bỏ sót câu trả lời chưa có thông tin xác nhận dị ứng đậu phộng + hotline `0979880454`.
3. **FM2:** `"..., does Bun Cha contain peanuts"` bỏ sót câu trả lời tiếng Anh về đậu phộng + hotline `0979880454`.
4. **FM3:** `"..., món Nem Lụi làm từ thịt gì"` bỏ sót câu trả lời mô tả thực đơn chưa ghi rõ loại thịt + hotline `0979880454`.
5. **FM5:** `"..., quán có bãi đỗ ô tô không"` bỏ sót thông tin bãi đỗ ô tô cách 50m có bảo vệ.
6. **FM6:** `"..., do you have a car park"` bỏ sót thông tin bãi đỗ ô tô cách 50m có bảo vệ bằng tiếng Anh.

---

## Phần B — Sửa Bug & Kiểm Chứng Sau Sửa

### Chi tiết 6 bug đã sửa (0 `NEEDS_MUSE_DECISION`)

| Bug | Root Cause | File sửa | Golden Case mới | Unit Test mới |
| :--- | :--- | :--- | :--- | :--- |
| **FK3** | Thiếu topic `"sweetness_info"` trong `extra_policy_topics`. Đã bổ sung: với `Trà Mãng Cầu` trả đúng mô tả thật (`"ngọt dịu mát"`), với món khác báo chưa có thông tin độ ngọt + hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Case 249** | `test_vn_tra_mang_cau_sweetness_grounded_in_description` |
| **FM1, FM2** | Thiếu topic `"peanut_info"` (chỉ khớp câu hỏi `có chứa đậu phộng`/`contain peanuts`, không khớp ghi chú `dị ứng đậu phộng` để tránh phá unit test ghi chú dị ứng). | `ai-service/services/chat_engine.py` | **Cases 250, 251** | `test_peanut_allergy_after_booking_vn_and_en` |
| **FM3** | Thiếu topic `"ingredient_info"` (`làm từ thịt gì`/`thịt gì`/`what meat`) báo rõ mô tả thực đơn chưa ghi rõ loại thịt + hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Case 252** | `test_vn_nem_lui_meat_type_replies_no_info_and_hotline` |
| **FM5, FM6** | `extra_policy_topics["parking"]` thiếu `"bãi đỗ"`/`"đỗ ô tô"`/`"car park"`. | `ai-service/services/chat_engine.py` | **Cases 253, 254** | `test_vn_bai_do_o_to_maps_to_parking`, `test_en_car_park_maps_to_parking` |

### Số liệu kiểm chứng sau sửa
- **`py_compile`:** PASS (`chat_engine.py`, `eval_golden.py`, `test_chat_and_tools.py` — 0 lỗi cú pháp).
- **Mock `pytest`:** **405/405 PASS** (`394 baseline + 6 golden cases mới + 5 unit tests mới = 405`).
- **Live eval (`BACKEND_MODE=real`, BE 8080):** **253/254 (99.6%)** (`248 + 6 = 254` kỳ vọng; case rớt duy nhất là **Case 71 `"quán ở đâu"`** do Groq rate-limit cooldown; **Cases 249–254 PASS 6/6**).
- **Booking resolution:** **129/129 (100.0%)** (`123 baseline + 6 mới: FK3, FM1, FM2, FM3, FM5, FM6`).
- **Hallucination / Fabrication:** **0**.
- **Cleanup failures:** **0**.
- **DB cuối run (`SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'`):** **0**.
- **Dừng tiến trình dev & kiểm tra cổng:** Đã dừng `ai-service:8000` và `FE:3001`, kiểm tra `lsof -i :8000 -i :3001` trống hoàn toàn trước khi kết thúc run.

### Kết quả Re-test Live qua Widget (6/6 PASS)
1. **FK3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về độ ngọt: Theo mô tả thực đơn, Trà Mãng Cầu Đắk Lắk có vị ngọt dịu mát ạ."`. **PASS**.
2. **FM1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về dị ứng/đậu phộng: Dạ hiện tại hệ thống chưa có thông tin xác nhận về thành phần đậu phộng cho món này ạ... hotline 0979880454"`. **PASS**.
3. **FM2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Allergen/Peanut info: Sorry, our menu data currently does not include peanut allergen certification for this dish... 0979880454"`. **PASS**.
4. **FM3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về nguyên liệu/loại thịt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ loại thịt cụ thể của món này ạ... hotline 0979880454"`. **PASS**.
5. **FM5:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về chỗ để xe: Xe máy miễn phí ngay trước cửa có bảo vệ; bãi đỗ ô tô cách nhà hàng 50m có bảo vệ trông giữ."`. **PASS**.
6. **FM6:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Parking: Free motorbike parking in front with security; car parking is 50m away with security."`. **PASS**.
