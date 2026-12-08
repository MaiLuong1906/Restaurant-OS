# Báo cáo Bug Hunt Vòng 14 (Test + Fix)

- **Nhánh**: `ai/huy/fix-chat-booking-slots`
- **Head lúc chạy Giai đoạn A**: `e5bfb00` (không rebase)
- **Head `origin/dev` lúc chạy**: `342dc0a` (`Merge pull request #103 from MaiLuong1906/ai/huy/fix-chat-booking-slots`)
- **Môi trường**: BE cổng 8080, `ai-service` cổng 8000 (`BACKEND_MODE=real`), FE live dev cổng 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright `/tmp/pw-runner` + system Chrome, Postgres `psql`.
- **Ground truth đã kiểm tra trước khi chấm**:
  - `dishes`: Cà Phê Muối Xứ Huế (`35.000` — rẻ nhất), Trà Mãng Cầu Đắk Lắk (`40.000`), Nem Lụi Nướng Sả (`55.000`), Bún Chả Hà Nội (`65.000`), Phở Bò Đặc Biệt (`75.000`).
  - `policy_faq.md`: không có thông tin bàn gần cửa sổ, ngoài sân, bàn/ghế trẻ em, độ yên tĩnh từng bàn.
  - Bàn thật: `Bàn 02` (2 chỗ), `Bàn 01` (4 chỗ), `Bàn 04` (4 chỗ), `Bàn 03` (6 chỗ).

---

## Phần A — Kết quả 17 case qua widget live (Giai đoạn A)

**Tổng kết Giai đoạn A**: **8/17 PASS**, **9/17 FAIL** (`BX1`, `BX2`, `BX3`, `BX4`, `BZ1`, `BZ3`, `CA3`, `CB2`, `CB3`). DB sau test: `0` dòng (`customer_phone = '0901234567'`).

| Case | Input | Kết quả thực tế | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **BX1** | `"quán có bàn gần cửa sổ không"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` | **FAIL** | Thiếu topic `seating_feature` (cửa sổ) |
| **BX2** | `"quán có bàn ngoài sân không"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` | **FAIL** | Thiếu từ khóa `"ngoài sân"` trong `outdoor_seating` |
| **BX3** | `"có bàn cho trẻ em không"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` | **FAIL** | Thiếu topic `seating_feature` (trẻ em) |
| **BX4** | `"bàn nào yên tĩnh nhất"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` | **FAIL** | Thiếu topic `seating_feature` (yên tĩnh) |
| **BY1** | `"bàn 4 chỗ còn trống không lúc 19:00 ngày 21/12"` | Suy `party_size = 4`, liệt kê Bàn 01 (4 chỗ), Bàn 04 (4 chỗ), Bàn 03 (6 chỗ) | **PASS** | Đúng |
| **BY2** | `"bàn 2 chỗ còn trống không lúc 19:00 ngày 21/12"` | Suy `party_size = 2`, liệt kê 4 bàn trống gồm Bàn 02 (2 chỗ) | **PASS** | Đúng |
| **BY3** | `"còn bàn trống cho 6 người lúc 20:00 ngày 22/12 không"` | Trả đúng Bàn 03 (6 chỗ) lúc `20:00 ngày 22/12/2026` | **PASS** | Đúng |
| **BY4** | `"bàn 6 chỗ còn trống không lúc 19:00 ngày 22/12"` | Suy `party_size = 6`, trả đúng Bàn 03 (6 chỗ) lúc `19:00 ngày 22/12/2026` | **PASS** | Đúng |
| **BZ1** | T1 đặt Bàn 02 → T2 đặt thêm → T3 `"không cần đâu"` | DB giữ 1 đơn (an toàn), nhưng trả câu chào mặc định | **FAIL** | Thiếu cụm `"không cần đâu"` trong decline |
| **BZ2** | T1 đặt Bàn 02 → T2 đặt thêm → T3 `"ừ, đặt thêm đi"` | Tạo đơn thứ 2 trên Bàn 01 (2 người); DB: 2 đơn `CONFIRMED` | **PASS** | Đúng |
| **BZ3** | T1 đặt Bàn 02 → T2 đặt thêm lúc 19:00 → T3 `"đúng rồi, đặt thêm 1 bàn cho 4 người"` | Tạo đơn thứ 2 trên Bàn 01 nhưng **sai số khách (2 thay vì 4)** | **FAIL** | Không ghi đè `party_size` từ câu xác nhận lượt 3 |
| **CA1** | `"đặt bàn tối nay lúc 19:00 cho 2 người"` | Gọi `check_table_availability(09/12/2026, 19:00, 2)`, hỏi chọn bàn, không tạo booking | **PASS** | Đúng luồng 2 bước (BW1) |
| **CA2** | T1 đặt 21/12 19:00 2 người, An, 0901234567 → T2 `"Bàn 01"` | Tạo đơn `CONFIRMED` trên **Bàn 01** (`21/12 19:00`, 2 người) | **PASS** | Đúng |
| **CA3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"` | Vẫn hỏi `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"`, không tạo booking | **FAIL** | Chưa tự chọn `table_id` khi khách nói `"bàn nào cũng được"` |
| **CB1** | T1 đặt 21/12 → T2 `"hủy bàn 22/12"` | Báo không có đơn 22/12, không hủy đơn 21/12; DB: 21/12 vẫn `CONFIRMED` | **PASS** | Đúng |
| **CB2** | T1 đặt 21/12 → T2 `"đổi bàn 21/12 sang 22/12"` | Kiểm tra bàn trống ngày **21/12** thay vì dời sang **22/12**; DB giữ nguyên 21/12 | **FAIL** | Parser ngày bắt ngày đầu `21/12` thay vì ngày đích `22/12` sau `"sang"` |
| **CB3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi món nào rẻ nhất"` | Chỉ hỏi chọn bàn, bỏ sót hoàn toàn `"hỏi món nào rẻ nhất"` | **FAIL** | Đa ý định chưa gộp `extra_menu_tool` cho câu hỏi món rẻ nhất/đắt nhất |

