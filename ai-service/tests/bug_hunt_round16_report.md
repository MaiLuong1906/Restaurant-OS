# Báo cáo Bug Hunt Vòng 16 (Test + Fix)

- **Nhánh**: `ai/huy/fix-chat-booking-slots`
- **Head lúc chạy Giai đoạn A**: `723c32a` (không rebase)
- **Head `origin/dev` lúc chạy**: `342dc0a` (`Merge pull request #103 from MaiLuong1906/ai/huy/fix-chat-booking-slots`)
- **Môi trường**: BE cổng 8080, `ai-service` cổng 8000 (`BACKEND_MODE=real`), FE live dev cổng 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright `/tmp/pw-runner` + system Chrome, Postgres `psql`.
- **Ground truth đã kiểm tra trước khi chấm**:
  - `dishes`: Cà Phê Muối Xứ Huế (`35.000`), Trà Mãng Cầu Đắk Lắk (`40.000`), Nem Lụi Nướng Sả (`55.000`), Bún Chả Hà Nội (`65.000`), Phở Bò Đặc Biệt (`75.000`).
  - `policy_faq.md`: Wifi miễn phí (`phoco2026`); không có mục bàn gần lối ra vào, gần nhà vệ sinh, ít ồn nhất, ngoài hiên; bàn đơn tối đa 6 chỗ.
  - Voucher thật: `WELCOME15` (giảm `70.000 VND`, đơn tối thiểu `300.000 VND`, HSD `2026-12-31`).

---

## Phần A — Kết quả 17 case qua widget live (Giai đoạn A)

**Tổng kết Giai đoạn A**: **12/17 PASS**, **5/17 FAIL** (`CI1`, `CI2`, `CI3`, `CL3`, `CM1`). DB sau test: `0` dòng (`customer_phone = '0901234567'`).

| Case | Input | Kết quả thực tế | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **CH1** | `"quán có bàn gần lối ra vào không"` | Trả rõ chưa có thông tin + hotline `0979880454` | **PASS** | Khái quát vòng 15 hoạt động tốt |
| **CH2** | `"quán có bàn gần nhà vệ sinh không"` | Trả rõ chưa có thông tin + hotline `0979880454` | **PASS** | Đúng |
| **CH3** | `"bàn nào ít ồn nhất"` | Trả rõ chưa có thông tin + hotline `0979880454` | **PASS** | Đúng |
| **CH4** | `"quán có bàn ngoài hiên không"` | Trả rõ chưa có thông tin + hotline `0979880454` | **PASS** | Đúng |
| **CI1** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào còn trống thì lấy"` | Vẫn hỏi `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"` | **FAIL** | Thiếu `"bàn nào còn trống"` trong `_is_any_table_phrase` |
| **CI2** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, cứ lấy bàn nào trống"` | Chỉ kiểm tra bàn trống, hỏi chọn bàn | **FAIL** | Bị `_is_availability_check_intent` bắt `"bàn nào trống"` |
| **CI3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, lấy đại 1 bàn trống"` | Vẫn hỏi chọn bàn, không tạo booking | **FAIL** | Thiếu `"lấy đại"` trong `_is_any_table_phrase` |
| **CJ1** | T1 đặt 21/12 19:00 → T2 `"đổi giờ 19:00 thành 20:30 ngày 21/12"` | DB: `19:00 CANCELLED` + `20:30 CONFIRMED` (Bàn 02, 21/12) | **PASS** | Đúng |
| **CJ2** | T1 đặt 21/12 19:00 → T2 `"dời giờ sang 18:30"` | DB: `19:00 CANCELLED` + `18:30 CONFIRMED` (Bàn 02, 21/12) | **PASS** | Đúng |
| **CJ3** | T1 đặt 21/12 19:00 → T2 `"đổi sang 20:00"` | DB: `19:00 CANCELLED` + `20:00 CONFIRMED` (Bàn 02, 21/12) | **PASS** | Đúng |
| **CK1** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, món nào dưới 60.000"` | Liệt kê 4 bàn trống VÀ đúng 3 món dưới 60k (Nem Lụi 55k, Cà Phê Muối 35k, Trà Mãng Cầu 40k) | **PASS** | Đủ 2 ý |
| **CK2** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, voucher WELCOME15 giảm bao nhiêu"` | Liệt kê 4 bàn trống VÀ hiển thị thẻ voucher `WELCOME15` (`70.000 VND`) | **PASS** | Đủ 2 ý |
| **CK3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, quán có wifi không"` | Liệt kê 4 bàn trống VÀ trả đúng Wifi miễn phí (`phoco2026`) | **PASS** | Đủ 2 ý |
| **CL1** | T1 Bàn 02 19:00 → T2 đặt thêm → T3 `"đúng rồi, đặt thêm 1 bàn cho 4 người lúc 20:00"` | DB: `Bàn 02 19:00 2 người CONFIRMED` + `Bàn 01 20:00 4 người CONFIRMED` | **PASS** | Đúng số người, giờ, khác bàn |
| **CL2** | T1 Bàn 02 21/12 19:00 → T2 đặt thêm → T3 `"đúng rồi, đặt thêm 1 bàn ngày 22/12 lúc 20:00"` | DB: `Bàn 02 21/12 19:00 CONFIRMED` + `Bàn 02 22/12 20:00 CONFIRMED` | **PASS** | Khác ngày, đúng quy tắc CG2 |
| **CL3** | T1 Bàn 02 → T2 đặt thêm → T3 `"không, để sau đi"` | DB giữ 1 đơn (an toàn) nhưng trả fallback chung `"chưa có thông tin cụ thể"` | **FAIL** | Không khớp `_is_decline_extra_booking_intent` |
| **CM1** | `"đặt bàn 21/12 lúc 19:00 cho 8 người, tên An, SĐT 0901234567"` | Trả `"không còn bàn trống phù hợp"` (DB sạch), **không cảnh báo tối đa 6 chỗ & không gợi ý tách 2 bàn / hotline** | **FAIL** | Guard `oversized_party_warning` chỉ chạy khi đã có booking cũ |

