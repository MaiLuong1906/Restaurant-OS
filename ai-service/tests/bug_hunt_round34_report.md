# Bug Hunt Round 34 Report (Test + Fix)

- **Branch**: `ai/huy/fix-chat-booking-slots`
- **Branch HEAD before test**: `c684387` (`fix(ai): round 33 bug-hunt (6 fixes, cases 255-260)`)
- **origin/dev HEAD**: `4ce6fa2`
- **Warm-up**: `"quán ở đâu"` → `totalColdHits=1` (attempt 1 hit cold-start, attempt 2 entered live backend); `caseColdHits=0` during the 17 cases.

---

## Phần A — Test (17 case live widget trước khi sửa)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **FS1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Ca Phe Muoi sweet` | Tạo booking CONFIRMED (`Bàn 02`, 21/12 19:00, 2 khách) bằng tiếng Anh + trả `"Sweetness: Sorry, our menu data currently does not specify the sweetness level for this item. Please contact our hotline at 0979880454 for confirmation!"` | **PASS** | Ground truth DB: Cà Phê Muối không có dữ liệu độ ngọt; xử lý đủ 2 ý EN |
| **FS2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có ngọt không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về độ ngọt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin chi tiết về độ ngọt của món này ạ. Bạn vui lòng liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi không có dữ liệu độ ngọt; xử lý đủ 2 ý |
| **FS3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có ngọt không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về độ ngọt: Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin chi tiết về độ ngọt của món này ạ. Bạn vui lòng liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Phở Bò không có dữ liệu độ ngọt; xử lý đủ 2 ý |
| **FT1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có tương đậu phộng không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về tương đậu phộng | **FAIL** | `peanut_info` chưa bắt cụm `"tương đậu phộng"` |
| **FT2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui come with peanut sauce` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về peanut sauce | **FAIL** | `peanut_info` chưa bắt cụm `"peanut sauce"` / `"come with peanut"` |
| **FT3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi chấm gì` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về nước chấm (`tương chấm đậu phộng`) | **FAIL** | Chưa có secondary topic `dipping_sauce_info` cho `"chấm gì"` |
| **FU1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có hành không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ. Bạn vui lòng dặn nhân viên khi đến hoặc liên hệ hotline 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu hành; xử lý đủ 2 ý |
| **FU2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha contain onions` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Onion info: Sorry, our menu description currently does not specify whether this dish contains onions. Please let our staff know or contact our hotline at 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu hành; xử lý đủ 2 ý EN |
| **FU3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có hành không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi không có dữ liệu hành; xử lý đủ 2 ý |
| **FV1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is your address` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Address: Pho Co Restaurant is located at 12 Hang Be, Hoan Kiem, Hanoi."` | **PASS** | Xử lý đủ 2 ý bằng tiếng Anh |
| **FV2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán ở địa chỉ nào` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về địa chỉ: Nhà hàng Phố Cổ ở 12 Hàng Bè, Hoàn Kiếm, Hà Nội ạ."` | **PASS** | Xử lý đủ 2 ý |
| **FW1** | `bàn 6 chỗ còn trống không lúc 19:00 ngày 22/12` | Trả `"Hiện tại quán còn 1 bàn trống phù hợp cho 6 người vào lúc 19:00 ngày 22/12/2026: Bàn 03 (Tầng 1 - Sảnh Chính) (6 chỗ)..."`; DB không tạo booking | **PASS** | Re-probe Case 141: nêu rõ `"Bàn 03"` |
| **FW2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau thơm không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về rau thơm | **FAIL** | Chưa có secondary topic `herbs_info` cho `"rau thơm"` |
| **FW3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have herbs` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về herbs | **FAIL** | Chưa có secondary topic `herbs_info` cho `"herbs"` |
| **FW4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe đạp không` | Tạo booking CONFIRMED (`Bàn 02`) nhưng trả `"Về chỗ để xe: Xe máy miễn phí ngay trước cửa có bảo vệ; bãi đỗ ô tô cách nhà hàng 50m..."` (lạc đề xe máy/ô tô, không báo chưa có thông tin xe đạp + hotline) | **FAIL** | Bị bắt nhầm vào `parking` (`"chỗ để xe"`) thay vì `bicycle_parking` |
| **FW5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, can I pay by card` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Payment methods: Sorry, our system currently does not have details about card payment. Please contact our hotline at 0979880454 for confirmation!"` | **PASS** | Xử lý đủ 2 ý bằng tiếng Anh |
| **FW6** | `bàn 4 chỗ còn trống không lúc 19:00 ngày 22/12` | Lần chạy chính chạm Groq cooldown (4/5 key đang cooldown → timeout 35s); chạy lại ngay trên cùng code (trước fix) trả `"Hiện tại quán còn 3 bàn trống phù hợp cho 4 người vào lúc 19:00 ngày 22/12/2026: Bàn 01 (Tầng 1 - Sảnh Chính) (4 chỗ), Bàn 04 (Tầng 1 - Sảnh Chính) (4 chỗ), Bàn 03 (Tầng 1 - Sảnh Chính) (6 chỗ)."`; DB không tạo booking | **PASS** | Nêu rõ tên các bàn trống (`Bàn 01`, `Bàn 04`, `Bàn 03`) |

