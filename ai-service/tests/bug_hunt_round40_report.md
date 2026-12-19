# Bug Hunt Round 40 Report (Test + Fix)

- **Branch**: `ai/huy/fix-chat-booking-slots`
- **Branch HEAD before test**: `7bc6aa9` (`fix(ai): round 39 bug-hunt (9 fixes, cases 290-298)`)
- **origin/dev HEAD**: `4ce6fa2`
- **Warm-up**: `"quán ở đâu"` → `totalColdHits=0` (attempts 1–2 empty while embedding loaded, attempt 3 entered live backend); `caseColdHits=0` during the 17 cases.

---

## Phần A — Test (17 case live widget trước khi sửa)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **GW1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ ngồi trong vườn không` | Tạo booking CONFIRMED (`Bàn 02`, 21/12 19:00, 2 khách) + trả rõ chưa có thông tin chi tiết về khu vực chỗ ngồi trong vườn/ngoài trời + hotline `0979880454` | **PASS** | Ground truth RAG: không có dữ liệu vườn; xử lý đủ 2 ý |
| **GW2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there seating in the garden` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Outdoor seating: Sorry, our system currently does not have specific information about outdoor seating. Please contact our hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu garden seating; xử lý đủ 2 ý EN |
| **GW3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vực vườn không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn ngoài trời: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn ngoài trời tại Nhà hàng Phố Cổ ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu khu vực vườn; xử lý đủ 2 ý |
| **GX1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hành phi không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Phở Bò không có dữ liệu hành phi; xử lý đủ 2 ý |
| **GX2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have fried onions` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Onion info: Sorry, our menu description currently does not specify whether this dish contains onions... hotline at 0979880454..."` | **PASS** | Ground truth DB: Phở Bò không có dữ liệu fried onions; xử lý đủ 2 ý EN |
| **GX3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có hành phi không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi không có dữ liệu hành phi; xử lý đủ 2 ý |
| **GY1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn bar không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn quầy bar: Dạ hiện tại hệ thống chưa có thông tin cụ thể về bàn quầy bar tại Nhà hàng Phố Cổ ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu bàn bar; xử lý đủ 2 ý |
| **GY2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have bar tables` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Bar seating: Sorry, our system currently does not have specific information about bar seating... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu bar tables; xử lý đủ 2 ý EN |
| **GZ1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có lối đi xe lăn không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn cho người khuyết tật/xe lăn: Dạ hiện tại hệ thống chưa có thông tin cụ thể... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu xe lăn; xử lý đủ 2 ý |
| **GZ2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is the restaurant wheelchair accessible` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Wheelchair accessibility: Sorry, our system currently does not have specific information about wheelchair accessible tables... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu wheelchair; xử lý đủ 2 ý EN |
| **HA1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có tỏi không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần tỏi: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có tỏi hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu tỏi; xử lý đủ 2 ý |
| **HA2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have garlic` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Garlic info: Sorry, our menu description currently does not specify whether this dish contains garlic... hotline at 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu garlic; xử lý đủ 2 ý EN |
| **HA3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có tỏi không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần tỏi: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có tỏi hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Trà Mãng Cầu không có dữ liệu tỏi; xử lý đủ 2 ý |
| **HA4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have garlic` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Garlic info: Sorry, our menu description currently does not specify whether this dish contains garlic... hotline at 0979880454..."` | **PASS** | Ground truth DB: Trà Mãng Cầu không có dữ liệu garlic; xử lý đủ 2 ý EN |
| **HB1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có gừng không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về gừng | **FAIL** | Chưa có secondary topic `ginger_info` |
| **HB2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have ginger` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về ginger | **FAIL** | Chưa có secondary topic `ginger_info` |
| **HB3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có gừng không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về gừng | **FAIL** | Chưa có secondary topic `ginger_info` |

- **Tổng kết Phần A**: **14/17 PASS**, **3/17 FAIL** (`HB1, HB2, HB3`).
- **Danh sách bug tìm được**:
  - `HB1`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Phở Bò có gừng không"` — phải báo rõ mô tả thực đơn chưa ghi rõ có gừng hay không + gợi ý dặn nhân viên/hotline `0979880454`.
  - `HB2`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"does Pho Bo have ginger"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về ginger + gợi ý dặn nhân viên/hotline `0979880454`.
  - `HB3`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Bún Chả có gừng không"` — phải báo rõ mô tả thực đơn chưa ghi rõ có gừng hay không + gợi ý dặn nhân viên/hotline `0979880454`.
- **NEEDS_MUSE_DECISION**: Không có (0 case).

---

## Phần B — Fix & Kiểm chứng

### 1. Chi tiết sửa từng bug
- **File sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`.
- **HB1, HB2 & HB3** (Golden **Cases 299, 300, 301**; unit test `test_ginger_info_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic `ginger_info` cho câu hỏi thành phần gừng trong tin đặt bàn 1 lượt.
  - Fix: thêm `ginger_info` (`"gừng"`, `"co gung khong"`, `"chua gung"`, `\bginger\b`) song ngữ VI/EN trong luồng `create_booking`, báo rõ mô tả thực đơn chưa ghi rõ có gừng hay không + gợi ý dặn nhân viên/hotline `0979880454`.

### 2. Số liệu kiểm chứng sau sửa
- `py_compile`: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **477/477 passed**, 0 failed (công thức: `473 baseline + 3 golden cases mới (299–301) + 1 unit test mới = 477`).
- **Live eval (`BACKEND_MODE=real`, 301 cases)**:
  - **Intent+Slots**: **299/301 (99.3%)** — 2 case rớt:
    1. **Case 71** (`quán ở đâu`): Groq cooldown.
    2. **Case 173** (`is there free wifi`, `tool=None`): flake rate-limit/wording Groq đúng lúc xoay key slot `3/5` (không chạm logic wifi/RAG ở vòng 40; PASS trong mock pytest 477/477 và live eval vòng 37; ghi nhận minh bạch, không chạy vòng fix thứ 2 theo quy tắc §2).
    - **Cases 299–301**: đều PASS.
  - **Booking resolution**: **176/176 (100.0%)** (công thức: `173 baseline + 3 golden case booking mới = 176`).
  - **Bịa bàn / voucher (fabrication)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.
- **Re-test live qua widget (3/3 case FAIL vòng 40)**:
  - `HB1`: **PASS** (tạo booking CONFIRMED + `"Về thành phần gừng: ... chưa ghi rõ ... 0979880454"`).
  - `HB2`: **PASS** (tạo booking CONFIRMED EN + trả rõ chưa có thông tin về gừng + hotline `0979880454`).
  - `HB3`: **PASS** (tạo booking CONFIRMED + `"Về thành phần gừng: ... chưa ghi rõ ... 0979880454"`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
