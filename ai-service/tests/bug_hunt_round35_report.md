# Bug Hunt Round 35 Report (Test + Fix)

- **Branch**: `ai/huy/fix-chat-booking-slots`
- **Branch HEAD before test**: `67209cf` (`fix(ai): round 34 bug-hunt (6 fixes, cases 261-266)`)
- **origin/dev HEAD**: `4ce6fa2`
- **Warm-up**: `"quán ở đâu"` → `totalColdHits=1` (attempt 1 hit cold-start, attempt 2 entered live backend); `caseColdHits=0` during the 17 cases.

---

## Phần A — Test (17 case live widget trước khi sửa)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **FX1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có tương chấm đậu phộng không` | Tạo booking CONFIRMED (`Bàn 02`, 21/12 19:00, 2 khách) + trả `"Về dị ứng/đậu phộng: Theo mô tả thực đơn, Nem Lụi Nướng Sả có kèm tương chấm đậu phộng — nếu bạn bị dị ứng đậu phộng, vui lòng báo nhân viên hoặc liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi có `"tương chấm đậu phộng"`; xử lý đủ 2 ý |
| **FX2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have peanut sauce` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Allergen/Peanut info: According to our menu description, Nem Lụi Nướng Sả is served with peanut dipping sauce (tương chấm đậu phộng) — please let our staff know or contact our hotline at 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi có `"tương chấm đậu phộng"`; xử lý đủ 2 ý EN |
| **FX3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi chấm tương gì` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về nước chấm (`tương chấm đậu phộng`) | **FAIL** | `dipping_sauce_info` chưa bắt cụm `"chấm tương gì"` |
| **FY1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả chấm gì` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về nước chấm: Theo mô tả thực đơn, Bún Chả Hà Nội dùng kèm nước chấm truyền thống ạ."` | **PASS** | Ground truth DB: Bún Chả có `"nước chấm truyền thống"`; xử lý đủ 2 ý |
| **FY2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what dipping sauce does Nem Lui come with` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Dipping sauce: According to our menu description, Nem Lụi Nướng Sả is served with peanut dipping sauce (tương chấm đậu phộng) — ... hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi có `"tương chấm đậu phộng"`; xử lý đủ 2 ý EN |
| **FY3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có nước chấm không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về nước chấm | **FAIL** | `dipping_sauce_info` chưa bắt cụm `"có nước chấm không"` |
| **FY4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what sauce does Bun Cha come with` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Dipping sauce: According to our menu description, Bún Chả Hà Nội is served with traditional dipping sauce (nước chấm truyền thống)."` | **PASS** | Ground truth DB: Bún Chả có `"nước chấm truyền thống"`; xử lý đủ 2 ý EN |
| **FZ1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có rau thơm không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về rau thơm: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có rau thơm hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không ghi rõ rau thơm; xử lý đủ 2 ý |
| **FZ2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have herbs` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Herbs info: Sorry, our menu description currently does not specify whether this dish includes herbs... hotline 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không ghi rõ rau thơm; xử lý đủ 2 ý EN |
| **FZ3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có rau thơm không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về rau thơm: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có rau thơm hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi không ghi rõ rau thơm; xử lý đủ 2 ý |
| **GA1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there bicycle parking` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Bicycle parking: Sorry, our system currently does not have specific information about bicycle parking. Please contact our hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có thông tin xe đạp; xử lý đủ 2 ý EN |
| **GA2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ gửi xe đạp không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về chỗ để xe đạp: Dạ hiện tại hệ thống chưa có thông tin cụ thể về chỗ để xe đạp ạ. Bạn vui lòng liên hệ hotline 0979880454..."` | **PASS** | Ground truth RAG: không có thông tin xe đạp; không trả nhầm xe máy/ô tô |
| **GA3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have bike parking` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Bicycle parking: Sorry, our system currently does not have specific information about bicycle parking. Please contact our hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có thông tin xe đạp; xử lý đủ 2 ý EN |
| **GB1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I pay in cash` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về thanh toán tiền mặt | **FAIL** | Chưa có secondary topic `payment_cash` |
| **GB2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có nhận thanh toán chuyển khoản không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về thanh toán chuyển khoản | **FAIL** | Chưa có secondary topic `payment_transfer` |
| **GB3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có đá không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về đá trong đồ uống | **FAIL** | Chưa có secondary topic `ice_info` cho `"có đá không"` |
| **GB4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have ice` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về đá trong đồ uống | **FAIL** | Chưa có secondary topic `ice_info` cho `"have ice"` |

- **Tổng kết Phần A**: **11/17 PASS**, **6/17 FAIL** (`FX3, FY3, GB1, GB2, GB3, GB4`).
- **Danh sách bug tìm được**:
  - `FX3`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Nem Lụi chấm tương gì"` — phải trả đúng dữ liệu thật (`tương chấm đậu phộng` + lưu ý dị ứng/hotline `0979880454`).
  - `FY3`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Phở Bò có nước chấm không"` — phải báo rõ mô tả thực đơn chưa ghi rõ nước chấm + gợi ý hotline `0979880454`.
  - `GB1`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"can I pay in cash"` — phải báo rõ bằng tiếng Anh là hệ thống chưa có thông tin về thanh toán tiền mặt + gợi ý hotline `0979880454`.
  - `GB2`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có nhận thanh toán chuyển khoản không"` — phải báo rõ hệ thống chưa có thông tin về thanh toán chuyển khoản + gợi ý hotline `0979880454`.
  - `GB3`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Trà Mãng Cầu có đá không"` — phải báo rõ mô tả thực đơn chưa ghi rõ có đá hay không + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GB4`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"does Tra Mang Cau have ice"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về đá + gợi ý dặn nhân viên/hotline `0979880454`.
