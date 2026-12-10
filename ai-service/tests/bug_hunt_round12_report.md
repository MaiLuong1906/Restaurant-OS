# Báo cáo Bug Hunt Vòng 12 (Test + Fix)

- **Nhánh**: `ai/huy/fix-chat-booking-slots`
- **Head lúc chạy Giai đoạn A**: `364eb9f` (không rebase)
- **Head `origin/dev` lúc chạy**: `342dc0a` (`Merge pull request #103 from MaiLuong1906/ai/huy/fix-chat-booking-slots`)
- **Môi trường**: BE cổng 8080, `ai-service` cổng 8000 (`BACKEND_MODE=real`), FE live dev cổng 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright `/tmp/pw-runner` + system Chrome, Postgres `psql`.
- **Ground truth đã kiểm tra trước khi chấm**:
  - `dishes`: Cà Phê Muối Xứ Huế (`35.000`), Trà Mãng Cầu Đắk Lắk (`40.000`), Nem Lụi Nướng Sả (`55.000`), Bún Chả Hà Nội (`65.000`), Phở Bò Đặc Biệt (`75.000`).
  - `policy_faq.md`: ô tô bãi cách 50m có bảo vệ, xe máy miễn phí trước cửa có bảo vệ; không có mục thú cưng, thanh toán thẻ, chỗ ngồi ngoài trời.
  - Voucher thật: `PHOCO10` (giảm `50.000 VND`, đơn tối thiểu `200.000 VND`, HSD `2026-12-31`), `WELCOME15` (giảm `70.000 VND`, đơn tối thiểu `300.000 VND`, HSD `2026-12-31`).

---

## Phần A — Kết quả 17 case qua widget live (Giai đoạn A)

**Tổng kết Giai đoạn A**: **13/17 PASS**, **4/17 FAIL** (`BO4`, `BP2`, `BQ3`, `BR3`). DB sau test: `0` dòng (`customer_phone = '0901234567'`).

| Case | Input | Kết quả thực tế | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **BN1** | T1 đặt 21/12 19:00 → T2 `"lùi lại 2 tiếng 15 phút"` | Đổi sang `21:15` (Bàn 02); DB: `19:00 CANCELLED`, `21:15 CONFIRMED` | **PASS** | Đúng |
| **BN2** | T1 đặt 21/12 19:00 → T2 `"sớm hơn 45 phút"` | Đổi sang `18:15` (Bàn 02); DB: `19:00 CANCELLED`, `18:15 CONFIRMED` | **PASS** | Đúng |
| **BN3** | T1 đặt 21/12 19:00 → T2 `"lùi 1 tiếng rưỡi"` | Đổi sang `20:30` (Bàn 02); DB: `19:00 CANCELLED`, `20:30 CONFIRMED` | **PASS** | Đúng |
| **BO1** | `"quán có cho mang thú cưng vào không"` | Nói rõ chưa có thông tin về thú cưng + gợi ý hotline `0979880454` | **PASS** | Đúng |
| **BO2** | `"quán có nhận thanh toán bằng thẻ không"` | Nói rõ chưa có thông tin về thanh toán thẻ + gợi ý hotline `0979880454` | **PASS** | Đúng |
| **BO3** | `"quán có chỗ để xe ô tô không"` | Trả đúng bãi đỗ ô tô cách nhà hàng 50m có bảo vệ | **PASS** | Đúng |
| **BO4** | `"có bàn ngoài trời không"` | Hỏi lại `"ngày đặt, giờ nhận bàn, số lượng khách"` thay vì báo chưa có thông tin + hotline | **FAIL** | Nhầm từ `"bàn"` sang luồng thiếu slot đặt bàn |
| **BP1** | `"món nào dưới 50.000"` | Đúng 2 món ở cả text & `dish_card`: Cà Phê Muối (35k), Trà Mãng Cầu (40k) | **PASS** | Đúng |
| **BP2** | `"món nào từ 40.000 đến 60.000"` | Lọt cả Bún Chả (65k) và Phở Bò (75k) ở cả text & `dish_card` | **FAIL** | Thiếu parse khoảng giá `từ X đến Y` (bỏ qua cận trên) |
| **BP3** | `"món nào trên 70.000"` | Đúng 1 món ở cả text & `dish_card`: Phở Bò Đặc Biệt (75k) | **PASS** | Đúng |
| **BP4** | `"món nào dưới 35.000"` | Nói rõ chưa có món nào dưới 35.000 VND (gợi ý món gần nhất 35.000 VND) | **PASS** | Đúng |
| **BQ1** | `"voucher WELCOME15 giảm bao nhiêu"` | Gọi `get_voucher`, trả đúng giảm `70,000 VND` (đơn tối thiểu `300,000 VND`) | **PASS** | Đúng |
| **BQ2** | `"voucher PHOCO10 hết hạn khi nào"` | Gọi `get_voucher`, trả đúng HSD `2026-12-31` | **PASS** | Đúng |
| **BQ3** | `"WELCOME15 dùng được cho đơn bao nhiêu"` | Trả câu chào mặc định (`"Chào bạn, mình là trợ lý AI Phố Cổ..."`), không gọi `get_voucher` | **FAIL** | Không nhận mã voucher trần `WELCOME15` khi không có từ `"voucher"` |
| **BR1** | T1 đặt Bàn 02 → T2 đặt thêm 1 bàn 2 người → T3 `"vâng"` | Tạo đơn thứ 2 thành công trên **Bàn 01**; DB: 2 đơn `CONFIRMED` (`Bàn 02` & `Bàn 01`) | **PASS** | Đúng |
| **BR2** | T1 đặt Bàn 02 → T2 đặt thêm 1 bàn 2 người → T3 `"ok"` | Tạo đơn thứ 2 thành công trên **Bàn 01**; DB: 2 đơn `CONFIRMED` (`Bàn 02` & `Bàn 01`) | **PASS** | Đúng |
| **BR3** | T1 đặt Bàn 02 → T2 đặt thêm 1 bàn 2 người → T3 `"thôi không cần nữa"` | DB giữ 1 đơn (an toàn) nhưng trả câu chào mặc định thay vì xác nhận hủy yêu cầu đặt thêm | **FAIL** | Thiếu nhánh từ chối xác nhận `pending_extra_booking` |

