# Bug Hunt Round 37 Report (Test + Fix)

- **Branch**: `ai/huy/fix-chat-booking-slots`
- **Branch HEAD before test**: `b8ffe17` (`fix(ai): round 36 bug-hunt (4 fixes, cases 273-276)`)
- **origin/dev HEAD**: `4ce6fa2`
- **Warm-up**: `"quán ở đâu"` → `totalColdHits=0` (attempts 1–3 empty while embedding loaded, attempt 4 entered live backend); `caseColdHits=0` during the 17 cases.

---

## Phần A — Test (17 case live widget trước khi sửa)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **GG1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có ớt không` | Tạo booking CONFIRMED (`Bàn 02`, 21/12 19:00, 2 khách) + trả `"Về thành phần ớt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có ớt hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu ớt; xử lý đủ 2 ý |
| **GG2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have chili` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Chili info: Sorry, our menu description currently does not specify whether this dish contains chili... hotline at 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu ớt; xử lý đủ 2 ý EN |
| **GG3** | `is there free wifi` | Trả `"Yes, Pho Co Restaurant provides free high-speed Wi-Fi throughout the restaurant (password: phoco2026)."` Không tạo booking, DB không thay đổi | **PASS** | Re-probe Case 173: trả đúng dữ liệu thật bằng EN, không flake |
| **GH1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vực ngoài trời không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn ngoài trời: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn ngoài trời tại Nhà hàng Phố Cổ ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu bàn ngoài trời; xử lý đủ 2 ý |
| **GH2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there outdoor seating` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Outdoor seating: Sorry, our system currently does not have specific information about outdoor seating... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu outdoor seating; xử lý đủ 2 ý EN |
| **GH3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có sân vườn không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về sân vườn | **FAIL** | `outdoor_seating` chưa bắt từ khóa `"sân vườn"` |
| **GI1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hành tây không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về hành tây | **FAIL** | `onion_info` chưa bắt cụm `"hành tây"` |
| **GI2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo contain spring onions` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Onion info: Sorry, our menu description currently does not specify whether this dish contains onions... hotline at 0979880454..."` | **PASS** | Ground truth DB: Phở Bò không có dữ liệu hành; xử lý đủ 2 ý EN |
| **GI3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có hành tây không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về hành tây | **FAIL** | `onion_info` chưa bắt cụm `"hành tây"` |
| **GJ1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn gần cửa sổ không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về bàn gần cửa sổ | **FAIL** | Chưa có secondary topic `window_table` |
| **GJ2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have window tables` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về window tables | **FAIL** | Chưa có secondary topic `window_table` |
| **GK1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có cho mang thú cưng vào không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thú cưng: Dạ hiện tại hệ thống chưa có thông tin quy định về việc mang thú cưng vào quán ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu thú cưng; xử lý đủ 2 ý |
| **GK2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I bring my dog` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Pet policy: Sorry, our system currently does not have specific information about bringing pets... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu thú cưng; xử lý đủ 2 ý EN |
| **GK3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, are pets allowed` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Pet policy: Sorry, our system currently does not have specific information about bringing pets... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu thú cưng; xử lý đủ 2 ý EN |
| **GL1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có ớt không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần ớt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có ớt hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Trà Mãng Cầu không có dữ liệu ớt; xử lý đủ 2 ý |
| **GL2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có wifi miễn phí không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về Wifi: Quán có Wifi miễn phí tốc độ cao (mật khẩu: phoco2026)."` | **PASS** | Ground truth RAG: wifi miễn phí `phoco2026`; xử lý đủ 2 ý |
| **GL3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is the wifi free` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Wi-Fi: Free high-speed Wi-Fi is available throughout the restaurant (password: phoco2026)."` | **PASS** | Ground truth RAG: wifi miễn phí `phoco2026`; xử lý đủ 2 ý EN |

- **Tổng kết Phần A**: **12/17 PASS**, **5/17 FAIL** (`GH3, GI1, GI3, GJ1, GJ2`).
- **Danh sách bug tìm được**:
  - `GH3`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có sân vườn không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về khu vực ngoài trời/sân vườn + gợi ý hotline `0979880454`.
  - `GI1`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Phở Bò có hành tây không"` — phải báo rõ mô tả thực đơn chưa ghi rõ có hành hay không + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GI3`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Nem Lụi có hành tây không"` — phải báo rõ mô tả thực đơn chưa ghi rõ có hành hay không + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GJ1`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có bàn gần cửa sổ không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về bàn gần cửa sổ + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GJ2`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"do you have window tables"` — phải báo rõ bằng tiếng Anh là hệ thống chưa có thông tin cụ thể về window tables + gợi ý dặn nhân viên/hotline `0979880454`.
- **NEEDS_MUSE_DECISION**: Không có (0 case).

---

## Phần B — Fix & Kiểm chứng

### 1. Chi tiết sửa từng bug
- **File sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`.
- **GH3** (Golden **Case 277**; unit test `test_garden_seating_unknown_after_booking`):
  - Root cause: `outdoor_seating` chưa có từ khóa `"sân vườn"`, `"san vuon"`, `"garden seating"`.
  - Fix: mở rộng từ khóa `outdoor_seating` trong `chat_engine.py`.
- **GI1 & GI3** (Golden **Cases 278, 279**; unit test `test_hanh_tay_onion_unknown_after_booking`):
  - Root cause: `onion_info` chưa có từ khóa `"hành tây"`, `"hanh tay"`, `"hành tím"`, `"hanh tim"`, `"scallion"`.
  - Fix: mở rộng từ khóa `onion_info` trong `chat_engine.py`.
- **GJ1 & GJ2** (Golden **Cases 280, 281**; unit test `test_window_table_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic `window_table` cho câu hỏi bàn gần cửa sổ trong tin đặt bàn 1 lượt.
  - Fix: thêm secondary topic `window_table` (`"gần cửa sổ"`, `"cửa sổ"`, `"window table"`, `"window tables"`, `"window seat"`...) song ngữ VI/EN trong luồng `create_booking`, báo rõ chưa có thông tin cụ thể + gợi ý dặn nhân viên/hotline `0979880454`.

### 2. Số liệu kiểm chứng sau sửa
- `py_compile`: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **447/447 passed**, 0 failed (công thức: `439 baseline + 5 golden cases mới (277–281) + 3 unit test mới = 447`).
- **Live eval (`BACKEND_MODE=real`, 281 cases)**:
  - **Intent+Slots**: **280/281 (99.6%)** — duy nhất Case 71 (`quán ở đâu`) rớt do Groq cooldown; Case 173 (`is there free wifi`) và Cases 277–281 đều PASS.
  - **Booking resolution**: **156/156 (100.0%)** (baseline `151 + 5 = 156`).
  - **Bịa bàn / voucher (fabrication)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.
- **Re-test live qua widget (5/5 case FAIL vòng 37)**:
  - `GH3`: **PASS** (tạo booking CONFIRMED + `"Về bàn ngoài trời: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GI1`: **PASS** (tạo booking CONFIRMED + `"Về thành phần hành: ... chưa ghi rõ ... 0979880454"`).
  - `GI3`: **PASS** (tạo booking CONFIRMED + `"Về thành phần hành: ... chưa ghi rõ ... 0979880454"`).
  - `GJ1`: **PASS** (tạo booking CONFIRMED + `"Về bàn gần cửa sổ: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GJ2`: **PASS** (tạo booking CONFIRMED EN + `"Window tables: ... does not have specific information about window tables ... 0979880454"`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
