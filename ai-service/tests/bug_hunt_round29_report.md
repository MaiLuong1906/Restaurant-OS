# Báo Cáo Săn Bug Vòng 29 (Test + Fix) — AI Chat Widget Live

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head nhánh lúc chạy test (Phase A):** `8a1f420` (commit fix vòng 28)
- **Head `origin/dev` lúc chạy:** `342dc0a`
- **Môi trường:** BE 8080 (`restaurant-os-backend`), `ai-service:8000` (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), PostgreSQL `restaurant-os-pgvector`, Playwright `/tmp/pw-runner` + system Chrome.
- **Warm-up trước Phase A (`"quán ở đâu"`):** lần 1 chạm cold-start (`AI trực tuyến tạm bận`), lần 2 vào live backend thành công (`totalColdHits=1`). Trong toàn bộ 17 case Phase A: **0 lần chạm cold-start**.
- **Kiểm tra dữ liệu thật trước khi chấm `EW3`:** `grep` trong `ai-service/data/policy_faq.md` xác nhận **không có** mục phòng VIP/bàn VIP (chỉ có không gian riêng và bàn dài ghép nối cho đoàn 10–50 người).

---

## Phần A — Kết Quả Test 17 Case Qua Widget Live (Trước Fix)

**Tổng kết Phase A:** **13/17 PASS**, **4/17 FAIL** (`EW1, EW2, EW3, EX2`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **EU1** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `when did I make a booking` | L1 tạo `Bàn 02` (`CONFIRMED`, 2 người); L2 trả chi tiết booking bằng tiếng Anh (`Date: 21/12/2026`). Đã hủy + xóa DB. | PASS | Khái quát EP2 OK. |
| **EU2** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `when did I make the reservation` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 trả chi tiết booking bằng tiếng Anh (`Date: 21/12/2026`). Đã hủy + xóa DB. | PASS | Khái quát EP2 OK. |
| **EU3** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `tôi đặt bàn lúc nào` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 trả đúng ngày `21/12/2026` (`19:00`, `Bàn 02`, mã đặt bàn). Đã hủy + xóa DB. | PASS | Đúng ngày `21/12/2026`. |
| **EU4** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → L2: `what is my booking date` | L1 tạo `Bàn 02` (`CONFIRMED`); L2 trả chi tiết booking bằng tiếng Anh (`Date: 21/12/2026`). Đã hủy + xóa DB. | PASS | Đúng. |
| **EV1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if there are 6 of us` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả lời nhóm 6 người vừa `Bàn 03 (6 guests)`. Đã hủy + xóa DB. | PASS | Khái quát EQ1 OK. |
| **EV2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what if we are 4 people` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả lời nhóm 4 người vừa bàn 4 chỗ (`Bàn 01`, `Bàn 04`). Đã hủy + xóa DB. | PASS | Đúng. |
| **EV3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, nếu đi 7 người thì sao` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + cảnh báo nhóm 7 người vượt tối đa `6 chỗ`, gợi ý tách 2 bàn/ghép bàn + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Đúng. |
| **EW1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vực riêng cho đoàn không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót thông tin khu vực/không gian riêng cho đoàn. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics["private_room"]` thiếu cụm `"khu vực riêng"` / `"khu riêng"`. |
| **EW2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a separate area for groups` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót thông tin không gian riêng cho đoàn. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics["private_room"]` thiếu `"separate area"` / `"separate room"` / `"private area"`. |
| **EW3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng VIP không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng trả `"Về phòng riêng: Nhà hàng Phố Cổ có không gian riêng..."` thay vì nói rõ chưa có thông tin về phòng VIP. Đã hủy + xóa DB. | **FAIL** | `"phòng vip"` bị gộp nhầm vào topic `"private_room"` thay vì topic riêng `"vip_room"` báo chưa có thông tin + hotline `0979880454`. |
| **EX1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is the least expensive dish` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả `Cà Phê Muối Xứ Huế (35,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Khái quát ES2 OK. |
| **EX2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món nào mắc nhất` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót món đắt nhất (`Phở Bò Đặc Biệt`, `75,000 VND`). Đã hủy + xóa DB. | **FAIL** | `is_menu_superlative_in_booking` và `sup_mode` thiếu từ miền Nam `"mắc nhất"` / `"mac nhat"`. |
| **EX3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Cà Phê Muối giá bao nhiêu` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả `Cà Phê Muối Xứ Huế (35,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Đúng. |
| **EX4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is the priciest dish` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả `Phở Bò Đặc Biệt (75,000 VND)` + thẻ món. Đã hủy + xóa DB. | PASS | Khái quát ES3 OK. |
| **EY1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I bring my cat` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có thông tin thú cưng + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát ET1 OK. |
| **EY2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có cho mang mèo vào không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin thú cưng + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Đúng. |
| **EY3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, are dogs allowed` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có thông tin thú cưng + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát ET1 OK. |

### Danh sách 4 bug tìm được ở Phase A
1. **EW1:** `"..., quán có khu vực riêng cho đoàn không"` bỏ sót thông tin không gian riêng cho đoàn `10–50` người + hotline `0979880454`.
2. **EW2:** `"..., do you have a separate area for groups"` bỏ sót thông tin không gian riêng cho đoàn `10–50` người + hotline `0979880454` bằng tiếng Anh.
3. **EW3:** `"..., quán có phòng VIP không"` gộp nhầm `"phòng VIP"` vào `"private_room"` nên trả có không gian riêng thay vì nói rõ hệ thống chưa có thông tin về phòng VIP + gợi ý hotline `0979880454`.
4. **EX2:** `"..., món nào mắc nhất"` bỏ sót món đắt nhất (`Phở Bò Đặc Biệt`, `75,000 VND`).

---

## Phần B — Sửa Bug & Kiểm Chứng Sau Sửa

### Chi tiết 4 bug đã sửa (0 `NEEDS_MUSE_DECISION`)

| Bug | Root Cause | File sửa | Golden Case mới | Unit Test mới |
| :--- | :--- | :--- | :--- | :--- |
| **EW1** | `extra_policy_topics["private_room"]` thiếu `"khu vực riêng"` / `"khu vuc rieng"` / `"khu riêng"`. | `ai-service/services/chat_engine.py` | **Case 233** | `test_vn_khu_vuc_rieng_maps_to_private_room` |
| **EW2** | `extra_policy_topics["private_room"]` thiếu `"separate area"` / `"separate room"` / `"private area"`. | `ai-service/services/chat_engine.py` | **Case 234** | `test_en_separate_area_maps_to_private_room` |
| **EW3** | `"phòng vip"`/`"phong vip"` bị gom vào `"private_room"`. Đã tách thành topic riêng `"vip_room"` báo rõ hệ thống chưa có thông tin về phòng VIP và gợi ý hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Case 235** | `test_vn_phong_vip_replies_no_info_and_hotline` |
| **EX2** | `is_menu_superlative_in_booking` và `sup_mode` thiếu từ đồng nghĩa miền Nam `"mắc nhất"` / `"mac nhat"`. | `ai-service/services/chat_engine.py` | **Case 236** | `test_vn_mon_nao_mac_nhat_maps_to_most_expensive` |

### Số liệu kiểm chứng sau sửa
- **`py_compile`:** PASS (`chat_engine.py`, `eval_golden.py`, `test_chat_and_tools.py` — 0 lỗi cú pháp).
- **Mock `pytest`:** **373/373 PASS** (`365 baseline + 4 golden cases mới + 4 unit tests mới = 373`).
- **Live eval (`BACKEND_MODE=real`, BE 8080):** **235/236 (99.6%)** (`232 + 4 = 236` kỳ vọng; case rớt duy nhất là **Case 71 `"quán ở đâu"`** do Groq rate-limit cooldown; **Cases 233–236 PASS 4/4**).
- **Booking resolution:** **111/111 (100.0%)** (`107 baseline + 4 mới: EW1, EW2, EW3, EX2`).
- **Hallucination / Fabrication:** **0**.
- **Cleanup failures:** **0**.
- **DB cuối run (`SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'`):** **0**.
- **Dừng tiến trình dev & kiểm tra cổng:** Đã dừng `ai-service:8000` và `FE:3001`, kiểm tra `lsof -i :8000 -i :3001` trống hoàn toàn trước khi kết thúc run.

### Kết quả Re-test Live qua Widget (4/4 PASS)
1. **EW1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về phòng riêng: Nhà hàng Phố Cổ có không gian riêng và hỗ trợ ghép bàn dài cho đoàn 10–50 người — bạn vui lòng liên hệ hotline 0979880454..."`. **PASS**.
2. **EW2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Private room: Pho Co Restaurant offers private space and long tables for large groups of 10–50 guests — please contact our hotline at 0979880454 for arrangement!"`. **PASS**.
3. **EW3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về phòng VIP: Dạ hiện tại hệ thống chưa có thông tin về phòng VIP tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline 0979880454 để nhân viên tư vấn và xác nhận giúp nhé!"`. **PASS**.
4. **EX2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Món đắt nhất tại quán là Phở Bò Đặc Biệt (75,000 VND) ạ."` + thẻ món `Phở Bò Đặc Biệt`. **PASS**.