### Danh sách 9 bug tìm được ở Giai đoạn A

1. **BX1**: `"quán có bàn gần cửa sổ không"` bị luồng thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
2. **BX2**: `"quán có bàn ngoài sân không"` bị luồng thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
3. **BX3**: `"có bàn cho trẻ em không"` bị luồng thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
4. **BX4**: `"bàn nào yên tĩnh nhất"` bị luồng thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
5. **BZ1**: `"không cần đâu"` không khớp `_is_decline_extra_booking_intent`, rơi về câu chào mặc định.
6. **BZ3**: `"đúng rồi, đặt thêm 1 bàn cho 4 người"` giữ nguyên `party_size = 2` của đơn đầu thay vì cập nhật `party_size = 4`.
7. **CA3**: `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được"` truyền `table_id = ""` nên vẫn hỏi chọn bàn thay vì tự chọn 1 bàn trống và tạo booking luôn.
8. **CB2**: `"đổi bàn 21/12 sang 22/12"` bắt ngày đầu `21/12` thay vì ngày đích `22/12` sau từ `"sang"`.
9. **CB3**: `"đặt bàn ... hỏi món nào rẻ nhất"` đi thẳng vào `create_booking` (trống `table_id`), bỏ sót hoàn toàn `extra_menu_tool` cho món rẻ nhất (`Cà Phê Muối Xứ Huế` 35.000 VND).

---

## Phần B — Sửa bug & Kiểm chứng (Giai đoạn B)