### Danh sách 5 bug tìm được ở Giai đoạn A

1. **CI1**: `"bàn nào còn trống thì lấy"` không khớp `_is_any_table_phrase`, vẫn hỏi chọn bàn.
2. **CI2**: `"cứ lấy bàn nào trống"` bị `_is_availability_check_intent` chặn trước khi vào `create_booking`.
3. **CI3**: `"lấy đại 1 bàn trống"` không khớp `_is_any_table_phrase`, vẫn hỏi chọn bàn.
4. **CL3**: `"không, để sau đi"` không khớp `_is_decline_extra_booking_intent`, rơi về fallback chung thay vì xác nhận hủy yêu cầu đặt thêm và giữ nguyên bàn đầu.
5. **CM1**: `"đặt bàn 21/12 lúc 19:00 cho 8 người, tên An, SĐT 0901234567"` (phiên mới) không kích hoạt `oversized_party_warning`, chỉ báo hết bàn thay vì cảnh báo tối đa 6 chỗ + gợi ý tách 2 bàn / hotline `0979880454`.

---

## Phần B — Sửa bug & Kiểm chứng (Giai đoạn B)

- **NEEDS_MUSE_DECISION**: Không có (cả 5 bug đều rõ ràng theo dữ liệu thật và tiêu chí).
- **File đã sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`, `ai-service/tests/bug_hunt_round16_report.md`.

### Chi tiết 5 bug đã sửa

1. **CI1–CI3** — Root cause: `_is_any_table_phrase` thiếu `"bàn nào còn trống"`, `"lấy đại"`, `"chọn đại"` và `_is_availability_check_intent` chưa loại trừ `"cứ lấy"`, `"lấy đại"`. Đã bổ sung đầy đủ vào cả 2 hàm. Thêm **Golden Cases 162–164** + unit test `test_any_table_variants_do_not_trigger_availability_only`.
2. **CL3** — Root cause: `_is_decline_extra_booking_intent` chưa khái quát hóa các câu bắt đầu bằng `"không,"` / `"thôi,"` hoặc chứa `"để sau"`. Đã thêm regex `^(?:không|khong|thôi|thoi)\s*[,!.]?\s+` và `"để sau"`. Thêm **Golden Case 165** + unit test `test_decline_extra_booking_generalized_negatives`.
3. **CM1** — Root cause: nhánh `oversized_party_warning` (`party_size > 6`) có điều kiện `has_active_session_booking` nên chỉ chạy khi đổi đơn, bỏ qua phiên đặt mới. Đã bỏ ràng buộc `has_active_session_booking` và thêm cờ `has_prior_booking` để hiển thị đúng thông điệp cảnh báo **6 chỗ**, gợi ý **tách thành 2 bàn / ghép bàn** và hotline **0979880454** cho cả phiên mới lẫn đổi đơn. Thêm **Golden Case 166** + unit test `test_oversized_party_fresh_session_warns_capacity`.

### Số liệu kiểm chứng sau sửa

- **`py_compile`**: **PASS** (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **253/253 passed, 0 failed** — Công thức kỳ vọng: `245 baseline + 5 golden (Cases 162–166) + 3 unit tests = 253` (`87 unit/integration + 166 golden`).
- **Live eval (`BACKEND_MODE=real`, 166 cases)**:
  - Intent+Slots: **165/166 (99.4%)** — **GATE PASSED** (kỳ vọng `161 + 5 = 166`; case rớt duy nhất là **Case 71 — `"quán ở đâu"`** do Groq cooldown).
  - Booking resolution: **67/67 (100.0%)** (`63 + 4` case booking mới: Cases 162, 163, 164, 166).
  - Bịa bàn / voucher: **0**
  - Cleanup failures: **0**
  - Cases 162–166: **5/5 PASS**.
- **Re-test 5 case FAIL của Giai đoạn A qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**: **5/5 PASS**
  - **CI1–CI3**: **3/3 PASS** — Đều tự chọn **Bàn 02** và tạo đơn `CONFIRMED` (`21/12 19:00`, 2 người) ngay trong 1 lượt.
  - **CL3**: **PASS** — Xác nhận hủy yêu cầu đặt thêm, giữ nguyên đơn đầu; DB: 1 đơn `CONFIRMED` (`Bàn 02`).
  - **CM1**: **PASS** — Cảnh báo tối đa **6 chỗ**, gợi ý **tách thành 2 bàn / ghép bàn** & hotline **0979880454**; DB không có booking 8 người.
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Server dev**: Đã dừng `ai-service:8000` và `FE:3001`.
