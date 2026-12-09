# Bug Hunt Round 41 Report (Test + Fix)

- **Branch**: `ai/huy/fix-chat-booking-slots`
- **Branch HEAD before test**: `c1db7f1` (`fix(ai): round 40 bug-hunt (3 fixes, cases 299-301)`)
- **origin/dev HEAD**: `4ce6fa2`
- **Warm-up**: `"quán ở đâu"` → `totalColdHits=0` (attempts 1–2 empty while embedding loaded, attempt 3 entered live backend); `caseColdHits=0` during the 17 cases.

---

## Phần A — Test (17 case live widget trước khi sửa)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **HC1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có gừng không` | Tạo booking CONFIRMED (`Bàn 02`, 21/12 19:00, 2 khách) + trả `"Về thành phần gừng: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có gừng hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi không có dữ liệu gừng; xử lý đủ 2 ý |
| **HC2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have ginger` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Ginger info: Sorry, our menu description currently does not specify whether this dish contains ginger... hotline at 0979880454..."` | **PASS** | Ground truth DB: Nem Lụi không có dữ liệu ginger; xử lý đủ 2 ý EN |
| **HC3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có gừng không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần gừng: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có gừng hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Trà Mãng Cầu không có dữ liệu gừng; xử lý đủ 2 ý |
| **HC4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Ca Phe Muoi have ginger` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Ginger info: Sorry, our menu description currently does not specify whether this dish contains ginger... hotline at 0979880454..."` | **PASS** | Ground truth DB: Cà Phê Muối không có dữ liệu ginger; xử lý đủ 2 ý EN |
| **HD1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có sả không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về sả | **FAIL** | Chưa có secondary topic `lemongrass_info` |
| **HD2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have lemongrass` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về lemongrass | **FAIL** | Chưa có secondary topic `lemongrass_info` |
| **HD3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có sả không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về sả (DB thật có `"Set 5 xiên nem lụi nướng sả..."`) | **FAIL** | Chưa có `lemongrass_info` (Nem Lụi có sả theo dữ liệu thật) |
| **HD4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have lemongrass` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về lemongrass (DB thật có `"nem lụi nướng sả"`) | **FAIL** | Chưa có `lemongrass_info` (Nem Lụi có sả theo dữ liệu thật) |
| **HD5** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có sả không` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về sả | **FAIL** | Chưa có secondary topic `lemongrass_info` |
| **HD6** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Ca Phe Muoi have lemongrass` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về lemongrass | **FAIL** | Chưa có secondary topic `lemongrass_info` |
| **HE1** | `is there free wifi` | Trả `"Yes, Pho Co Restaurant provides free high-speed Wi-Fi throughout the restaurant (password: phoco2026)."`; không tạo booking, DB không đổi | **PASS** | Re-probe Case 173 lần 2: PASS sạch, không flake |
| **HE2** | `quán có bàn cho 8 người không` | Trả rõ mỗi bàn đơn tối đa **6 người**, nhóm **8 người** quán hỗ trợ tách/ghép bàn hoặc gọi hotline **0979880454**; không tạo booking, DB không đổi | **PASS** | Đúng dữ liệu bàn thật (max 6 chỗ) |
| **HE3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 8 people` | Số `8` trong vế phụ `"do you have a table for 8 people"` ghi đè `party_size` từ 2 → 8 → **không tạo được booking 2 người** (DB = none) | **FAIL** | Vế hỏi phụ `"do you have a table for 8 people"` chưa được tách vào `hypothetical_party_size` |
| **HE4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn 8 chỗ không` | Tạo đúng booking 2 người (`Bàn 02`), nhưng **bỏ sót hoàn toàn** câu trả lời về bàn 8 chỗ | **FAIL** | Vế hỏi phụ `"quán có bàn 8 chỗ không"` chưa được tách vào `hypothetical_party_size` |
| **HF1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have ginger` | Tạo booking CONFIRMED (`Bàn 02`) bằng EN + trả `"Ginger info: Sorry, our menu description currently does not specify whether this dish contains ginger... hotline at 0979880454..."` | **PASS** | Ground truth DB: Trà Mãng Cầu không có dữ liệu ginger; xử lý đủ 2 ý EN |
| **HF2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have lemongrass` | Tạo booking CONFIRMED (`Bàn 02`), **bỏ sót hoàn toàn** câu trả lời về lemongrass | **FAIL** | Chưa có secondary topic `lemongrass_info` |
| **HF3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Cà Phê Muối có gừng không` | Tạo booking CONFIRMED (`Bàn 02`) + trả `"Về thành phần gừng: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có gừng hay không ạ... hotline 0979880454..."` | **PASS** | Ground truth DB: Cà Phê Muối không có dữ liệu gừng; xử lý đủ 2 ý |

- **Tổng kết Phần A**: **8/17 PASS**, **9/17 FAIL** (`HD1, HD2, HD3, HD4, HD5, HD6, HE3, HE4, HF2`).
- **Danh sách bug tìm được**:
  - `HD1, HD2, HD5, HD6, HF2`: Tạo booking xong nhưng bỏ sót câu hỏi về sả/lemongrass trên Phở Bò, Bún Chả, Cà Phê Muối — phải báo rõ mô tả thực đơn chưa ghi rõ + gợi ý dặn nhân viên/hotline `0979880454`.
  - `HD3, HD4`: Tạo booking xong nhưng bỏ sót câu hỏi về sả/lemongrass trên Nem Lụi — phải trả đúng dữ liệu thật trong DB (`Nem Lụi Nướng Sả` có sả / grilled with lemongrass).
  - `HE3`: Vế hỏi phụ `"do you have a table for 8 people"` ghi đè `party_size` từ 2 → 8 làm hỏng booking 2 người — phải tạo đúng booking 2 người VÀ trả lời giới hạn 6 chỗ/bàn đơn + gợi ý tách/ghép bàn & hotline `0979880454`.
  - `HE4`: Tạo đúng booking 2 người nhưng bỏ sót vế hỏi phụ `"quán có bàn 8 chỗ không"` — phải trả lời thêm giới hạn 6 chỗ/bàn đơn + gợi ý tách/ghép bàn & hotline `0979880454`.
- **NEEDS_MUSE_DECISION**: Không có (0 case).

---

## Phần B — Fix & Kiểm chứng

### 1. Chi tiết sửa từng bug
- **File sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`.
- **HD1–HD6 & HF2** (Golden **Cases 302–307, 310**; unit test `test_lemongrass_info_grounded_nem_lui_and_unknown_dishes`):
  - Root cause: chưa có secondary topic `lemongrass_info` cho câu hỏi thành phần sả/lemongrass trong tin đặt bàn 1 lượt.
  - Fix: thêm `lemongrass_info` (`"có sả không"`, `"co sa khong"`, `"sả không"`, `"chứa sả"`, `"chua sa"`, `\blemongrass\b` — không bắt bare `"sa"`). Khi món là **Nem Lụi** → trả theo dữ liệu thật trong DB (`Nem Lụi Nướng Sả` có `"nướng sả"` / grilled with lemongrass); các món khác → báo rõ mô tả thực đơn chưa ghi rõ + gợi ý dặn nhân viên/hotline `0979880454`.
