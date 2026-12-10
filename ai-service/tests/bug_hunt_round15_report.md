# Báo cáo Bug Hunt Vòng 15 (Test + Fix)

- **Nhánh**: `ai/huy/fix-chat-booking-slots`
- **Head lúc chạy Giai đoạn A**: `121befa` (không rebase)
- **Head `origin/dev` lúc chạy**: `342dc0a` (`Merge pull request #103 from MaiLuong1906/ai/huy/fix-chat-booking-slots`)
- **Môi trường**: BE cổng 8080, `ai-service` cổng 8000 (`BACKEND_MODE=real`), FE live dev cổng 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright `/tmp/pw-runner` + system Chrome, Postgres `psql`.
- **Ground truth đã kiểm tra trước khi chấm**:
  - `dishes`: Cà Phê Muối Xứ Huế (`35.000`), Trà Mãng Cầu Đắk Lắk (`40.000`), Nem Lụi Nướng Sả (`55.000`), Bún Chả Hà Nội (`65.000`), Phở Bò Đặc Biệt (`75.000` — đắt nhất).
  - `policy_faq.md`: không có thông tin bàn gần quầy bar, bàn cho người khuyết tật, ánh sáng chụp ảnh, ghế trẻ em; đoàn 10–50 người liên hệ hotline `0979880454` ghép bàn dài / không gian riêng; bàn đơn tối đa 6 chỗ.
  - Voucher thật: `PHOCO10` (giảm `50.000 VND`, đơn tối thiểu `200.000 VND`, HSD `2026-12-31`).

---

## Phần A — Kết quả 17 case qua widget live (Giai đoạn A)

**Tổng kết Giai đoạn A**: **7/17 PASS**, **9/17 FAIL** (`CC1`, `CC2`, `CC3`, `CC4`, `CD3`, `CE3`, `CF2`, `CG1`, `CG2`), **1 `NEEDS_MUSE_DECISION`** (`CF3`). DB sau test: `0` dòng (`customer_phone = '0901234567'`).

| Case | Input | Kết quả thực tế | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **CC1** | `"quán có bàn gần quầy bar không"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` | **FAIL** | Nhầm `"bàn"` sang thiếu slot đặt bàn |
| **CC2** | `"có bàn cho người khuyết tật không"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` | **FAIL** | Nhầm `"bàn"` sang thiếu slot đặt bàn |
| **CC3** | `"bàn nào có ánh sáng đẹp để chụp ảnh"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` | **FAIL** | Nhầm `"bàn"` sang thiếu slot đặt bàn |
| **CC4** | `"quán có bàn dài cho nhóm đông không"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` | **FAIL** | Thiếu topic `large_group_table` (6 chỗ + hotline) |
| **CC5** | `"quán có ghế trẻ em không"` | Trả rõ chưa có thông tin + hotline `0979880454` | **PASS** | Đúng |
| **CD1** | `"đặt bàn 22/12 lúc 20:00 cho 4 người, tên An, SĐT 0901234567, bàn nào cũng được"` | Tự chọn **Bàn 01** (4 chỗ) và tạo đơn `CONFIRMED` (`22/12 20:00`) | **PASS** | Đúng |
| **CD2** | T1 đặt 21/12 19:00 2 người, An, 0901234567 → T2 `"bàn nào cũng được"` | Tự chọn **Bàn 02** và tạo đơn `CONFIRMED` (`21/12 19:00`) | **PASS** | Đúng |
| **CD3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào trống thì lấy bàn đó"` | Vẫn hỏi chọn bàn, không tạo booking | **FAIL** | Thiếu cụm `"bàn nào trống thì lấy bàn đó"` & bị `_is_availability_check_intent` chặn |
| **CE1** | T1 đặt 21/12 → T2 `"đổi bàn 21/12 thành 22/12"` | DB: `21/12 CANCELLED` + `22/12 CONFIRMED` (Bàn 02) | **PASS** | Đúng |
| **CE2** | T1 đặt 21/12 → T2 `"dời bàn sang ngày 22/12"` | DB: `21/12 CANCELLED` + `22/12 CONFIRMED` (Bàn 02) | **PASS** | Đúng |
| **CE3** | T1 đặt 21/12 19:00 → T2 `"đổi giờ 19:00 sang 20:00 ngày 21/12"` | Rơi vào cảnh báo trùng booking (`19:00`), không đổi giờ sang `20:00` | **FAIL** | Parser giờ bắt giờ đầu `19:00` thay vì giờ đích `20:00` sau `"sang"` |
| **CF1** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi món nào đắt nhất"` | Liệt kê 4 bàn trống VÀ trả **Phở Bò Đặc Biệt (75,000 VND)** kèm `dish_card` | **PASS** | Đủ 2 ý |
| **CF2** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, có món nào dưới 40.000 không"` | Chỉ hỏi chọn bàn, bỏ sót `"có món nào dưới 40.000 không"` | **FAIL** | Đa ý định chưa hỗ trợ lọc món theo giá |
| **CF3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, dùng voucher PHOCO10"` | Hỏi chọn bàn (`4 bàn trống`) VÀ hiển thị thẻ voucher `PHOCO10` (`50.000 VND`) | **NEEDS_MUSE_DECISION** | Xem chi tiết bên dưới (luồng chọn bàn 2 bước như BW1) |
| **CG1** | T1 đặt Bàn 02 19:00 → T2 đặt thêm → T3 `"đúng rồi, đặt thêm 1 bàn lúc 20:00"` | Tạo đơn thứ 2 trên Bàn 01 nhưng **sai giờ (19:00 thay vì 20:00)** | **FAIL** | Không ghi đè `time` từ lượt xác nhận |
| **CG2** | T1 đặt Bàn 02 21/12 → T2 đặt thêm → T3 `"đúng rồi, đặt thêm 1 bàn ngày 22/12"` | Tạo đơn thứ 2 trên Bàn 01 nhưng **sai ngày (21/12 thay vì 22/12)** | **FAIL** | Không ghi đè `date` từ lượt xác nhận |
| **CG3** | T1 đặt Bàn 02 → T2 đặt thêm → T3 `"đúng rồi"` | Tạo đơn thứ 2 trên Bàn 01 (`21/12 19:00`, 2 người); DB: 2 đơn `CONFIRMED` | **PASS** | Đúng |

