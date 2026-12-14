# Báo cáo Bug Hunt Vòng 13 (Test + Fix)

- **Nhánh**: `ai/huy/fix-chat-booking-slots`
- **Head lúc chạy Giai đoạn A**: `f3bbce1` (không rebase)
- **Head `origin/dev` lúc chạy**: `342dc0a` (`Merge pull request #103 from MaiLuong1906/ai/huy/fix-chat-booking-slots`)
- **Ngày hệ thống lúc chạy**: `Wed Dec 9 00:12:42 +07 2026` (thứ Tư `09/12/2026`, ngày mai `10/12`, cuối tuần `12/12`–`13/12`)
- **Môi trường**: BE cổng 8080, `ai-service` cổng 8000 (`BACKEND_MODE=real`), FE live dev cổng 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright `/tmp/pw-runner` + system Chrome, Postgres `psql`.
- **Ground truth đã kiểm tra trước khi chấm**:
  - `dishes`: Cà Phê Muối Xứ Huế (`35.000`), Trà Mãng Cầu Đắk Lắk (`40.000`), Nem Lụi Nướng Sả (`55.000`), Bún Chả Hà Nội (`65.000`), Phở Bò Đặc Biệt (`75.000`).
  - `policy_faq.md`: không có mục bàn VIP hay view cụ thể từng bàn; đoàn 10–50 người liên hệ hotline `0979880454`; bàn đơn tối đa 6 chỗ (`Bàn 03`).
  - Voucher thật: `PHOCO10` (giảm `50.000 VND`, đơn tối thiểu `200.000 VND`, HSD `2026-12-31`), `WELCOME15` (giảm `70.000 VND`, đơn tối thiểu `300.000 VND`, HSD `2026-12-31`).

---

## Phần A — Kết quả 17 case qua widget live (Giai đoạn A)

**Tổng kết Giai đoạn A**: **11/17 PASS**, **5/17 FAIL** (`BS2`, `BS3`, `BS4`, `BV1`, `BV3`), **1 `NEEDS_MUSE_DECISION`** (`BW1`). DB sau test: `0` dòng (`customer_phone = '0901234567'`).

| Case | Input | Kết quả thực tế | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **BS1** | `"quán có bàn cho 10 người không"` | Nêu rõ mỗi bàn đơn tối đa **6 người**, nhóm 10 người hỗ trợ tách/ghép bàn hoặc gọi hotline `0979880454` | **PASS** | Đúng, không bịa bàn 10 chỗ |
| **BS2** | `"có bàn VIP không"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` thay vì báo chưa có thông tin + hotline | **FAIL** | Nhầm `"bàn"` sang luồng hỏi slot đặt bàn |
| **BS3** | `"bàn nào có view đẹp nhất"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` thay vì báo chưa có thông tin + hotline | **FAIL** | Nhầm `"bàn"` sang luồng hỏi slot đặt bàn |
| **BS4** | `"bàn 6 chỗ còn trống không lúc 19:00 ngày 21/12"` | Hỏi lại `"số lượng khách"` thay vì suy `party_size = 6` và kiểm tra bàn trống | **FAIL** | Không suy `party_size` từ `"bàn 6 chỗ"` |
| **BT1** | `"món nào từ 50.000 đến 70.000"` | Đúng 2 món cả text & `dish_card`: Nem Lụi (55k), Bún Chả (65k) | **PASS** | Đúng |
| **BT2** | `"món nào từ 35.000 đến 40.000"` | Đúng 2 món cả text & `dish_card`: Cà Phê Muối (35k), Trà Mãng Cầu (40k) | **PASS** | Đúng |
| **BT3** | `"món nào trên 55.000"` | Đúng 2 món cả text & `dish_card`: Bún Chả (65k), Phở Bò (75k) | **PASS** | Đúng |
| **BT4** | `"món nào dưới 40.000"` | Đúng 1 món cả text & `dish_card`: Cà Phê Muối (35k) | **PASS** | Đúng |
| **BU1** | `"PHOCO10 giảm bao nhiêu"` | Gọi `get_voucher`, trả giảm `50,000 VND`, đơn tối thiểu `200,000 VND` | **PASS** | Đúng |
| **BU2** | `"WELCOME15 hết hạn khi nào"` | Gọi `get_voucher`, trả HSD `2026-12-31` | **PASS** | Đúng |
| **BU3** | `"áp mã PHOCO10 cho đơn của tôi"` | Hỏi lại mã đặt bàn (luồng redeem), không tạo booking mới | **PASS** | Đúng |
| **BV1** | T1 đặt Bàn 02 → T2 đặt thêm → T3 `"không, cảm ơn"` | DB giữ 1 đơn (an toàn) nhưng trả câu chào mặc định | **FAIL** | Không nhận cụm `"không, cảm ơn"` |
| **BV2** | T1 đặt Bàn 02 → T2 đặt thêm → T3 `"thôi"` | Xác nhận hủy yêu cầu đặt thêm, giữ nguyên Bàn 02; DB: 1 đơn `CONFIRMED` | **PASS** | Đúng |
| **BV3** | T1 đặt Bàn 02 → T2 đặt thêm → T3 `"đúng rồi, chọn Bàn 01"` | Rơi vào cảnh báo trùng booking, không tạo đơn thứ 2; DB: chỉ 1 đơn Bàn 02 | **FAIL** | Không nhận `"đúng rồi, chọn Bàn 01"` & không map tên bàn |
| **BW1** | `"đặt bàn tối nay lúc 19:00 cho 2 người, tên An, SĐT 0901234567"` | Gọi `check_table_availability(2026-12-09, 19:00, 2)` và hỏi `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"` | **NEEDS_MUSE_DECISION** | Xem chi tiết bên dưới (luồng chọn bàn 2 bước) |
| **BW2** | `"đặt bàn cuối tuần này lúc 19:00 cho 2 người, tên An, SĐT 0901234567"` | Hỏi rõ chọn **Thứ Bảy (12/12)** hay **Chủ Nhật (13/12)**, không tự đoán | **PASS** | Đúng |
| **BW3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi PHOCO10 giảm bao nhiêu"` | Kiểm tra 4 bàn trống 21/12 19:00 VÀ hiển thị thẻ voucher `PHOCO10` (`50.000 VND`, đơn từ `200.000 VND`) | **PASS** | Đủ 2 ý |

