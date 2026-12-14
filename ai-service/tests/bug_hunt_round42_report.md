# Bug Hunt Round 42 Report (`ai/huy/fix-chat-booking-slots`)

- **Base HEAD**: `92dc812` (`origin/dev`: `4ce6fa2`)
- **Warm-up**: `totalColdHits=0`, `caseColdHits=0`
- **Phase A (Live Widget, 17 cases)**: **12/17 PASS**, **5/17 FAIL** (`HI1`, `HI2`, `HI3`, `HI4`, `HI5`), **0 `NEEDS_MUSE_DECISION`**

---

## 1. Bảng kết quả 17 case Phase A (trước fix)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **HG1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có chứa sả không` | Tạo booking CONFIRMED (2 khách, Bàn 02, 21/12 19:00) + xác nhận đúng thực đơn có sả (`Nem Lụi Nướng Sả` — `"nem lụi nướng sả"`). | **PASS** | Đã xác nhận full streamed text qua probe; không bịa. |
| **HG2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there lemongrass in Nem Lui` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Nem Lụi Nướng Sả` grilled with lemongrass (`"nướng sả"`). | **PASS** | Đủ cả booking và vế hỏi sả (EN). |
| **HG3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có chứa sả không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo mô tả thực đơn chưa ghi rõ Phở Bò có sả hay không + hotline `0979880454`. | **PASS** | Không bịa thành phần. |
| **HG4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo contain lemongrass` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo menu description chưa ghi rõ + hotline `0979880454`. | **PASS** | Đủ cả 2 vế (EN). |
| **HH1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho 10 người không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + giải thích bàn đơn tối đa 6 chỗ, nhóm 10 người tách 2 bàn / ghép bàn + hotline `0979880454`. | **PASS** | Đúng sức chứa thật (6 chỗ/bàn đơn). |
| **HH2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 4 people` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo quán có bàn 4 chỗ (`Bàn 01`, `Bàn 04`). | **PASS** | Đúng dữ liệu bàn thật (EN). |
| **HH3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho 6 người không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo quán có bàn đơn lớn nhất 6 chỗ (`Bàn 03`). | **PASS** | Đúng dữ liệu bàn thật. |
| **HH4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 6 people` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo bàn đơn lớn nhất 6 chỗ (`Bàn 03`). | **PASS** | Đúng dữ liệu bàn thật (EN). |
| **HH5** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn 4 chỗ không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo quán có bàn 4 chỗ (`Bàn 01`, `Bàn 04`). | **PASS** | Đúng dữ liệu bàn thật. |
| **HI1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau mùi không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về rau mùi. | **FAIL** | Thiếu secondary topic `cilantro_info`. |
| **HI2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have cilantro` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về cilantro. | **FAIL** | Thiếu secondary topic `cilantro_info` (EN). |
| **HI3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có rau mùi không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về rau mùi. | **FAIL** | Thiếu secondary topic `cilantro_info`. |
| **HI4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có rau mùi không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về rau mùi. | **FAIL** | Thiếu secondary topic `cilantro_info`. |
| **HI5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have cilantro` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về cilantro. | **FAIL** | Thiếu secondary topic `cilantro_info` (EN). |
| **HJ1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha contain lemongrass` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo menu description chưa ghi rõ Bún Chả có sả hay không + hotline `0979880454`. | **PASS** | Không bịa thành phần (EN). |
| **HJ2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 10 people` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo bàn đơn tối đa 6 chỗ, có thể tách/ghép bàn cho 10 khách + hotline `0979880454`. | **PASS** | Đúng sức chứa thật (EN). |
| **HJ3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có sả không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + báo mô tả thực đơn chưa ghi rõ có sả hay không + hotline `0979880454`. | **PASS** | Không bịa thành phần. |

---

## 2. Danh sách bug tìm được & Cách sửa (Phase B)

- **Bug HI1–HI5 (1 nhóm lỗi gốc)**: Đặt bàn + hỏi thành phần rau mùi / ngò rí / cilantro / coriander trong cùng 1 tin (cả VI và EN) → AI tạo booking thành công nhưng bỏ sót hoàn toàn vế hỏi rau mùi.
- **Cách sửa**:
  - `ai-service/services/chat_engine.py`: bổ sung secondary topic `cilantro_info` (`"rau mùi"`, `"rau mui"`, `"ngò rí"`, `"ngo ri"`, `"có ngò không"`, `"co ngo khong"`, `"cilantro"`, `"coriander"`) trả lời song ngữ VI/EN nêu rõ mô tả thực đơn trong hệ thống chưa ghi rõ món có rau mùi hay không + gợi ý dặn nhân viên hoặc liên hệ hotline `0979880454` (không bịa thành phần).
  - `ai-service/tests/eval_golden.py`: thêm 5 golden cases **Case 311–315** (`HI1–HI5`).
  - `ai-service/tests/test_chat_and_tools.py`: thêm 1 unit test `test_cilantro_info_unknown_after_booking_vn_and_en`.

---

## 3. Kiểm chứng sau fix

- **`py_compile`**: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **495/495 passed**, 0 failed (`489 baseline + 5 golden + 1 unit = 495`).
- **Live eval (`BACKEND_MODE=real`, 315 cases)**:
  - Intent + Slots: **314/315 (99.7%)** — duy nhất **Case 71** (`"quán ở đâu"`, `tool=None`) fail do Groq cooldown thoáng qua; **Cases 311–315 đều PASS**.
  - Booking resolution: **190/190 (100.0%)** (`185 baseline + 5 = 190`).
  - Fabrication: **0**, Cleanup failures: **0**, **GATE CHUNG: PASSED**.
- **Re-test live widget (`localhost:3001`, `HI1–HI5`)**: **5/5 PASS** (đều tạo booking CONFIRMED 2 khách trên Bàn 02 + trả lời rõ chưa có thông tin rau mùi/cilantro + hotline `0979880454`; đã hủy qua chat).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
