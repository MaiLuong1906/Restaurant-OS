# Báo Cáo Săn Bug Vòng 27 (Test + Fix) — AI Chat Widget Live

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head nhánh lúc chạy test (Phase A):** `e94b200` (commit fix vòng 26)
- **Head `origin/dev` lúc chạy:** `342dc0a`
- **Môi trường:** BE 8080 (`restaurant-os-backend`), `ai-service:8000` (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), PostgreSQL `restaurant-os-pgvector`, Playwright `/tmp/pw-runner` + system Chrome.
- **Warm-up trước Phase A (`"quán ở đâu"`):** lần 1 và lần 2 chạm cold-start (`AI trực tuyến tạm bận`), lần 3 vào live backend thành công (`totalColdHits=2`). Trong toàn bộ 17 case Phase A: **0 lần chạm cold-start**.
- **Kiểm tra dữ liệu thật trước khi chấm `EO3`:** `grep` trong `ai-service/data/policy_faq.md` xác nhận **không có** quy định về thú cưng trong RAG/policy.

---

## Phần A — Kết Quả Test 17 Case Qua Widget Live (Trước Fix)

**Tổng kết Phase A:** **12/17 PASS**, **5/17 FAIL** (`EL2, EM3, EN3, EO2, EO3`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **EK1** | `is there a vegetarian dish` | Trả tiếng Anh báo hệ thống chưa có món chay + hotline `0979880454`, 0 thẻ món mặn. | PASS | Số ít `vegetarian dish` OK. |
| **EK2** | `món chay nào` | Trả tiếng Việt báo hệ thống chưa có món chay + hotline `0979880454`, 0 thẻ món mặn. | PASS | Đúng. |
| **EK3** | `do you have vegetables dishes` | Trả tiếng Anh báo hệ thống chưa có món chay + hotline `0979880454`, 0 thẻ món mặn. | PASS | Số nhiều `vegetables` OK. |
| **EK4** | `món nào là món chay` | Trả tiếng Việt báo hệ thống chưa có món chay + hotline `0979880454`, 0 thẻ món mặn. | PASS | Đúng. |
| **EL1** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `what day is my booking` | L1 tạo `Bàn 02` (`CONFIRMED`, 2 người); L2 trả chi tiết booking bằng tiếng Anh (`Date: 21/12/2026`). Đã hủy + xóa DB. | PASS | Khái quát EG2 OK. |
| **EL2** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `on what date did I book` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 rơi fallback tiếng Anh `"Sorry, our system currently does not have specific information..."`. Đã hủy + xóa DB. | **FAIL** | `_is_booking_lookup_intent` chỉ khớp `what date is my booking`, sót cấu trúc `on what date did I book`. |
| **EL3** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `ngày nào tôi đặt bàn` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 trả đúng ngày `21/12/2026` (kèm thông tin `Bàn 02`, `19:00`, mã đặt bàn qua nhắc đơn vừa đặt). Đã hủy + xóa DB. | PASS | Trả đúng ngày `21/12/2026`, không bịa/fallback. |
| **EL4** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `mấy giờ tôi đặt bàn` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 trả đúng giờ `19:00` ngày `21/12/2026` (kèm `Bàn 02`, mã đặt bàn qua nhắc đơn vừa đặt). Đã hủy + xóa DB. | PASS | Trả đúng giờ `19:00` ngày `21/12/2026`, không bịa/fallback. |
| **EM1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 3 người thì sao` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả lời nhóm 3 người vừa bàn 4 chỗ (`Bàn 01`, `Bàn 04`). Đã hủy + xóa DB. | PASS | Khái quát EH1–EH3 OK. |
| **EM2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 5 người thì sao` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả lời nhóm 5 người vừa bàn đơn lớn nhất `6 chỗ (Bàn 03)`. Đã hủy + xóa DB. | PASS | Khái quát EH1–EH3 OK. |
| **EM3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if we are 6 people` | Tạo nhầm booking **6 người** trên `Bàn 03` (`DB: 6|Bàn 03|CONFIRMED`) thay vì 2 người và bỏ sót câu trả lời giả định cho 6 người. Đã hủy + xóa DB. | **FAIL** | `hyp_party_match` chỉ có regex tiếng Việt, sót tiếng Anh `what if we are N people` → `6 people` ghi đè `for 2`. |
| **EN1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there parking for cars` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + nối thông tin đỗ xe ô tô `50m away with security` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát EI3 OK. |
| **EN2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is the wifi password` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + nối Wi-Fi `phoco2026` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Đúng. |
| **EN3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a private room` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót hoàn toàn thông tin phòng riêng. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics` thiếu topic `"private_room"`. |
| **EO1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả giá bao nhiêu` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả giá `Bún Chả Hà Nội (65,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Khái quát EJ1 OK. |
| **EO2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào rẻ nhất` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót món rẻ nhất (`Cà Phê Muối Xứ Huế`, `35,000 VND`). Đã hủy + xóa DB. | **FAIL** | Direct `create_booking` chỉ gắn `extra_menu_tool` cho hỏi giá món cụ thể, bỏ sót `is_menu_superlative_in_booking` (`món nào rẻ nhất`). |
| **EO3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có cho mang thú cưng vào không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót hoàn toàn câu hỏi về thú cưng. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics` thiếu topic `"pet_policy"` để báo rõ chưa có thông tin thú cưng + gợi ý hotline `0979880454`. |

### Danh sách 5 bug tìm được ở Phase A
1. **EL2:** `"on what date did I book"` rơi fallback tiếng Anh thay vì trả ngày booking `21/12/2026` bằng tiếng Anh.
2. **EM3:** `"..., what if we are 6 people"` tạo sai đơn **6 người** trên `Bàn 03` thay vì tạo đơn 2 người + trả lời bằng tiếng Anh về nhóm 6 người (`Bàn 03`, 6 chỗ).
3. **EN3:** `"..., do you have a private room"` tạo booking tiếng Anh nhưng bỏ sót thông tin phòng riêng (không gian riêng cho đoàn `10–50` người + hotline `0979880454`).
4. **EO2:** `"..., món nào rẻ nhất"` tạo booking nhưng bỏ sót món rẻ nhất (`Cà Phê Muối Xứ Huế`, `35,000 VND`).
5. **EO3:** `"..., quán có cho mang thú cưng vào không"` tạo booking nhưng bỏ sót câu hỏi thú cưng (RAG không có mục thú cưng → phải báo rõ chưa có thông tin + gợi ý hotline `0979880454`).

---

## Phần B — Sửa Bug & Kiểm Chứng Sau Sửa

### Chi tiết 5 bug đã sửa (0 `NEEDS_MUSE_DECISION`)

| Bug | Root Cause | File sửa | Golden Case mới | Unit Test mới |
| :--- | :--- | :--- | :--- | :--- |
| **EL2** | `_is_booking_lookup_intent` thiếu mẫu `(?:on\|at)? what (?:time\|date\|day)\|when did i (?:book\|reserve)`. | `ai-service/services/chat_engine.py` | **Case 222** | `test_on_what_date_did_i_book_lookup` |
| **EM3** | `hyp_party_match` chỉ nhận tiếng Việt, bỏ sót `what if we are N people` khiến `6 people` ghi đè `for 2`. Đã thêm regex giả định tiếng Anh và nhánh phản hồi sức chứa bằng tiếng Anh trong direct `create_booking`. | `ai-service/services/chat_engine.py` | **Case 223** | `test_english_hypothetical_party_size_does_not_override_booking` |
| **EN3** | `extra_policy_topics` thiếu topic `"private_room"` (`private room`/`private space`/`phòng riêng`). Đã bổ sung topic và phản hồi đúng RAG (`10–50 guests` + hotline `0979880454`) theo đúng ngôn ngữ. | `ai-service/services/chat_engine.py` | **Case 224** | `test_english_direct_booking_with_private_room_replies_english` |
| **EO2** | Nhánh direct `create_booking` chưa nối `is_menu_superlative_in_booking` vào `extra_menu_tool`. Đã gắn `superlative="cheapest"/"most_expensive"`, chọn món giá min/max và trả kèm text + `dish_card`. | `ai-service/services/chat_engine.py` | **Case 225** | `test_direct_booking_with_cheapest_dish_attaches_superlative` |
| **EO3** | `extra_policy_topics` thiếu topic `"pet_policy"` (`thú cưng`/`mang chó`/`mang mèo`/`bring pets`). Đã bổ sung để báo rõ hệ thống chưa có quy định về thú cưng và gợi ý hotline `0979880454` (không bịa). | `ai-service/services/chat_engine.py` | **Case 226** | `test_direct_booking_with_pet_policy_replies_no_info_and_hotline` |

### Số liệu kiểm chứng sau sửa
- **`py_compile`:** PASS (`chat_engine.py`, `eval_golden.py`, `test_chat_and_tools.py` — 0 lỗi cú pháp).
- **Mock `pytest`:** **354/354 PASS** (`344 baseline + 5 golden cases mới + 5 unit tests mới = 354`: `122` trong `tests/test_*.py` + `6` trong `test_config.py` + `226` trong `tests/eval_golden.py`).
- **Live eval (`BACKEND_MODE=real`, BE 8080):** **225/226 (99.6%)** (`221 + 5 = 226` kỳ vọng; case rớt duy nhất là **Case 71 `"quán ở đâu"`** do Groq rate-limit cooldown; **Cases 222–226 PASS 5/5**).
- **Booking resolution:** **101/101 (100.0%)** (`96 baseline + 5 mới: EL2, EM3, EN3, EO2, EO3`).
- **Hallucination / Fabrication:** **0**.
- **Cleanup failures:** **0**.
- **DB cuối run (`SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'`):** **0**.

### Kết quả Re-test Live qua Widget (5/5 PASS)
1. **EL2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) → `"on what date did I book"` trả tiếng Anh `Date: 21/12/2026`. **PASS**.
2. **EM3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"For a group of 6 guests: Our largest single table seats 6 guests (Bàn 03), which fits a group of 6!"`. **PASS**.
3. **EN3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Private room: Pho Co Restaurant offers private space and long tables for large groups of 10–50 guests — please contact our hotline at 0979880454 for arrangement!"`. **PASS**.
4. **EO2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Món rẻ nhất tại quán là Cà Phê Muối Xứ Huế (35,000 VND) ạ."` + thẻ món `Cà Phê Muối Xứ Huế`. **PASS**.
5. **EO3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về thú cưng: Dạ hiện tại hệ thống chưa có thông tin quy định về việc mang thú cưng vào quán ạ. Bạn vui lòng liên hệ hotline 0979880454 để nhân viên xác nhận giúp nhé!"`. **PASS**.