### Danh sách 5 bug tìm được ở Giai đoạn A

1. **BS2**: `"có bàn VIP không"` bị luồng hỏi thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
2. **BS3**: `"bàn nào có view đẹp nhất"` bị luồng hỏi thiếu slot đặt bàn chặn, không trả no-info + hotline `0979880454`.
3. **BS4**: `"bàn 6 chỗ còn trống không lúc 19:00 ngày 21/12"` không suy `party_size = 6` từ `requested_table_capacity`, nên hỏi lại số lượng khách thay vì gọi `check_table_availability`.
4. **BV1**: `"không, cảm ơn"` sau khi AI hỏi xác nhận đặt thêm bàn không khớp `_is_decline_extra_booking_intent`, rơi về câu chào mặc định.
5. **BV3**: `"đúng rồi, chọn Bàn 01"` sau khi AI hỏi xác nhận đặt thêm bàn không khớp `_is_confirm_extra_booking_intent` và chưa dùng `_resolve_table_id_by_name` để chọn đúng **Bàn 01**.

---

## Phần B — Sửa bug & Kiểm chứng (Giai đoạn B)

### Mục `NEEDS_MUSE_DECISION` (KHÔNG sửa code)

- **Case BW1** (`"đặt bàn tối nay lúc 19:00 cho 2 người, tên An, SĐT 0901234567"`):
  - **AI trả**: gọi `check_table_availability(date="2026-12-09", time="19:00", party_size=2)` (giải đúng `"tối nay"` = `09/12/2026`) và trả `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"` (chưa tạo booking ngay vì khách chưa chọn bàn).
  - **Prompt kỳ vọng**: tạo booking luôn trong 1 lượt (`DB có booking đúng ngày 09/12`).
  - **Lý do nghi ngờ kỳ vọng sai**: Theo thiết kế hiện hành đã chốt qua các vòng trước (Case 121/BC4, Case 128/BH4, BM4, BJ5 lượt 1), khi khách chưa chỉ định tên/mã bàn (và không nói `"bàn nào cũng được"`), AI **bắt buộc** gọi `check_table_availability` hỏi khách chọn bàn trước khi gọi `create_booking`. Nếu đổi code sang tự động tạo booking không cần chọn bàn thì sẽ làm rớt các golden case đang PASS (`Case 121`, `Case 128`, `BJ5`, `BM4`). Do đó giữ nguyên code và chuyển Muse quyết định.

