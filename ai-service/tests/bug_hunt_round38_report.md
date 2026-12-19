# Bug Hunt Round 38 Report (Test + Fix)

- **Branch**: `ai/huy/fix-chat-booking-slots`
- **Branch HEAD before test**: `9c63a8c` (`fix(ai): round 37 bug-hunt (5 fixes, cases 277-281)`)
- **origin/dev HEAD**: `4ce6fa2`
- **Warm-up**: `"quán ở đâu"` → `totalColdHits=0` (attempts 1–2 empty while embedding loaded, attempt 3 entered live backend); `caseColdHits=0` during the 17 cases.

---

## Phần A — Test (17 case live widget trước khi sửa)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **GM1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vườn không` | Tạo booking CONFIRMED (`Bàn 02`, 21/12 19:00, 2 khách), **bỏ sót hoàn toàn** câu trả lời về khu vườn | **FAIL** | `outdoor_seating` chưa bắt cụm `"khu vườn"` |
| **GM2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have garden seating` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Outdoor seating: Sorry, our system currently does not have specific information about outdoor seating. Please contact our hotline at 0979880454 for confirmation!"` | **PASS** | Ground truth RAG: không có dữ liệu garden seating; xử lý đủ 2 ý EN |
| **GM3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ ngồi ngoài vườn không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về chỗ ngồi ngoài vườn | **FAIL** | `outdoor_seating` chưa bắt cụm `"ngoài vườn"` |
| **GN1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có hành tây không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu hành; xử lý đủ 2 ý |
| **GN2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha contain scallions` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Onion info: Sorry, our menu description currently does not specify whether this dish contains onions... hotline at 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu hành; xử lý đủ 2 ý EN |
| **GN3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hành tím không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Phở Bò không có dữ liệu hành; xử lý đủ 2 ý |
| **GN4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have shallots` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về shallots | **FAIL** | `onion_info` chưa bắt từ khóa `"shallot"` / `"shallots"` |
| **GN5** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có hành tím không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi không có dữ liệu hành; xử lý đủ 2 ý |
| **GN6** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui contain scallions` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Onion info: Sorry, our menu description currently does not specify whether this dish contains onions... hotline at 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi không có dữ liệu hành; xử lý đủ 2 ý EN |
| **GO1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn ngồi cạnh cửa sổ không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn gần cửa sổ: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn gần cửa sổ tại Nhà hàng Phố Cổ ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu bàn cửa sổ; xử lý đủ 2 ý |
| **GO2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have window seats` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Window tables: Sorry, our system currently does not have specific information about window tables... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu window seats; xử lý đủ 2 ý EN |
| **GO3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn view cửa sổ không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn gần cửa sổ: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn gần cửa sổ tại Nhà hàng Phố Cổ ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu bàn view cửa sổ; xử lý đủ 2 ý |
| **GP1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn yên tĩnh không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về bàn yên tĩnh | **FAIL** | Chưa có secondary topic `quiet_table` |
| **GP2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have quiet tables` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về quiet tables | **FAIL** | Chưa có secondary topic `quiet_table` |
| **GP3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho trẻ em không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về bàn cho trẻ em | **FAIL** | Chưa có secondary topic `kids_seating` |
| **GP4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have kids tables` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về kids tables | **FAIL** | Chưa có secondary topic `kids_seating` |
| **GP5** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có ghế trẻ em không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về ghế trẻ em | **FAIL** | Chưa có secondary topic `kids_seating` |

