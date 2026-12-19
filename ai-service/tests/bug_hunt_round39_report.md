# Bug Hunt Round 39 Report (Test + Fix)

- **Branch**: `ai/huy/fix-chat-booking-slots`
- **Branch HEAD before test**: `10b1b2f` (`fix(ai): round 38 bug-hunt (8 fixes, cases 282-289)`)
- **origin/dev HEAD**: `4ce6fa2`
- **Warm-up**: `"quán ở đâu"` → `totalColdHits=0` (attempts 1–2 empty while embedding loaded, attempt 3 entered live backend); `caseColdHits=0` during the 17 cases.

---

## Phần A — Test (17 case live widget trước khi sửa)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **GQ1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có vườn không` | Tạo booking CONFIRMED (`Bàn 02`, 21/12 19:00, 2 khách), **bỏ sót hoàn toàn** câu trả lời về vườn | **FAIL** | `outdoor_seating` chưa bắt cụm `"có vườn không"` |
| **GQ2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a garden area` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Outdoor seating: Sorry, our system currently does not have specific information about outdoor seating. Please contact our hotline at 0979880454 for confirmation!"` | **PASS** | Ground truth RAG: không có dữ liệu garden area; xử lý đủ 2 ý EN |
| **GQ3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có sân vườn ngoài trời không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn ngoài trời: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn ngoài trời tại Nhà hàng Phố Cổ ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu sân vườn; xử lý đủ 2 ý |
| **GR1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có hành khô không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về hành khô | **FAIL** | `onion_info` chưa bắt cụm `"hành khô"` |
| **GR2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have shallots` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Onion info: Sorry, our menu description currently does not specify whether this dish contains onions... hotline at 0979880454..."` | **PASS** | Ground truth DB: Bún Chả không có dữ liệu shallots; xử lý đủ 2 ý EN |
| **GR3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có hành khô không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về hành khô | **FAIL** | `onion_info` chưa bắt cụm `"hành khô"` |
| **GS1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có khu vực yên tĩnh không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn yên tĩnh: Dạ hiện tại hệ thống chưa có thông tin cụ thể về khu vực bàn yên tĩnh tại Nhà hàng Phố Cổ ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu khu vực yên tĩnh; xử lý đủ 2 ý |
| **GS2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there a quiet area` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Quiet tables: Sorry, our system currently does not have specific information about quiet tables... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu quiet area; xử lý đủ 2 ý EN |
| **GT1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có ghế em bé không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về bàn/ghế trẻ em: Dạ hiện tại hệ thống chưa có thông tin cụ thể về bàn hoặc ghế trẻ em tại Nhà hàng Phố Cổ ạ... hotline 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu ghế em bé; xử lý đủ 2 ý |
| **GT2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have high chairs` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Kids tables/chairs: Sorry, our system currently does not have specific information about kids tables or baby chairs... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu high chairs; xử lý đủ 2 ý EN |
| **GT3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have baby chairs` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Kids tables/chairs: Sorry, our system currently does not have specific information about kids tables or baby chairs... hotline at 0979880454..."` | **PASS** | Ground truth RAG: không có dữ liệu baby chairs; xử lý đủ 2 ý EN |
| **GU1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn quầy bar không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về bàn quầy bar | **FAIL** | Chưa có secondary topic `bar_seating` |
| **GU2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have bar seating` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về bar seating | **FAIL** | Chưa có secondary topic `bar_seating` |
| **GU3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho người khuyết tật không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về bàn cho người khuyết tật | **FAIL** | Chưa có secondary topic `wheelchair_access` |
| **GU4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have wheelchair accessible tables` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về wheelchair accessible tables | **FAIL** | Chưa có secondary topic `wheelchair_access` |
| **GV1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có tỏi không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về tỏi | **FAIL** | Chưa có secondary topic `garlic_info` |
| **GV2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have garlic` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về garlic | **FAIL** | Chưa có secondary topic `garlic_info` |

- **Tổng kết Phần A**: **8/17 PASS**, **9/17 FAIL** (`GQ1, GR1, GR3, GU1, GU2, GU3, GU4, GV1, GV2`).
- **Danh sách bug tìm được**:
  - `GQ1`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có vườn không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về khu vực ngoài trời/vườn + gợi ý hotline `0979880454`.
  - `GR1`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Bún Chả có hành khô không"` — phải báo rõ mô tả thực đơn chưa ghi rõ có hành hay không + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GR3`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Nem Lụi có hành khô không"` — phải báo rõ mô tả thực đơn chưa ghi rõ có hành hay không + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GU1`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có bàn quầy bar không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về bàn quầy bar + gợi ý hotline `0979880454`.
  - `GU2`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"do you have bar seating"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về bar seating + gợi ý hotline `0979880454`.
  - `GU3`: Tạo booking xong nhưng bỏ sót câu hỏi `"quán có bàn cho người khuyết tật không"` — phải báo rõ hệ thống chưa có thông tin cụ thể về bàn cho người khuyết tật + gợi ý hotline `0979880454`.
  - `GU4`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"do you have wheelchair accessible tables"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về wheelchair accessible tables + gợi ý hotline `0979880454`.
  - `GV1`: Tạo booking xong nhưng bỏ sót câu hỏi `"món Phở Bò có tỏi không"` — phải báo rõ mô tả thực đơn chưa ghi rõ có tỏi hay không + gợi ý dặn nhân viên/hotline `0979880454`.
  - `GV2`: Tạo booking EN xong nhưng bỏ sót câu hỏi `"does Pho Bo have garlic"` — phải báo rõ bằng tiếng Anh là chưa có thông tin về garlic + gợi ý dặn nhân viên/hotline `0979880454`.
- **NEEDS_MUSE_DECISION**: Không có (0 case).

---

## Phần B — Fix & Kiểm chứng

### 1. Chi tiết sửa từng bug
- **File sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`.
- **GQ1** (Golden **Case 290**; unit test `test_co_vuon_khong_unknown_after_booking`):
  - Root cause: `outdoor_seating` chưa có từ khóa `"có vườn không"`, `"vườn không"`, `\bgarden\b`.
  - Fix: mở rộng từ khóa `outdoor_seating` trong `chat_engine.py`.