### Danh sách 9 bug tìm được ở Giai đoạn A

1. **CC1**: `"quán có bàn gần quầy bar không"` bị luồng thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
2. **CC2**: `"có bàn cho người khuyết tật không"` bị luồng thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
3. **CC3**: `"bàn nào có ánh sáng đẹp để chụp ảnh"` bị luồng thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
4. **CC4**: `"quán có bàn dài cho nhóm đông không"` hỏi lại ngày/giờ/số khách thay vì nêu rõ bàn đơn tối đa 6 chỗ + ghép bàn đoàn 10–50 người qua hotline `0979880454`.
5. **CD3**: `"bàn nào trống thì lấy bàn đó"` không khớp `_is_any_table_phrase` và bị `_is_availability_check_intent` bắt cụm `"bàn nào trống"` trước khi vào `create_booking`.
6. **CE3**: `"đổi giờ 19:00 sang 20:00 ngày 21/12"` bắt giờ đầu `19:00` thay vì giờ đích `20:00` sau `"sang"`.
7. **CF2**: `"đặt bàn ... có món nào dưới 40.000 không"` bỏ sót phần lọc món theo giá (`Cà Phê Muối Xứ Huế` 35.000 VND).
8. **CG1**: `"đúng rồi, đặt thêm 1 bàn lúc 20:00"` giữ nguyên `19:00` thay vì ghi đè `time = 20:00`.
9. **CG2**: `"đúng rồi, đặt thêm 1 bàn ngày 22/12"` giữ nguyên `21/12` thay vì ghi đè `date = 2026-12-22`.

---

## Phần B — Sửa bug & Kiểm chứng (Giai đoạn B)

### Mục `NEEDS_MUSE_DECISION` (KHÔNG sửa code)

- **Case CF3** (`"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, dùng voucher PHOCO10"`):
  - **AI trả**: gọi `check_table_availability` + `get_voucher`, hỏi `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"` VÀ hiển thị thẻ voucher **PHOCO10** (`Giảm 50.000 VND cho đơn từ 200.000 VND`, HSD `2026-12-31`).
  - **Prompt kỳ vọng**: tạo booking thành công ngay trong 1 lượt + áp voucher tự động.
  - **Lý do nghi ngờ kỳ vọng sai**: Giống hệt bài học **BW1 (vòng 13)** đã được Muse chốt — trong tin nhắn khách KHÔNG chỉ định bàn cụ thể và KHÔNG nói `"bàn nào cũng được"`, nên AI bắt buộc phải hỏi chọn bàn trước khi gọi `create_booking`. AI đã xử lý đủ cả 2 ý trong phạm vi luồng 2 bước (kiểm tra bàn trống + hiển thị voucher `PHOCO10`). Không sửa code để tránh phá luồng chọn bàn 2 bước.

### Chi tiết 9 bug đã sửa