- **Tổng kết Phần A**: **9/17 PASS**, **8/17 FAIL** (`GM1, GM3, GN4, GP1, GP2, GP3, GP4, GP5`).
- **Danh sách bug tìm được**:
  - `GM1`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có khu vườn không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về khu vực ngoài trời/khu vườn + gợi ý hotline `0979880454`.
  - `GM3`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có chỗ ngồi ngoài vườn không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về khu vực ngoài trời/ngoài vườn + gợi ý hotline `0979880454`.
  - `GN4`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"does Pho Bo have shallots"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về hành/shallots + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GP1`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có bàn yên tĩnh không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về bàn yên tĩnh + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GP2`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"do you have quiet tables"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về quiet tables + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GP3`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có bàn cho trẻ em không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về bàn/ghế trẻ em + gợi ý hotline `0979880454`.
  - `GP4`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"do you have kids tables"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về kids tables + gợi ý hotline `0979880454`.
  - `GP5`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có ghế trẻ em không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về bàn/ghế trẻ em + gợi ý hotline `0979880454`.
- **NEEDS_MUSE_DECISION**: Không có (0 case).

---

## Phần B — Fix & Kiểm chứng

### 1. Chi tiết sửa từng bug
- **File sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`.
- **GM1 & GM3** (Golden **Cases 282, 283**; unit test `test_khu_vuon_and_ngoai_vuon_unknown_after_booking`):
  - Root cause: `outdoor_seating` chưa có từ khóa `"khu vườn"`, `"ngoài vườn"`, `"garden area"`.
  - Fix: mở rộng từ khóa `outdoor_seating` trong `chat_engine.py`.
- **GN4** (Golden **Case 284**; unit test `test_shallots_onion_unknown_after_booking`):
  - Root cause: `onion_info` chưa có từ khóa `"shallot"`.
  - Fix: mở rộng từ khóa `onion_info` với `"shallot"` trong `chat_engine.py`.
- **GP1 & GP2** (Golden **Cases 285, 286**; unit test `test_quiet_table_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic `quiet_table` cho câu hỏi bàn yên tĩnh trong tin đặt bàn 1 lượt.
  - Fix: thêm `quiet_table` (`"yên tĩnh"`, `"quiet table"`, `"quiet tables"`, `"quiet area"`...) song ngữ VI/EN trong luồng `create_booking`, báo rõ chưa có thông tin cụ thể + gợi ý dặn nhân viên/hotline `0979880454`.
- **GP3, GP4 & GP5** (Golden **Cases 287, 288, 289**; unit test `test_kids_seating_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic `kids_seating` cho câu hỏi bàn/ghế trẻ em trong tin đặt bàn 1 lượt.
  - Fix: thêm `kids_seating` (`"trẻ em"`, `"ghế em bé"`, `"kids table"`, `"high chair"`, `"baby chair"`...) song ngữ VI/EN trong luồng `create_booking`, báo rõ chưa có thông tin cụ thể + gợi ý hotline `0979880454`.

### 2. Số liệu kiểm chứng sau sửa
- `py_compile`: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **459/459 passed**, 0 failed (công thức: `447 baseline + 8 golden cases mới (282–289) + 4 unit test mới = 459`).
- **Live eval (`BACKEND_MODE=real`, 289 cases)**:
  - **Intent+Slots**: **288/289 (99.7%)** — duy nhất Case 71 (`quán ở đâu`) rớt do Groq cooldown; Cases 282–289 đều PASS.
  - **Booking resolution**: **164/164 (100.0%)** (công thức: `156 baseline + 8 golden case booking mới = 164`).
  - **Bịa bàn / voucher (fabrication)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.
- **Re-test live qua widget (8/8 case FAIL vòng 38)**:
  - `GM1`: **PASS** (tạo booking CONFIRMED + `"Về bàn ngoài trời: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GM3`: **PASS** (tạo booking CONFIRMED + `"Về bàn ngoài trời: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GN4`: **PASS** (tạo booking CONFIRMED EN + `"Onion info: ... does not specify whether this dish contains onions ... 0979880454"`).
  - `GP1`: **PASS** (tạo booking CONFIRMED + `"Về bàn yên tĩnh: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GP2`: **PASS** (tạo booking CONFIRMED EN + `"Quiet tables: ... does not have specific information about quiet tables ... 0979880454"`).
  - `GP3`: **PASS** (tạo booking CONFIRMED + `"Về bàn/ghế trẻ em: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GP4`: **PASS** (tạo booking CONFIRMED EN + `"Kids tables/chairs: ... does not have specific information about kids tables or baby chairs ... 0979880454"`).
  - `GP5`: **PASS** (tạo booking CONFIRMED + `"Về bàn/ghế trẻ em: ... chưa có thông tin cụ thể ... 0979880454"`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
