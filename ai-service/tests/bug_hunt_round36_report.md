# Bug Hunt Round 36 Report (Test + Fix)

- **Branch**: `ai/huy/fix-chat-booking-slots`
- **Branch HEAD before test**: `bc8818a` (`fix(ai): round 35 bug-hunt (6 fixes, cases 267-272)`)
- **origin/dev HEAD**: `4ce6fa2`
- **Warm-up**: `"quán ở đâu"` → `totalColdHits=0` (attempt 1–2 empty while embedding loaded, attempt 3 entered live backend); `caseColdHits=0` during the 17 cases.

---

## Phần A — Test (17 case live widget trước khi sửa)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **GC1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi chấm nước gì` | Tạo booking CONFIRMED (`Bàn 02`, 21/12 19:00, 2 khách) + trả `"Về nước chấm: Theo mô tả thực đơn, Nem Lụi Nướng Sả chấm với tương chấm đậu phộng — nếu bạn bị dị ứng đậu phộng, vui lòng báo nhân viên hoặc liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi có `"tương chấm đậu phộng"`; xử lý đủ 2 ý |
| **GC2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha come with dipping sauce` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Dipping sauce: According to our menu description, Bún Chả Hà Nội is served with traditional dipping sauce (nước chấm truyền thống)."` | **PASS** | Ground truth DB: Bún Chả có `"nước chấm truyền thống"`; xử lý đủ 2 ý EN |
| **GC3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có nước chấm không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về nước chấm: Theo mô tả thực đơn, Bún Chả Hà Nội dùng kèm nước chấm truyền thống ạ."` | **PASS** | Ground truth DB: Bún Chả có `"nước chấm truyền thống"`; xử lý đủ 2 ý |
| **GC4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo come with dipping sauce` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Dipping sauce: Sorry, our menu description currently does not specify the dipping sauce for this dish. Please contact our hotline at 0979880454 for confirmation!"` | **PASS** | Ground truth DB: Phở Bò không có dữ liệu nước chấm; xử lý đủ 2 ý EN |
| **GD1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có nhận thanh toán bằng tiền mặt không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thanh toán tiền mặt: Dạ hiện tại hệ thống chưa có thông tin chi tiết về phương thức thanh toán tiền mặt tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu thanh toán tiền mặt; xử lý đủ 2 ý |
| **GD2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I pay by bank transfer` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Payment methods: Sorry, our system currently does not have details about bank transfer payment. Please contact our hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu chuyển khoản; xử lý đủ 2 ý EN |
| **GD3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có nhận VietQR không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thanh toán chuyển khoản: Dạ hiện tại hệ thống chưa có thông tin chi tiết về phương thức thanh toán chuyển khoản tại Nhà hàng Phố Cổ ạ. Bạn vui lòng liên hệ hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu VietQR; xử lý đủ 2 ý |
| **GD4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you accept VietQR` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Payment methods: Sorry, our system currently does not have details about bank transfer payment. Please contact our hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu VietQR; xử lý đủ 2 ý EN |
| **GD5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I pay with cash` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Payment methods: Sorry, our system currently does not have details about cash payment. Please contact our hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu thanh toán tiền mặt; xử lý đủ 2 ý EN |
| **GE1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Cà Phê Muối có đá không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về đá trong đồ uống: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có đá hay không ạ. Bạn vui lòng dặn nhân viên hoặc liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Cà Phê Muối không có dữ liệu đá; xử lý đủ 2 ý |
| **GE2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Ca Phe Muoi have ice` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Ice info: Sorry, our menu description currently does not specify whether this drink is served with ice... hotline 0979880454..."` | **PASS** | Ground truth DB: Cà Phê Muối không có dữ liệu đá; xử lý đủ 2 ý EN |
| **GE3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có đá không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về đá trong đồ uống: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có đá hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu đá; xử lý đủ 2 ý |
| **GE4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have ice` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Ice info: Sorry, our menu description currently does not specify whether this drink is served with ice... hotline 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu đá; xử lý đủ 2 ý EN |
| **GF1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có ớt không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về ớt | **FAIL** | Chưa có secondary topic `chili_info` cho `"có ớt không"` |
| **GF2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have chili` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về chili | **FAIL** | Chưa có secondary topic `chili_info` cho `"chili"` |
| **GF3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn ngoài trời không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về bàn ngoài trời | **FAIL** | Chưa có secondary topic `outdoor_seating` cho `"bàn ngoài trời"` |
| **GF4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have outdoor seating` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về outdoor seating | **FAIL** | Chưa có secondary topic `outdoor_seating` cho `"outdoor seating"` |

- **Tổng kết Phần A**: **13/17 PASS**, **4/17 FAIL** (`GF1, GF2, GF3, GF4`).
- **Danh sách bug tìm được**:
  - `GF1`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Phở Bò có ớt không"` — phải báo rõ mô tả thực đơn chưa ghi rõ món có ớt hay không + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GF2`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"does Pho Bo have chili"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về ớt + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GF3`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có bàn ngoài trời không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về bàn ngoài trời + gợi ý hotline `0979880454`.
  - `GF4`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"do you have outdoor seating"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về outdoor seating + gợi ý hotline `0979880454`.