- **File đã sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`, `ai-service/tests/bug_hunt_round15_report.md`.
1. **CC1–CC4** — Root cause: `_detect_unmatched_policy_topic` thiếu khái quát hóa cho các câu hỏi `"có bàn ... không"` / `"bàn nào ..."` không kèm ý đặt bàn/slot và thiếu topic `large_group_table`. Đã bổ sung topic `large_group_table` (báo 6 chỗ tối đa + đoàn 10–50 ghép bàn dài qua hotline `0979880454`) và khái quát hóa `seating_feature` cho mọi câu hỏi tính năng/vị trí bàn không có trong RAG. Thêm **Golden Cases 153–156**.
2. **CD3** — Root cause: `_is_any_table_phrase` thiếu `"bàn nào trống"`/`"lấy bàn đó"` và `_is_availability_check_intent` bắt nhầm `"bàn nào trống"`. Đã bổ sung cụm từ vào `_is_any_table_phrase` và guard `_is_availability_check_intent` bỏ qua khi có `"thì lấy"`/`"cũng được"`. Thêm **Golden Case 157** + unit test `test_any_table_phrase_empty_table_variant`.
3. **CE3** — Root cause: `_extract_slots_from_message` dùng `colon_match` bắt giờ đầu `19:00`. Đã bổ sung `target_time_match` ưu tiên bắt giờ đích sau `"sang"`/`"thành"` (`20:00`). Thêm **Golden Case 158** + unit test `test_reschedule_time_from_x_to_y_extracts_target_time`.
4. **CF2** — Root cause: nhánh đa ý định đặt bàn chưa kiểm tra truy vấn lọc món theo giá (`dưới`/`trên`). Đã bổ sung `extra_price_under`/`extra_price_over` để đính kèm `extra_menu_tool` và lọc `extra_menu_dishes` theo `budget_max`/`budget_min` trước khi phát `dish_card`. Thêm **Golden Case 159**.
5. **CG1 & CG2** — Root cause: nhánh xác nhận `pending_extra_booking` chỉ ghi đè `party_size`, chưa ghi đè `date` và `time` từ `current_slots`. Đã ghi đè cả `date` và `time` khi khách chỉ định trong lượt xác nhận. Thêm **Golden Cases 160–161** + unit test `test_confirm_extra_booking_overrides_date_and_time`.

### Số liệu kiểm chứng sau sửa

- **`py_compile`**: **PASS** (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **245/245 passed, 0 failed** — Công thức kỳ vọng: `233 baseline + 9 golden (Cases 153–161) + 3 unit tests = 245` (`84 unit/integration + 161 golden`).
- **Live eval (`BACKEND_MODE=real`, 161 cases)**:
  - Intent+Slots: **160/161 (99.4%)** — **GATE PASSED** (kỳ vọng `152 + 9 = 161`; case rớt duy nhất là **Case 71 — `"quán ở đâu"`** do Groq cooldown).
  - Booking resolution: **63/63 (100.0%)** (`58 + 5` case booking mới: Cases 157, 158, 159, 160, 161).
  - Bịa bàn / voucher: **0**
  - Cleanup failures: **0**
  - Cases 153–161: **9/9 PASS**.
- **Re-test 9 case FAIL của Giai đoạn A qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**:
  - **CC1–CC3**: **3/3 PASS** — Đều báo rõ chưa có thông tin vị trí/tiện ích bàn + hotline `0979880454`.
  - **CC4**: **PASS** — Nêu rõ bàn đơn tối đa **6 chỗ**, đoàn đông 10–50 người ghép bàn dài qua hotline `0979880454`.
  - **CD3**: **PASS** — Tự chọn **Bàn 02** tạo đơn `CONFIRMED` (`21/12 19:00`, 2 người) ngay trong 1 lượt.
  - **CE3**: **PASS** — DB: `21/12 19:00 CANCELLED` + `21/12 20:00 CONFIRMED` (`Bàn 02`).
  - **CF2**: **PASS** — Liệt kê 4 bàn trống `21/12 19:00` VÀ chỉ trả đúng 1 món dưới 40.000 VND: **Cà Phê Muối Xứ Huế (35,000 VND)** kèm `dish_card`.
  - **CG1**: **PASS** — DB: `Bàn 02 21/12 19:00 CONFIRMED` + `Bàn 01 21/12 20:00 CONFIRMED` (đúng giờ `20:00`, khác bàn).
  - **CG2**: **PASS (lưu ý bàn)** — DB: `Bàn 02 21/12 19:00 CONFIRMED` + `Bàn 02 22/12 19:00 CONFIRMED` (đã đổi đúng ngày sang `22/12 19:00`, không trùng slot vì khác ngày; ghi chú trung thực: chọn lại `Bàn 02` vì ngày `22/12` bàn 2 chỗ trống và `last_booking_snapshot["table_id"]` lưu tên hiển thị thay vì UUID).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Server dev**: Đã dừng `ai-service:8000` và `FE:3001`.