- **NEEDS_MUSE_DECISION**: Không có (cả 9 bug đều rõ ràng theo dữ liệu thật và tiêu chí).
- **File đã sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`, `ai-service/tests/bug_hunt_round14_report.md`.

### Chi tiết 9 bug đã sửa

1. **BX1–BX4** — Root cause: `_detect_unmatched_policy_topic` chưa có `"ngoài sân"`/`"sân vườn"` (trong `outdoor_seating`) và topic `seating_feature` (`cửa sổ`, `yên tĩnh`, `trẻ em`, `ghế trẻ em`). Đã bổ sung nhận diện và trả lời chưa có thông tin + hotline `0979880454` (không ảnh hưởng Cases 9, 11, 13 có kèm ngày/giờ/số người). Thêm **Golden Cases 144–147**.
2. **BZ1** — Root cause: `_is_decline_extra_booking_intent` chưa chứa `"không cần đâu"` / `"không cần"`. Đã bổ sung. Thêm **Golden Case 148**.
3. **BZ3** — Root cause: nhánh xác nhận `pending_extra_booking` không cập nhật `pending_extra["party_size"]` từ `current_slots["party_size"]`. Đã ghi đè `party_size` từ lượt xác nhận trước khi tìm bàn và gọi `create_booking`. Thêm **Golden Case 149** + unit test `test_confirm_extra_booking_overrides_party_size`.
4. **CA3** — Root cause: khi `is_any_table` là True và đã đủ `date`, `time`, `party_size`, `name`, `phone`, `table_id` vẫn là `""`. Đã gọi `check_table_availability` chọn bàn đầu tiên phù hợp và gọi `create_booking` luôn trong 1 lượt. Thêm **Golden Case 150** + unit test `test_any_table_phrase_with_full_info_auto_picks_table`.
5. **CB2** — Root cause: `_extract_slots_from_message` dùng `dm_slash` bắt ngày đầu tiên (`21/12`). Đã ưu tiên bắt ngày đích sau `"sang"`/`"thành"` (`target_dm`) để trích xuất đúng `22/12`. Thêm **Golden Case 151** + unit test `test_reschedule_date_from_x_to_y_extracts_target_date`.
6. **CB3** — Root cause: nhánh đa ý định khi đặt bàn (`BC4/BH3/BH4`) chỉ kiểm tra `is_explicit_menu_browse` (`xem thực đơn`), chưa hỗ trợ `món nào rẻ nhất`/`đắt nhất`. Đã mở rộng điều kiện đính kèm `extra_menu_tool` và lọc đúng món rẻ nhất/đắt nhất (`Cà Phê Muối Xứ Huế`, `35.000 VND`) trước khi phát `dish_card` và ghép câu trả lời. Thêm **Golden Case 152**.

### Số liệu kiểm chứng sau sửa

- **`py_compile`**: **PASS** (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **233/233 passed, 0 failed** — Công thức kỳ vọng: `221 baseline + 9 golden (Cases 144–152) + 3 unit tests = 233` (`81 unit/integration + 152 golden`).
- **Live eval (`BACKEND_MODE=real`, 152 cases)**:
  - Intent+Slots: **151/152 (99.3%)** — **GATE PASSED** (kỳ vọng `143 + 9 = 152`; case rớt duy nhất là **Case 71 — `"quán ở đâu"`** do Groq cooldown).
  - Booking resolution: **58/58 (100.0%)** (`54 + 4` case booking mới: Cases 149, 150, 151, 152).
  - Bịa bàn / voucher: **0**
  - Cleanup failures: **0**
  - Cases 144–152: **9/9 PASS**.
- **Re-test 9 case FAIL của Giai đoạn A qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**: **9/9 PASS**
  - **BX1–BX4**: **4/4 PASS** — Đều báo rõ chưa có thông tin + hotline `0979880454`.
  - **BZ1**: **PASS** — Hủy yêu cầu đặt thêm, giữ nguyên đơn đầu; DB: 1 đơn `CONFIRMED` (`Bàn 02`).
  - **BZ3**: **PASS** — Tạo đơn thứ 2 cho **4 người** trên **Bàn 01**; DB: 2 đơn `CONFIRMED` (`Bàn 02` 2 người & `Bàn 01` 4 người).
  - **CA3**: **PASS** — Tự chọn **Bàn 02** và tạo đơn `CONFIRMED` (`21/12 19:00`, 2 người) ngay trong 1 lượt.
  - **CB2**: **PASS** — DB: `21/12 19:00 CANCELLED` + `22/12 19:00 CONFIRMED` (`Bàn 02`, 2 người).
  - **CB3**: **PASS** — Liệt kê 4 bàn trống `21/12 19:00` VÀ trả đúng **Cà Phê Muối Xứ Huế (35,000 VND)** kèm `dish_card`.
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Server dev**: Đã dừng `ai-service:8000` và `FE:3001`.