- **NEEDS_MUSE_DECISION**: Không có (0 case).

---

## Phần B — Fix & Kiểm chứng

### 1. Chi tiết sửa từng bug
- **File sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`.
- **GF1 & GF2** (Golden **Cases 273, 274**; unit test `test_chili_info_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic cho câu hỏi thành phần ớt (`"có ớt không"`, `"chili"`).
  - Fix: thêm secondary topic `chili_info` (song ngữ VI/EN, dùng `"có ớt không"`, `"co ot khong"`, `"ớt không"`, `"chứa ớt"` và `\bchill?i(?:es)?\b` để không bắt nhầm `"ngọt"`/`"một"`), trả rõ mô tả thực đơn chưa ghi rõ có ớt hay không + gợi ý dặn nhân viên/hotline `0979880454`.
- **GF3 & GF4** (Golden **Cases 275, 276**; unit test `test_outdoor_seating_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic cho câu hỏi khu vực bàn ngoài trời (`"bàn ngoài trời"`, `"outdoor seating"`).
  - Fix: thêm secondary topic `outdoor_seating` (song ngữ VI/EN) trong luồng `create_booking`, trả rõ hệ thống chưa có thông tin cụ thể về bàn ngoài trời + gợi ý hotline `0979880454`.

### 2. Số liệu kiểm chứng sau sửa
- `py_compile`: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **439/439 passed**, 0 failed (công thức: `433 baseline + 4 golden cases mới (273–276) + 2 unit test mới = 439`).
- **Live eval (`BACKEND_MODE=real`, 276 cases)**:
  - **Intent+Slots**: **274/276 (99.3%)** — 2 case rớt:
    1. **Case 71** (`quán ở đâu`): Groq cooldown (lỗi hạ tầng quen thuộc).
    2. **Case 173** (`is there free wifi`, `tool=None`): flake rate-limit/wording Groq xảy ra đúng lúc xoay key slot `1/5 -> 2/5` (vòng 36 không chạm vào logic wifi/RAG, Case 173 PASS trong mock pytest 439/439; ghi nhận minh bạch và không tự sửa vòng 2 theo quy tắc §2).
    - **Cases 273–276**: đều PASS.
  - **Booking resolution**: **151/151 (100.0%)** (baseline `147 + 4 = 151`).
  - **Bịa bàn / voucher (fabrication)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.
- **Re-test live qua widget (4/4 case FAIL vòng 36)**:
  - `GF1`: **PASS** (tạo booking CONFIRMED + `"Về thành phần ớt: ... chưa ghi rõ ... 0979880454"`).
  - `GF2`: **PASS** (tạo booking CONFIRMED EN + `"Chili info: ... does not specify whether this dish contains chili ... 0979880454"`).
  - `GF3`: **PASS** (tạo booking CONFIRMED + `"Về bàn ngoài trời: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GF4`: **PASS** (tạo booking CONFIRMED EN + `"Outdoor seating: ... does not have specific information about outdoor seating ... 0979880454"`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