### Danh sách 4 bug tìm được ở Giai đoạn A

1. **BO4**: `"có bàn ngoài trời không"` bị nhánh thiếu slot đặt bàn (`has_booking_kw`) chặn trước `_detect_unmatched_policy_topic("outdoor_seating")`, hỏi ngày/giờ/số người thay vì báo chưa có thông tin + hotline `0979880454`.
2. **BP2**: `"món nào từ 40.000 đến 60.000"` chỉ parse cận dưới (`budget_min = 40000`) và bỏ qua cận trên (`60000`), làm lọt món 65k và 75k ở cả text và `dish_card`.
3. **BQ3**: `"WELCOME15 dùng được cho đơn bao nhiêu"` không có từ khóa `"voucher"` nên không kích hoạt `get_voucher`, rơi về câu chào mặc định.
4. **BR3**: Sau khi AI hỏi xác nhận đặt thêm bàn, khách nhắn `"thôi không cần nữa"` nhưng không có nhánh nhận diện từ chối `pending_extra_booking`, rơi về câu chào mặc định thay vì xác nhận đã hủy yêu cầu đặt thêm và giữ nguyên bàn đầu.

---

## Phần B — Sửa bug & Kiểm chứng (Giai đoạn B)

- **NEEDS_MUSE_DECISION**: Không có (cả 4 bug đều rõ ràng theo dữ liệu thật và tiêu chí).
- **File đã sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`, `ai-service/tests/bug_hunt_round12_report.md`.

### Chi tiết 4 bug đã sửa

1. **BO4** — Root cause: nhánh `has_booking_kw` thiếu slot ở `process_chat_stream` chạy trước `_detect_unmatched_policy_topic`. Đã thêm guard bỏ qua nhánh hỏi thiếu slot khi tin nhắn khớp `_detect_unmatched_policy_topic` và không có bất kỳ slot ngày/giờ/số khách nào. Thêm **Golden Case 135**.
2. **BP2** — Root cause: nhánh `search_menu` dùng `if budget_min is None:` nên bỏ qua cận trên khi đã bắt `"từ 40.000"`. Đã bổ sung parse khoảng giá `từ X đến Y` (hỗ trợ cả `k` và VND) đặt đồng thời `budget_min` & `budget_max` (inclusive). Thêm **Golden Case 136** + unit test `test_price_range_filter_extracts_min_and_max`.
3. **BQ3** — Root cause: `_extract_voucher_code` đòi từ khóa tiền tố (`voucher`/`code`/`áp mã`) và `has_voucher_keyword` không kiểm tra `_extract_voucher_code`. Đã hỗ trợ bắt mã voucher chữ hoa + số trần (`[A-Z]{4,12}\d{1,4}`, vd `WELCOME15`) và đưa vào `has_voucher_keyword`. Thêm **Golden Case 137** + unit test `test_bare_voucher_code_triggers_get_voucher`.
4. **BR3** — Root cause: chưa có `_is_decline_extra_booking_intent` khi `pending_extra_booking` đang chờ xác nhận. Đã bổ sung `_is_decline_extra_booking_intent`, xóa `pending_extra_booking`, đặt `declined_extra_booking=True` và trả lời xác nhận đã hủy yêu cầu đặt thêm, giữ nguyên đơn ban đầu. Thêm **Golden Case 138** + unit test `test_decline_extra_booking_cancels_pending_and_keeps_original`.

### Số liệu kiểm chứng sau sửa

- **`py_compile`**: **PASS** (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **213/213 passed, 0 failed** — Công thức kỳ vọng: `206 baseline + 4 golden (Cases 135–138) + 3 unit tests = 213` (`75 unit/integration + 138 golden`).
- **Live eval (`BACKEND_MODE=real`, 138 cases)**:
  - Intent+Slots: **137/138 (99.3%)** — **GATE PASSED** (kỳ vọng `134 + 4 = 138`; case rớt duy nhất là **Case 71 — `"quán ở đâu"`** do Groq cooldown).
  - Booking resolution: **52/52 (100.0%)** (baseline 52/52).
  - Bịa bàn / voucher: **0**
  - Cleanup failures: **0**
  - Cases 135–138: **4/4 PASS**.
- **Re-test 4 case FAIL của Giai đoạn A qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**: **4/4 PASS**
  - **BO4**: **PASS** — Báo chưa có thông tin chỗ ngồi ngoài trời + hotline `0979880454`.
  - **BP2**: **PASS** — Chỉ trả đúng 2 món ở cả text & `dish_card`: **Nem Lụi Nướng Sả (55.000 VND)** và **Trà Mãng Cầu Đắk Lắk (40.000 VND)**.
  - **BQ3**: **PASS** — Gọi `get_voucher`, trả đúng **WELCOME15** giảm `70,000 VND` cho đơn tối thiểu `300,000 VND` + voucher card.
  - **BR3**: **PASS** — Xác nhận đã hủy yêu cầu đặt thêm và giữ nguyên đơn ban đầu (`21/12/2026 19:00`); DB chỉ có 1 đơn `CONFIRMED` (`Bàn 02`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Server dev**: Đã dừng `ai-service:8000` và `FE:3001`.