- **HE3 & HE4** (Golden **Cases 308, 309**; unit tests `test_secondary_table_for_8_not_overwriting_party_size_en`, `test_secondary_table_8_seats_vn`):
  - Root cause: `hyp_party_match` chưa tách vế hỏi phụ `"do you have a table for N people"` và `"quán có bàn N chỗ không"` khi tin đã có ý đặt bàn chính (`đặt bàn`/`book a table`), nên ở HE3 số 8 ghi đè `party_size=2`, còn ở HE4 số 8 bị bỏ sót không gắn vào `hypothetical_party_size`.
  - Fix: mở rộng `hyp_party_match` (chỉ kích hoạt khi câu có `đặt bàn`/`book a table`/`reserve a table` để không ảnh hưởng câu hỏi độc lập như `HE2` hay `Case 141`) để tách số người trong vế phụ vào `hypothetical_party_size` và loại khỏi `party_count_msg`.

### 2. Số liệu kiểm chứng sau sửa
- `py_compile`: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **489/489 passed**, 0 failed (công thức: `477 baseline + 9 golden cases mới (302–310) + 3 unit test mới = 489`).
- **Live eval (`BACKEND_MODE=real`, 310 cases)**:
  - **Intent+Slots**: **309/310 (99.7%)** — duy nhất Case 71 (`quán ở đâu`) rớt do Groq cooldown; Case 173 (`is there free wifi`) và Cases 302–310 đều PASS.
  - **Booking resolution**: **185/185 (100.0%)** (công thức: `176 baseline + 9 golden case booking mới = 185`).
  - **Bịa bàn / voucher (fabrication)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.
- **Re-test live qua widget (9/9 case FAIL vòng 41)**:
  - `HD1`: **PASS** (tạo booking CONFIRMED + `"Về thành phần sả: ... chưa ghi rõ ... 0979880454"`).
  - `HD2`: **PASS** (tạo booking CONFIRMED EN + `"Lemongrass info: ... does not specify whether this dish contains lemongrass ... 0979880454"`).
  - `HD3`: **PASS** (tạo booking CONFIRMED + `"Về thành phần sả: Theo mô tả thực đơn, Nem Lụi Nướng Sả có sả (\"nem lụi nướng sả\") ạ."`).
  - `HD4`: **PASS** (tạo booking CONFIRMED EN + `"Lemongrass info: According to our menu description, Nem Lụi Nướng Sả is grilled with lemongrass (\"nướng sả\")."`).
  - `HD5`: **PASS** (tạo booking CONFIRMED + `"Về thành phần sả: ... chưa ghi rõ ... 0979880454"`).
  - `HD6`: **PASS** (tạo booking CONFIRMED EN + `"Lemongrass info: ... does not specify ... 0979880454"`).
  - `HE3`: **PASS** (tạo đúng booking **2 người** CONFIRMED `Bàn 02` + `"For a group of 8 guests: Each single table seats up to 6 guests, so we can split/merge tables for 8 guests (please contact our hotline at 0979880454 for arrangement)."`).
  - `HE4`: **PASS** (tạo đúng booking **2 người** CONFIRMED `Bàn 02` + `"Về nhóm 8 người: Mỗi bàn đơn tại quán chứa tối đa 6 chỗ, nên với nhóm 8 người quán sẽ hỗ trợ tách 2 bàn / ghép bàn (hoặc bạn có thể gọi hotline 0979880454...)"`).
  - `HF2`: **PASS** (tạo booking CONFIRMED EN + trả rõ chưa có thông tin lemongrass + hotline `0979880454`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