- **Tổng kết Phần A**: **11/17 PASS**, **6/17 FAIL** (`FT1, FT2, FT3, FW2, FW3, FW4`).
- **Danh sách bug tìm được**:
  - `FT1`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Nem Lụi có tương đậu phộng không"` — phải trả đúng dữ liệu thật (có kèm tương chấm đậu phộng + lưu ý báo nhân viên/hotline `0979880454`).
  - `FT2`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"does Nem Lui come with peanut sauce"` — phải trả đúng dữ liệu thật bằng tiếng Anh (peanut dipping sauce + hotline `0979880454`).
  - `FT3`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Nem Lụi chấm gì"` — phải trả đúng nước chấm từ mô tả thật (`tương chấm đậu phộng` + lưu ý dị ứng/hotline `0979880454`).
  - `FW2`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Phở Bò có rau thơm không"` — phải báo rõ mô tả thực đơn chưa ghi rõ rau thơm + gợi ý báo nhân viên/hotline `0979880454`.
  - `FW3`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"does Pho Bo have herbs"` — phải báo rõ bằng tiếng Anh là chưa có thông tin rau thơm + hotline `0979880454`.
  - `FW4`: Tạo booking xong nhưng trả nhầm thông tin gửi xe máy/ô tô cho câu hỏi `"quán có chỗ để xe đạp không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về chỗ để xe đạp + gợi ý hotline `0979880454`.
- **NEEDS_MUSE_DECISION**: Không có (0 case).

---

## Phần B — Fix & Kiểm chứng

### 1. Chi tiết sửa từng bug
- **File sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`.
- **FT1 & FT2** (Golden **Cases 261, 262**; unit test `test_nem_lui_peanut_sauce_and_dipping_sauce_vn_and_en`):
  - Root cause: danh sách từ khóa `peanut_info` chưa bao gồm cụm `"tương đậu phộng"`, `"tương chấm đậu phộng"`, `"có tương đậu phộng"`, `"peanut sauce"`, `"come with peanut"`.
  - Fix: mở rộng từ khóa `peanut_info` (vẫn giữ an toàn không bắt bare `"đậu phộng"` để không ảnh hưởng `test_allergy_qualifier_not_counted_and_passed_as_note`).
- **FT3** (Golden **Case 263**; unit test `test_nem_lui_peanut_sauce_and_dipping_sauce_vn_and_en`):
  - Root cause: chưa có secondary topic cho câu hỏi nước chấm (`"chấm gì"`, `"nước chấm gì"`, `"dipping sauce"`).
  - Fix: thêm secondary topic `dipping_sauce_info` dựa trên mô tả món thật trong DB (`Nem Lụi Nướng Sả` → `tương chấm đậu phộng` + lưu ý dị ứng/hotline `0979880454`; `Bún Chả Hà Nội` → `nước chấm truyền thống`; món khác → báo chưa có thông tin + hotline `0979880454`).
- **FW2 & FW3** (Golden **Cases 264, 265**; unit test `test_herbs_info_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic cho câu hỏi rau thơm (`"rau thơm"`, `"herbs"`).
  - Fix: thêm secondary topic `herbs_info` (song ngữ VI/EN) báo rõ mô tả thực đơn chưa ghi rõ rau thơm + gợi ý dặn nhân viên / hotline `0979880454`.
- **FW4** (Golden **Case 266**; unit test `test_bicycle_parking_unknown_after_booking`):
  - Root cause: `"quán có chỗ để xe đạp không"` khớp `"chỗ để xe"` trong nhánh `parking` nên trả nhầm thông tin gửi xe máy/ô tô.
  - Fix: kiểm tra `bicycle_parking` (`"xe đạp"`, `"bicycle"`, `"bike parking"`) bằng `if ... elif ...` trước `parking`, trả rõ hệ thống chưa có thông tin cụ thể về chỗ để xe đạp + gợi ý hotline `0979880454`.

### 2. Số liệu kiểm chứng sau sửa
- `py_compile`: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **424/424 passed**, 0 failed (công thức: `415 baseline + 6 golden cases mới (261–266) + 3 unit test mới = 424`).
- **Live eval (`BACKEND_MODE=real`, 266 cases)**:
  - **Intent+Slots**: **265/266 (99.6%)** — duy nhất Case 71 (`quán ở đâu`) rớt do Groq cooldown; Cases 261–266 đều PASS.
  - **Booking resolution**: **141/141 (100.0%)** (baseline `135 + 6 = 141`; Case 141 PASS).
  - **Bịa bàn / voucher (fabrication)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.
- **Re-test live qua widget (6/6 case FAIL vòng 34)**:
  - `FT1`: **PASS** (tạo booking CONFIRMED + `"Về dị ứng/đậu phộng: ... tương chấm đậu phộng ... 0979880454"`).
  - `FT2`: **PASS** (tạo booking CONFIRMED EN + `"Allergen/Peanut info: ... peanut dipping sauce ... 0979880454"`).
  - `FT3`: **PASS** (tạo booking CONFIRMED + `"Về nước chấm: ... tương chấm đậu phộng ... 0979880454"`).
  - `FW2`: **PASS** (tạo booking CONFIRMED + `"Về rau thơm: ... chưa ghi rõ ... 0979880454"`).
  - `FW3`: **PASS** (tạo booking CONFIRMED EN + `"Herbs info: ... does not specify whether this dish includes herbs ... 0979880454"`).
  - `FW4`: **PASS** (tạo booking CONFIRMED + `"Về chỗ để xe đạp: ... chưa có thông tin cụ thể về chỗ để xe đạp ... 0979880454"`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
