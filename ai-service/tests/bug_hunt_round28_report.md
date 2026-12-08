# Báo Cáo Săn Bug Vòng 28 (Test + Fix) — AI Chat Widget Live

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head nhánh lúc chạy test (Phase A):** `f0f034b` (commit fix vòng 27)
- **Head `origin/dev` lúc chạy:** `342dc0a`
- **Môi trường:** BE 8080 (`restaurant-os-backend`), `ai-service:8000` (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), PostgreSQL `restaurant-os-pgvector`, Playwright `/tmp/pw-runner` + system Chrome.
- **Warm-up trước Phase A (`"quán ở đâu"`):** lần 1 chạm cold-start (`AI trực tuyến tạm bận`), lần 2 vào live backend thành công (`totalColdHits=1`). Trong toàn bộ 17 case Phase A: **0 lần chạm cold-start**.

---

## Phần A — Kết Quả Test 17 Case Qua Widget Live (Trước Fix)

**Tổng kết Phase A:** **11/17 PASS**, **6/17 FAIL** (`EP2, EQ1, ER3, ES2, ES3, ET1`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **EP1** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `when did I book` | L1 tạo `Bàn 02` (`CONFIRMED`, 2 người); L2 trả chi tiết booking bằng tiếng Anh (`Date: 21/12/2026`). Đã hủy + xóa DB. | PASS | Khái quát EL2 OK. |
| **EP2** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `when did I make my reservation` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 rơi sang câu nhắc trùng đơn bằng **tiếng Việt** (`"Dạ bạn vừa đặt thành công..."`) thay vì trả bằng tiếng Anh. Đã hủy + xóa DB. | **FAIL** | `_is_booking_lookup_intent` thiếu `make (?:my|a|the) (?:booking|reservation)`. |
| **EP3** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `tôi đặt bàn ngày nào` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 trả đúng ngày `21/12/2026` (kèm `Bàn 02`, `19:00`, mã đặt bàn). Đã hủy + xóa DB. | PASS | Đúng ngày `21/12/2026`. |
| **EP4** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `what time did I book` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 trả chi tiết booking bằng tiếng Anh (`Time: 19:00`, `Date: 21/12/2026`). Đã hủy + xóa DB. | PASS | Khái quát EL2 OK. |
| **EQ1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if there are 4 of us` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót câu trả lời giả định về nhóm 4 người. Đã hủy + xóa DB. | **FAIL** | `hyp_party_match` tiếng Anh chỉ khớp `people|guests|persons|pax`, sót `of us`. |
| **EQ2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu có 8 người thì sao` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + cảnh báo nhóm 8 người vượt tối đa `6 chỗ`, gợi ý tách 2 bàn/ghép bàn + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Đúng. |
| **EQ3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if we are 8 people` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + cảnh báo tiếng Anh nhóm 8 người vượt tối đa `6 guests`, split/merge + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát EM3 OK. |
| **ER1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a private dining room` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + nối thông tin phòng riêng (`10–50 guests` + hotline `0979880454`) bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát EN3 OK. |
| **ER2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng riêng không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + nối thông tin phòng riêng (`10–50 người` + hotline `0979880454`). Đã hủy + xóa DB. | PASS | Đúng. |
| **ER3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có không gian riêng cho đoàn không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót thông tin không gian riêng cho đoàn. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics` `"private_room"` thiếu cụm tiếng Việt `"không gian riêng"`. |
| **ES1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào đắt nhất` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả `Phở Bò Đặc Biệt (75,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Khái quát EO2 OK. |
| **ES2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, which dish is the cheapest` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót món rẻ nhất (`Cà Phê Muối Xứ Huế`, `35,000 VND`). Đã hủy + xóa DB. | **FAIL** | `is_menu_superlative_in_booking` chỉ có từ khóa tiếng Việt, thiếu tiếng Anh `"cheapest"` + mẫu câu trả lời tiếng Anh. |
| **ES3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is the most expensive dish` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót món đắt nhất (`Phở Bò Đặc Biệt`, `75,000 VND`). Đã hủy + xóa DB. | **FAIL** | Cùng root cause ES2: thiếu `"most expensive"` trong `is_menu_superlative_in_booking` + câu trả lời tiếng Anh. |
| **ES4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu giá bao nhiêu` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả `Trà Mãng Cầu Đắk Lắk (40,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Đúng. |
| **ET1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I bring my dog` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót câu hỏi mang chó/thú cưng. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics` `"pet_policy"` thiếu `"bring my dog"`/`"bring a dog"`/`"bring my cat"`. |
| **ET2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có cho mang chó vào không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo rõ chưa có thông tin quy định mang thú cưng + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát EO3 OK. |
| **ET3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi giá bao nhiêu` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả `Nem Lụi Nướng Sả (55,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Đúng. |

### Danh sách 6 bug tìm được ở Phase A
1. **EP2:** `"when did I make my reservation"` rơi sang câu nhắc trùng đơn bằng tiếng Việt thay vì trả chi tiết booking (`21/12/2026`) bằng tiếng Anh.
2. **EQ1:** `"..., what if there are 4 of us"` bỏ sót câu trả lời giả định cho nhóm 4 người (`4-seat tables Bàn 01, Bàn 04`).
3. **ER3:** `"..., quán có không gian riêng cho đoàn không"` bỏ sót thông tin không gian riêng cho đoàn `10–50` người + hotline `0979880454`.
4. **ES2:** `"..., which dish is the cheapest"` bỏ sót món rẻ nhất (`Cà Phê Muối Xứ Huế`, `35,000 VND`) bằng tiếng Anh.
5. **ES3:** `"..., what is the most expensive dish"` bỏ sót món đắt nhất (`Phở Bò Đặc Biệt`, `75,000 VND`) bằng tiếng Anh.
6. **ET1:** `"..., can I bring my dog"` bỏ sót câu trả lời chưa có thông tin chính sách thú cưng + hotline `0979880454` bằng tiếng Anh.

---

## Phần B — Sửa Bug & Kiểm Chứng Sau Sửa

### Chi tiết 6 bug đã sửa (0 `NEEDS_MUSE_DECISION`)

| Bug | Root Cause | File sửa | Golden Case mới | Unit Test mới |
| :--- | :--- | :--- | :--- | :--- |
| **EP2** | `_is_booking_lookup_intent` chỉ nhận `did i (?:book\|reserve)`, thiếu `make (?:my\|a\|the) (?:booking\|reservation)`. | `ai-service/services/chat_engine.py` | **Case 227** | `test_when_did_i_make_my_reservation_lookup` |
| **EQ1** | Regex giả định tiếng Anh `hyp_party_match` thiếu cụm `of us` sau số người. | `ai-service/services/chat_engine.py` | **Case 228** | `test_english_hypothetical_of_us_parsed` |
| **ER3** | `extra_policy_topics` `"private_room"` thiếu cụm `"không gian riêng"` / `"khong gian rieng"`. | `ai-service/services/chat_engine.py` | **Case 229** | `test_vn_khong_gian_rieng_maps_to_private_room` |
| **ES2** | `is_menu_superlative_in_booking` thiếu từ khóa tiếng Anh `"cheapest"`/`"least expensive"` và mẫu câu trả lời tiếng Anh trong direct `create_booking`. | `ai-service/services/chat_engine.py` | **Case 230** | `test_english_superlative_cheapest_and_most_expensive_after_booking` |
| **ES3** | Cùng root cause ES2: thiếu `"most expensive"`/`"priciest"` và mẫu câu trả lời tiếng Anh. | `ai-service/services/chat_engine.py` | **Case 231** | `test_english_superlative_cheapest_and_most_expensive_after_booking` |
| **ET1** | `extra_policy_topics` `"pet_policy"` thiếu `"bring my dog"`/`"bring a dog"`/`"bring my cat"`/`"dogs allowed"`. | `ai-service/services/chat_engine.py` | **Case 232** | `test_english_bring_my_dog_maps_to_pet_policy` |

### Số liệu kiểm chứng sau sửa
- **`py_compile`:** PASS (`chat_engine.py`, `eval_golden.py`, `test_chat_and_tools.py` — 0 lỗi cú pháp).
- **Mock `pytest`:** **365/365 PASS** (`354 baseline + 6 golden cases mới + 5 unit tests mới = 365`: `127` trong `tests/test_*.py` + `6` trong `test_config.py` + `232` trong `tests/eval_golden.py`).
- **Live eval (`BACKEND_MODE=real`, BE 8080):** **231/232 (99.6%)** (`226 + 6 = 232` kỳ vọng; case rớt duy nhất là **Case 71 `"quán ở đâu"`** do Groq rate-limit cooldown; **Cases 227–232 PASS 6/6**).
- **Booking resolution:** **107/107 (100.0%)** (`101 baseline + 6 mới: EP2, EQ1, ER3, ES2, ES3, ET1`).
- **Hallucination / Fabrication:** **0**.
- **Cleanup failures:** **0**.
- **DB cuối run (`SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'`):** **0**.

### Kết quả Re-test Live qua Widget (6/6 PASS)
1. **EP2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) → `"when did I make my reservation"` trả tiếng Anh `Date: 21/12/2026`. **PASS**.
2. **EQ1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"For a group of 4 guests: We have 4-seat tables (Bàn 01, Bàn 04) that fit your party well."`. **PASS**.
3. **ER3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về phòng riêng: Nhà hàng Phố Cổ có không gian riêng và hỗ trợ ghép bàn dài cho đoàn 10–50 người — bạn vui lòng liên hệ hotline 0979880454..."`. **PASS**.
4. **ES2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"The cheapest item on our menu is Cà Phê Muối Xứ Huế (35,000 VND)."` + thẻ món `Cà Phê Muối Xứ Huế`. **PASS**.
5. **ES3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"The most expensive item on our menu is Phở Bò Đặc Biệt (75,000 VND)."` + thẻ món `Phở Bò Đặc Biệt`. **PASS**.
6. **ET1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Pet policy: Sorry, our system currently does not have specific information about bringing pets. Please contact our hotline at 0979880454 for confirmation!"`. **PASS**.