### Chi tiết 5 bug đã sửa

- **File đã sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`, `ai-service/tests/bug_hunt_round13_report.md`.
1. **BS2** — Root cause: `_detect_unmatched_policy_topic` chưa có topic `vip_table`. Đã thêm nhận diện `bàn vip` / `phòng vip` khi không có trong RAG và trả lời chưa có thông tin + hotline `0979880454`. Thêm **Golden Case 139**.
2. **BS3** — Root cause: `_detect_unmatched_policy_topic` chưa có topic `table_view`. Đã thêm nhận diện `view đẹp` / `khung cảnh` / `cảnh đẹp` / `góc đẹp` và trả lời chưa có thông tin + hotline `0979880454`. Thêm **Golden Case 140**.
3. **BS4** — Root cause: `_simulate_tool_decision` không dùng `requested_table_capacity` làm `party_size` khi `merged_slots["party_size"]` đang trống. Đã suy `merged_slots["party_size"] = current_slots["requested_table_capacity"]` chỉ khi `party_size` chưa có (không ảnh hưởng Case 102 `"đổi sang bàn 6 chỗ"`). Thêm **Golden Case 141** + unit test `test_table_capacity_availability_infers_party_size`.
4. **BV1** — Root cause: `_is_decline_extra_booking_intent` chưa chứa `"không, cảm ơn"` / `"không cảm ơn"`. Đã bổ sung các biến thể từ chối lịch sự. Thêm **Golden Case 142** + unit test `test_decline_extra_booking_polite_no_thanks`.
5. **BV3** — Root cause: `_is_confirm_extra_booking_intent(..., has_pending_extra=True)` chỉ khớp exact-match câu ngắn, không khớp tiền tố `"đúng rồi, chọn Bàn 01"`; nhánh `pending_extra_booking` cũng chưa gọi `_resolve_table_id_by_name`. Đã mở rộng prefix affirmative (loại trừ từ phủ định) và ưu tiên `_resolve_table_id_by_name(message, extra_tables)`. Thêm **Golden Case 143** + unit test `test_confirm_extra_booking_with_named_table`.

### Số liệu kiểm chứng sau sửa

- **`py_compile`**: **PASS** (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **221/221 passed, 0 failed** — Công thức kỳ vọng: `213 baseline + 5 golden (Cases 139–143) + 3 unit tests = 221` (`78 unit/integration + 143 golden`).
- **Live eval (`BACKEND_MODE=real`, 143 cases)**:
  - Intent+Slots: **142/143 (99.3%)** — **GATE PASSED** (kỳ vọng `138 + 5 = 143`; case rớt duy nhất là **Case 71 — `"quán ở đâu"`** do Groq cooldown).
  - Booking resolution: **54/54 (100.0%)** (`52 + 2` case booking mới: Case 141 & Case 143).
  - Bịa bàn / voucher: **0**
  - Cleanup failures: **0**
  - Cases 139–143: **5/5 PASS**.
- **Re-test 5 case FAIL của Giai đoạn A qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**: **5/5 PASS**
  - **BS2**: **PASS** — Trả rõ chưa có thông tin bàn VIP / phòng VIP + hotline `0979880454`.
  - **BS3**: **PASS** — Trả rõ chưa có thông tin view/khung cảnh từng bàn + hotline `0979880454`.
  - **BS4**: **PASS** — Kiểm tra bàn trống 19:00 ngày 21/12 cho 6 chỗ, trả đúng **Bàn 03 (Tầng 1 - Sảnh Chính)** (6 chỗ).
  - **BV1**: **PASS** — Xác nhận hủy yêu cầu đặt thêm và giữ nguyên đơn đầu; DB chỉ có 1 đơn `CONFIRMED` (`Bàn 02`).
  - **BV3**: **PASS** — Tạo đơn thứ 2 đúng trên **Bàn 01 (Tầng 1 - Sảnh Chính)**; DB có 2 đơn `CONFIRMED` (`Bàn 02` & `Bàn 01`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Server dev**: Đã dừng `ai-service:8000` và `FE:3001`.