- **GR1 & GR3** (Golden **Cases 291, 292**; unit test `test_hanh_kho_onion_unknown_after_booking`):
  - Root cause: `onion_info` chưa có từ khóa `"hành khô"`, `"hành phi"`.
  - Fix: mở rộng từ khóa `onion_info` trong `chat_engine.py`.
- **GU1 & GU2** (Golden **Cases 293, 294**; unit test `test_bar_seating_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic `bar_seating`.
  - Fix: thêm `bar_seating` (`"quầy bar"`, `"bàn bar"`, `"bar seating"`, `"bar table"`...) song ngữ VI/EN trong luồng `create_booking`, báo rõ chưa có thông tin cụ thể + hotline `0979880454`.
- **GU3 & GU4** (Golden **Cases 295, 296**; unit test `test_wheelchair_access_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic `wheelchair_access`.
  - Fix: thêm `wheelchair_access` (`"người khuyết tật"`, `"khuyết tật"`, `"xe lăn"`, `"wheelchair"`, `"accessible table"`...) song ngữ VI/EN trong luồng `create_booking`, báo rõ chưa có thông tin cụ thể + hotline `0979880454`.
- **GV1 & GV2** (Golden **Cases 297, 298**; unit test `test_garlic_info_unknown_after_booking_vn_and_en`):
  - Root cause: chưa có secondary topic `garlic_info`.
  - Fix: thêm `garlic_info` (`"có tỏi không"`, `"tỏi không"`, `"chứa tỏi"`, `\bgarlic\b` — không bắt bare `"toi"` để tránh trùng `"tối"`/`"tôi"`) song ngữ VI/EN trong luồng `create_booking`, báo rõ mô tả thực đơn chưa ghi rõ + gợi ý dặn nhân viên/hotline `0979880454`.

### 2. Số liệu kiểm chứng sau sửa
- `py_compile`: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **473/473 passed**, 0 failed (công thức: `459 baseline + 9 golden cases mới (290–298) + 5 unit test mới = 473`).
- **Live eval (`BACKEND_MODE=real`, 298 cases)**:
  - **Intent+Slots**: **297/298 (99.7%)** — duy nhất Case 71 (`quán ở đâu`) rớt do Groq cooldown; Cases 290–298 đều PASS.
  - **Booking resolution**: **173/173 (100.0%)** (công thức: `164 baseline + 9 golden case booking mới = 173`).
  - **Bịa bàn / voucher (fabrication)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.
- **Re-test live qua widget (9/9 case FAIL vòng 39)**:
  - `GQ1`: **PASS** (tạo booking CONFIRMED + `"Về bàn ngoài trời: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GR1`: **PASS** (tạo booking CONFIRMED + `"Về thành phần hành: ... chưa ghi rõ ... 0979880454"`).
  - `GR3`: **PASS** (tạo booking CONFIRMED + `"Về thành phần hành: ... chưa ghi rõ ... 0979880454"`).
  - `GU1`: **PASS** (tạo booking CONFIRMED + `"Về bàn quầy bar: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GU2`: **PASS** (tạo booking CONFIRMED EN + `"Bar seating: ... does not have specific information about bar seating ... 0979880454"`).
  - `GU3`: **PASS** (tạo booking CONFIRMED + `"Về bàn cho người khuyết tật/xe lăn: ... chưa có thông tin cụ thể ... 0979880454"`).
  - `GU4`: **PASS** (tạo booking CONFIRMED EN + `"Wheelchair accessibility: ... does not have specific information about wheelchair accessible tables ... 0979880454"`).
  - `GV1`: **PASS** (tạo booking CONFIRMED + `"Về thành phần tỏi: ... chưa ghi rõ ... 0979880454"`).
  - `GV2`: **PASS** (tạo booking CONFIRMED EN + `"Garlic info: ... does not specify whether this dish contains garlic ... 0979880454"`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
