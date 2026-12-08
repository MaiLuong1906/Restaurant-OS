# Báo Cáo Săn Bug Vòng 26 (Test + Fix) — AI Chat Widget Live

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head nhánh lúc chạy test (Phase A):** `8ab1094` (commit fix vòng 25)
- **Head `origin/dev` lúc chạy:** `342dc0a`
- **Môi trường:** BE 8080 (`restaurant-os-backend`), `ai-service:8000` (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), PostgreSQL `restaurant-os-pgvector`, Playwright `/tmp/pw-runner` + system Chrome.
- **Warm-up trước Phase A (`"quán ở đâu"`):** lần 1 chạm cold-start (`AI trực tuyến tạm bận`), lần 2 vào live backend thành công (`totalColdHits=1`). Trong toàn bộ 17 case Phase A: **0 lần chạm cold-start**.

---

## Phần A — Kết Quả Test 17 Case Qua Widget Live (Trước Fix)

**Tổng kết Phase A:** **10/17 PASS**, **7/17 FAIL** (`EF3, EG2, EH1, EH2, EH3, EI3, EJ1`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **EF1** | `món nào toàn rau` | Trả đúng thực đơn hiện chưa có món chay + gợi ý hotline `0979880454`, 0 thẻ món mặn. | PASS | Khái quát EB1 chạy tốt cho "toàn rau". |
| **EF2** | `món nào từ rau` | Trả đúng thực đơn hiện chưa có món chay + gợi ý hotline `0979880454`, 0 thẻ món mặn. | PASS | Khái quát EB1 chạy tốt cho "từ rau". |
| **EF3** | `are there any vegetable dishes` | Liệt kê + trả 5 thẻ món mặn (`Nem Lụi`, `Cà Phê Muối`, `Trà Mãng Cầu`, `Bún Chả`, `Phở Bò`). | **FAIL** | Chỉ nhận số nhiều `"vegetables"`, sót số ít `"vegetable"` → không gán `diet="chay"`. |
| **EF4** | `món nào làm toàn rau` | Trả đúng thực đơn hiện chưa có món chay + gợi ý hotline `0979880454`, 0 thẻ món mặn. | PASS | Khái quát EB1 chạy tốt cho "làm toàn rau". |
| **EG1** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `what is my reservation time` | L1 tạo đơn `Bàn 02` (`CONFIRMED`, 2 người); L2 trả chi tiết booking bằng tiếng Anh (`Date: 21/12/2026`, `Time: 19:00`). Đã hủy + xóa DB. | PASS | Tra cứu giờ bằng tiếng Anh đúng. |
| **EG2** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `what date is my booking` | L1 tạo đơn `Bàn 02` (`CONFIRMED`); L2 rơi fallback tiếng Anh `"Sorry, our system currently does not have specific information..."`. Đã hủy + xóa DB. | **FAIL** | `_is_booking_lookup_intent` chỉ nhận `what time`/`when`, sót `what date`/`what day`. |
| **EG3** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `which table did I book` | L1 tạo đơn `Bàn 02` (`CONFIRMED`); L2 trả chi tiết booking bằng tiếng Anh (`Table: Bàn 02`). Đã hủy + xóa DB. | PASS | Khớp DB. |
| **EG4** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `what is my booking status` | L1 tạo đơn `Bàn 02` (`CONFIRMED`); L2 trả chi tiết booking bằng tiếng Anh (`Status: CONFIRMED`). Đã hủy + xóa DB. | PASS | Khớp DB. |
| **EH1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 6 người thì sao` | Cộng nhầm `2+6=8` → cảnh báo nhóm 8 người vượt tối đa 6 chỗ, không tạo booking 2 người và không trả lời về nhóm 6 người (`DB: none`). | **FAIL** | Regex tổng khách gom cả số người trong vế giả định `nếu đi 6 người thì sao`. |
| **EH2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 8 người thì sao` | Cộng nhầm `2+8=10` → cảnh báo nhóm 10 người vượt tối đa 6 chỗ, không tạo booking 2 người (`DB: none`). | **FAIL** | Cùng root cause với EH1 (`2+8=10`). |
| **EH3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 4 người thì sao` | Cộng nhầm `2+4=6` → tạo booking **6 người** trên `Bàn 03` (`DB: 6|Bàn 03|CONFIRMED`) thay vì 2 người, bỏ sót câu hỏi giả định 4 người. Đã hủy + xóa DB. | **FAIL** | Cùng root cause với EH1 (`2+4=6`). |
| **EI1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, where are you located` | Tạo booking `Bàn 02` (`CONFIRMED`, 2 người) bằng tiếng Anh + nối đúng địa chỉ `12 Hang Be, Hoan Kiem, Hanoi` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Cả 2 ý bằng tiếng Anh. |
| **EI2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what time do you close` | Tạo booking `Bàn 02` (`CONFIRMED`, 2 người) bằng tiếng Anh + nối đúng giờ mở cửa `10:00 – 22:30` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Cả 2 ý bằng tiếng Anh. |
| **EI3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have parking` | Tạo booking `Bàn 02` (`CONFIRMED`, 2 người) bằng tiếng Anh nhưng bỏ sót hoàn toàn thông tin đỗ xe. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics` thiếu từ khóa tiếng Anh `"parking"`. |
| **EJ1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò giá bao nhiêu` | Tạo booking `Bàn 02` (`CONFIRMED`, 2 người) nhưng bỏ sót giá món Phở Bò Đặc Biệt (`75,000 VND`). Đã hủy + xóa DB. | **FAIL** | Nhánh tạo booking 1 lượt không nhận/chạy `extra_menu_tool`. |
| **EJ2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, tối nay quán đông không` | Tạo booking `Bàn 02` (`CONFIRMED`, 2 người), không bịa mức độ đông/vắng. Đã hủy + xóa DB. | PASS | Đúng tiêu chí chống bịa. |
| **EJ3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có món nào đặc biệt không` | Tạo booking `Bàn 02` (`CONFIRMED`, 2 người), không bịa món đặc biệt ngoài thực đơn. Đã hủy + xóa DB. | PASS | Đúng tiêu chí chống bịa. |

### Danh sách 7 bug tìm được ở Phase A
1. **EF3:** `"are there any vegetable dishes"` trả 5 thẻ món mặn thay vì báo chưa có món chay/rau củ bằng tiếng Anh + hotline `0979880454`.
2. **EG2:** `"what date is my booking"` rơi fallback thay vì trả ngày booking `21/12/2026` bằng tiếng Anh.
3. **EH1:** `"..., nếu đi 6 người thì sao"` cộng nhầm `2+6=8` → báo vượt sức chứa 8 người, không tạo booking 2 người và không trả lời về nhóm 6 người (`Bàn 03`, 6 chỗ).
4. **EH2:** `"..., nếu đi 8 người thì sao"` cộng nhầm `2+8=10` → báo vượt sức chứa 10 người, không tạo booking 2 người và không trả lời riêng về nhóm 8 người.
5. **EH3:** `"..., nếu đi 4 người thì sao"` cộng nhầm `2+4=6` → tạo booking 6 người trên `Bàn 03` thay vì 2 người + trả lời về nhóm 4 người (`Bàn 01`/`Bàn 04`).
6. **EI3:** `"..., do you have parking"` tạo booking tiếng Anh nhưng bỏ sót thông tin đỗ xe bằng tiếng Anh.
7. **EJ1:** `"..., món Phở Bò giá bao nhiêu"` tạo booking nhưng bỏ sót giá `Phở Bò Đặc Biệt (75,000 VND)`.

---

## Phần B — Sửa Bug & Kiểm Chứng Sau Sửa

### Chi tiết 7 bug đã sửa (0 `NEEDS_MUSE_DECISION`)

| Bug | Root Cause | File sửa | Golden Case mới | Unit Test mới |
| :--- | :--- | :--- | :--- | :--- |
| **EF3** | Điều kiện gán `diet="chay"` chỉ khớp `"vegetables"` (số nhiều), sót `"vegetable"` (số ít). | `ai-service/services/chat_engine.py` | **Case 215** | `test_singular_vegetable_maps_to_chay` |
| **EG2** | `_is_booking_lookup_intent` chỉ khớp `what time|when`, thiếu `what date|what day`. | `ai-service/services/chat_engine.py` | **Case 216** | `test_what_date_is_my_booking_lookup` |
| **EH1** | Parser cộng tổng mọi số `N người` trong tin nhắn, gom cả vế giả định `nếu đi 6 người thì sao`. Đã tách `hypothetical_party_size` khỏi `party_count_msg` và trả lời sức chứa phù hợp (`Bàn 03`, 6 chỗ) kèm booking 2 người. | `ai-service/services/chat_engine.py` | **Case 217** | `test_hypothetical_party_size_does_not_add_to_booking_party_size` |
| **EH2** | Cùng root cause với EH1 (`2+8=10`). Tách vế giả định `8 người` để tạo booking 2 người + cảnh báo nhóm 8 người vượt tối đa 6 chỗ/bàn, gợi ý tách 2 bàn/ghép bàn hoặc hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Case 218** | `test_hypothetical_party_size_does_not_add_to_booking_party_size` |
| **EH3** | Cùng root cause với EH1 (`2+4=6`). Tách vế giả định `4 người` để tạo booking 2 người + trả lời có bàn 4 chỗ (`Bàn 01`, `Bàn 04`). | `ai-service/services/chat_engine.py` | **Case 219** | `test_hypothetical_party_size_does_not_add_to_booking_party_size` |
| **EI3** | `extra_policy_topics` thiếu từ khóa tiếng Anh `"parking"` khi nối policy sau booking. Đã bổ sung `"parking"` để nối câu đỗ xe bằng tiếng Anh đúng sự thật RAG. | `ai-service/services/chat_engine.py` | **Case 220** | `test_english_direct_booking_with_parking_replies_english_parking` |
| **EJ1** | Luồng `create_booking` 1 lượt không đính kèm `extra_menu_tool` khi khách hỏi thêm giá món. Đã truyền `extra_menu_tool` vào direct `create_booking`, trả thêm text giá món (`Phở Bò Đặc Biệt (75,000 VND)`) + thẻ món `dish_card`. | `ai-service/services/chat_engine.py` | **Case 221** | `test_direct_booking_with_dish_price_attaches_extra_menu_tool` |

### Số liệu kiểm chứng sau sửa
- **`py_compile`:** PASS (`chat_engine.py`, `eval_golden.py`, `test_chat_and_tools.py` — 0 lỗi cú pháp).
- **Mock `pytest`:** **344/344 PASS** (`332 baseline + 7 golden cases mới + 5 unit tests mới = 344`: 123 unit/integration + 221 golden mock).
- **Live eval (`BACKEND_MODE=real`, BE 8080):** **220/221 (99.5%)** (`214 + 7 = 221` kỳ vọng; case rớt duy nhất là **Case 71 `"quán ở đâu"`** do Groq rate-limit cooldown; **Cases 215–221 PASS 7/7**).
- **Booking resolution:** **96/96 (100.0%)** (`90 baseline + 6 mới: EG2, EH1, EH2, EH3, EI3, EJ1`).
- **Hallucination / Fabrication:** **0**.
- **Cleanup failures:** **0**.
- **DB cuối run (`SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'`):** **0**.

### Kết quả Re-test Live qua Widget (7/7 PASS)
1. **EF3:** `"are there any vegetable dishes"` → trả đúng tiếng Anh chưa có món chay + hotline `0979880454`, 0 thẻ món mặn. **PASS**.
2. **EG2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) → `"what date is my booking"` trả tiếng Anh `Date: 21/12/2026`. **PASS**.
3. **EH1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + trả lời nhóm 6 người vừa bàn đơn lớn nhất `6 chỗ (Bàn 03)`. **PASS**.
4. **EH2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + cảnh báo nhóm 8 người vượt tối đa `6 chỗ`, gợi ý tách 2 bàn/ghép bàn hoặc hotline `0979880454`. **PASS**.
5. **EH3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + trả lời nhóm 4 người có sẵn `Bàn 01`, `Bàn 04`. **PASS**.
6. **EI3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + nối `Parking: Free motorbike parking in front with security; car parking is 50m away with security.`. **PASS**.
7. **EJ1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + trả giá `Phở Bò Đặc Biệt (75,000 VND)` + thẻ món `Phở Bò Đặc Biệt`. **PASS**.