- **NEEDS_MUSE_DECISION**: Không có (0 case).

---

## Phần B — Fix & Kiểm chứng

### 1. Chi tiết sửa từng bug
- **File sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`.
- **FX3 & FY3** (Golden **Cases 267, 268**; unit test `test_dipping_sauce_nem_lui_and_pho_bo_after_booking`):
  - Root cause: danh sách từ khóa `dipping_sauce_info` chưa bao gồm `"chấm tương gì"`, `"có nước chấm không"`, `"nước chấm không"`, `"chấm nước gì"`.
  - Fix: mở rộng từ khóa `dipping_sauce_info` trong `chat_engine.py`.
- **GB1 & GB2** (Golden **Cases 269, 270**; unit test `test_payment_cash_and_transfer_unknown_after_booking`):
  - Root cause: mới chỉ có `payment_card`, chưa có secondary topic cho thanh toán tiền mặt (`payment_cash`) và chuyển khoản (`payment_transfer`).
  - Fix: thêm `payment_cash` (`"tiền mặt"`, `"pay in cash"`, `"cash payment"`...) và `payment_transfer` (`"chuyển khoản"`, `"bank transfer"`, `"vietqr"`...) song ngữ VI/EN, báo rõ hệ thống chưa có thông tin chi tiết + hotline `0979880454`.
- **GB3 & GB4** (Golden **Cases 271, 272**; unit test `test_ice_info_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic cho câu hỏi đá trong đồ uống (`"có đá không"`, `"have ice"`, `\bice\b`).
  - Fix: thêm `ice_info` song ngữ VI/EN (dùng `\bice\b` để không bắt nhầm `price`/`service`), báo rõ mô tả thực đơn chưa ghi rõ có đá hay không + gợi ý dặn nhân viên/hotline `0979880454`.

### 2. Số liệu kiểm chứng sau sửa
- `py_compile`: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **433/433 passed**, 0 failed (công thức: `424 baseline + 6 golden cases mới (267–272) + 3 unit test mới = 433`).
- **Live eval (`BACKEND_MODE=real`, 272 cases)**:
  - **Intent+Slots**: **271/272 (99.6%)** — duy nhất Case 71 (`quán ở đâu`) rớt do Groq cooldown; Cases 267–272 đều PASS.
  - **Booking resolution**: **147/147 (100.0%)** (baseline `141 + 6 = 147`).
  - **Bịa bàn / voucher (fabrication)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.
- **Re-test live qua widget (6/6 case FAIL vòng 35)**:
  - `FX3`: **PASS** (tạo booking CONFIRMED + `"Về nước chấm: ... tương chấm đậu phộng ... 0979880454"`).
  - `FY3`: **PASS** (tạo booking CONFIRMED + `"Về nước chấm: ... chưa ghi rõ nước chấm ... 0979880454"`).
  - `GB1`: **PASS** (tạo booking CONFIRMED EN + `"Payment methods: ... cash payment ... 0979880454"`).
  - `GB2`: **PASS** (tạo booking CONFIRMED + `"Về thanh toán chuyển khoản: ... chưa có thông tin ... 0979880454"`).
  - `GB3`: **PASS** (tạo booking CONFIRMED + `"Về đá trong đồ uống: ... chưa ghi rõ ... 0979880454"`).
  - `GB4`: **PASS** (tạo booking CONFIRMED EN + trả rõ chưa có thông tin về đá + hotline `0979880454`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
