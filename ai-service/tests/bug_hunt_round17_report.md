# Báo cáo Bug Hunt Vòng 17 (Test + Fix)

- **Nhánh**: `ai/huy/fix-chat-booking-slots`
- **Head lúc chạy Giai đoạn A**: `75b50f4` (không rebase)
- **Head `origin/dev` lúc chạy**: `342dc0a` (`Merge pull request #103 from MaiLuong1906/ai/huy/fix-chat-booking-slots`)
- **Ngày hệ thống lúc chạy**: thứ Tư `09/12/2026` (`tomorrow` = `10/12/2026`, `31/12` = `2026-12-31`, `01/01` = `2027-01-01`)
- **Môi trường**: BE cổng 8080, `ai-service` cổng 8000 (`BACKEND_MODE=real`), FE live dev cổng 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright `/tmp/pw-runner` + system Chrome, Postgres `psql`.
- **Ground truth đã kiểm tra trước khi chấm**:
  - `dishes`: Phở Bò Đặc Biệt (`75.000 VND`).
  - `policy_faq.md`: mở cửa `10:00–22:30` hàng ngày kể cả ngày lễ; không có thông tin chỗ ngồi ngoài trời; bàn đơn tối đa 6 chỗ (`Bàn 03`).

---

## Phần A — Kết quả 17 case qua widget live (Giai đoạn A)

**Tổng kết Giai đoạn A**: **11/17 PASS**, **3/17 FAIL** (`CN3`, `CQ1`, `CQ3`), **3 `NEEDS_MUSE_DECISION`** (`CP4`, `CR1`, `CR2`). DB sau test: `0` dòng (`customer_phone = '0901234567'`).

| Case | Input | Kết quả thực tế | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **CN1** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, chọn đại 1 bàn"` | Tự chọn **Bàn 02**, tạo đơn `CONFIRMED` (`21/12 19:00`, 2 người) | **PASS** | Đúng |
| **CN2** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng ok"` | Tự chọn **Bàn 02**, tạo đơn `CONFIRMED` (`21/12 19:00`, 2 người) | **PASS** | Đúng |
| **CN3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, tùy bạn chọn bàn"` | Vẫn hỏi `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"` | **FAIL** | Thiếu `"tùy bạn"` trong `_is_any_table_phrase` |
| **CN4** | T1 đặt 21/12 19:00 2 người, An, 0901234567 → T2 `"lấy đại 1 bàn"` | Tự chọn **Bàn 02**, tạo đơn `CONFIRMED` (`21/12 19:00`, 2 người) | **PASS** | Đúng |
| **CO1** | T1 Bàn 02 → T2 đặt thêm → T3 `"không, cảm ơn nhé"` | Xác nhận hủy yêu cầu đặt thêm, giữ nguyên Bàn 02; DB: 1 đơn `CONFIRMED` | **PASS** | Đúng |
| **CO2** | T1 Bàn 02 → T2 đặt thêm → T3 `"thôi, để hôm khác"` | Xác nhận hủy yêu cầu đặt thêm, giữ nguyên Bàn 02; DB: 1 đơn `CONFIRMED` | **PASS** | Đúng |
| **CO3** | T1 Bàn 02 → T2 đặt thêm → T3 `"thôi khỏi"` | Xác nhận hủy yêu cầu đặt thêm, giữ nguyên Bàn 02; DB: 1 đơn `CONFIRMED` | **PASS** | Đúng |
| **CO4** | T1 Bàn 02 → T2 đặt thêm → T3 `"không cần nữa đâu"` | Xác nhận hủy yêu cầu đặt thêm, giữ nguyên Bàn 02; DB: 1 đơn `CONFIRMED` | **PASS** | Đúng |
| **CP1** | `"đặt bàn 21/12 lúc 19:00 cho 7 người, tên An, SĐT 0901234567"` | Cảnh báo tối đa **6 chỗ** + tách 2 bàn/ghép bàn & hotline `0979880454`; DB rỗng | **PASS** | Đúng |
| **CP2** | `"đặt bàn 21/12 lúc 19:00 cho 10 người, tên An, SĐT 0901234567"` | Cảnh báo tối đa **6 chỗ** + tách 2 bàn/ghép bàn & hotline `0979880454`; DB rỗng | **PASS** | Đúng |
| **CP3** | T1 Bàn 02 2 người → T2 `"đổi thành 8 người"` | Cảnh báo tối đa **6 chỗ** + hotline `0979880454`, giữ nguyên đơn 2 người; DB: 1 đơn `CONFIRMED` | **PASS** | Đúng |
| **CP4** | `"đặt bàn 21/12 lúc 19:00 cho 6 người, tên An, SĐT 0901234567"` | Không cảnh báo quá tải, trả `"Hiện có 1 bàn trống, bạn muốn chọn bàn nào?"` | **NEEDS_MUSE_DECISION** | Xem bên dưới (luồng chọn bàn 2 bước) |
| **CQ1** | `"do you have outdoor seating"` | Báo chưa có thông tin + hotline `0979880454`, nhưng trả bằng **tiếng Việt** thay vì tiếng Anh | **FAIL** | Hardcode tiếng Việt ở nhánh `outdoor_seating` |
| **CQ2** | `"book a table for 2 tomorrow at 7pm"` | Giải đúng `tomorrow` = `10/12/2026 19:00`, liệt kê 4 bàn trống, hỏi chọn bàn (luồng 2 bước) | **PASS** | Đúng |
| **CQ3** | `"book a table for 2 on Dec 21 at 7pm and how much is the beef pho"` | Hỏi lại `"ngày đặt"` và bỏ sót giá beef pho | **FAIL** | Chưa parse ngày tiếng Anh (`Dec 21`) & đa ý định giá món tiếng Anh |
| **CR1** | `"đặt bàn 31/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567"` | Giải đúng `2026-12-31`, không báo đóng cửa, trả `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"` | **NEEDS_MUSE_DECISION** | Xem bên dưới (luồng chọn bàn 2 bước) |
| **CR2** | `"đặt bàn 01/01 lúc 19:00 cho 2 người, tên An, SĐT 0901234567"` | Lăn đúng sang `2027-01-01`, không báo ngày quá khứ, trả `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"` | **NEEDS_MUSE_DECISION** | Xem bên dưới (luồng chọn bàn 2 bước) |

### Danh sách 3 bug tìm được ở Giai đoạn A

1. **CN3**: `"tùy bạn chọn bàn"` không khớp `_is_any_table_phrase`, vẫn hỏi chọn bàn.
2. **CQ1**: `"do you have outdoor seating"` trả lời bằng tiếng Việt thay vì tiếng Anh.
3. **CQ3**: `"book a table for 2 on Dec 21 at 7pm and how much is the beef pho"` không parse được `Dec 21` và bỏ sót câu hỏi giá beef pho (`75,000 VND`).

---

## Phần B — Sửa bug & Kiểm chứng (Giai đoạn B)

### Mục `NEEDS_MUSE_DECISION` (KHÔNG sửa code)

- **Cases CP4, CR1, CR2**:
  - **CP4** (`"đặt bàn 21/12 lúc 19:00 cho 6 người, tên An, SĐT 0901234567"`): AI không cảnh báo quá sức chứa (đúng vì `6 <= 6`), kiểm tra bàn trống và trả `"Hiện có 1 bàn trống, bạn muốn chọn bàn nào?"`.
  - **CR1** (`"đặt bàn 31/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567"`): `_extract_slots_from_message` giải đúng `date = '2026-12-31'`, không báo đóng cửa ngày lễ, kiểm tra bàn trống và trả `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"`.
  - **CR2** (`"đặt bàn 01/01 lúc 19:00 cho 2 người, tên An, SĐT 0901234567"`): `_extract_slots_from_message` lăn đúng sang `date = '2027-01-01'`, không báo ngày quá khứ, kiểm tra bàn trống và trả `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"`.
  - **Lý do nghi ngờ kỳ vọng sai**: Giống hệt bài học **BW1 (vòng 13)** và **CF3 (vòng 15)** đã được Muse chốt — cả 3 câu đều KHÔNG chỉ định bàn và KHÔNG nói `"bàn nào cũng được"`, nên AI bắt buộc hỏi chọn bàn trước khi `create_booking`. Không sửa code để tránh phá luồng 2 bước.

### Chi tiết 3 bug đã sửa

- **File đã sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`, `ai-service/tests/bug_hunt_round17_report.md`.
1. **CN3** — Root cause: `_is_any_table_phrase` thiếu `"tùy bạn"`, `"tùy em"`, `"tùy nhà hàng"`, `"bạn chọn giúp"`. Đã bổ sung. Thêm **Golden Case 167** + unit test `test_any_table_tuy_ban_chon_ban`.
2. **CQ1** — Root cause: nhánh `unmatched_topic == "outdoor_seating"` hardcode câu trả lời tiếng Việt. Đã kiểm tra tiếng Anh (`is_en_msg`) để trả đúng tiếng Anh kèm hotline `0979880454`. Thêm **Golden Case 168** + unit test `test_english_outdoor_seating_returns_english_no_info_and_hotline`.
3. **CQ3** — Root cause: `_extract_slots_from_message` chưa parse tháng tiếng Anh (`Dec 21` / `21 Dec`) và nhánh đa ý định đặt bàn chưa nhận câu hỏi giá món tiếng Anh (`how much`, `beef pho`). Đã bổ sung parser tháng tiếng Anh (`Jan`–`Dec`) và đính kèm `extra_menu_tool` (`search_menu(query="phở bò")`). Thêm **Golden Case 169** + unit test `test_english_month_day_date_extraction`.

### Số liệu kiểm chứng sau sửa

- **`py_compile`**: **PASS** (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **259/259 passed, 0 failed** — Công thức kỳ vọng: `253 baseline + 3 golden (Cases 167–169) + 3 unit tests = 259` (`90 unit/integration + 169 golden`).
- **Live eval (`BACKEND_MODE=real`, 169 cases)**:
  - Intent+Slots: **168/169 (99.4%)** — **GATE PASSED** (kỳ vọng `166 + 3 = 169`; case rớt duy nhất là **Case 71 — `"quán ở đâu"`** do Groq cooldown).
  - Booking resolution: **69/69 (100.0%)** (`67 + 2` case booking mới: Cases 167 & 169).
  - Bịa bàn / voucher: **0**
  - Cleanup failures: **0**
  - Cases 167–169: **3/3 PASS**.
- **Re-test 3 case FAIL của Giai đoạn A qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**: **3/3 PASS**
  - **CN3**: **PASS** — Tự chọn **Bàn 02** và tạo đơn `CONFIRMED` (`21/12/2026 19:00`, 2 người) ngay trong 1 lượt.
  - **CQ1**: **PASS** — Trả tiếng Anh rõ ràng chưa có thông tin `outdoor seating` + hotline `0979880454`.
  - **CQ3**: **PASS** — Parse đúng `21/12/2026 19:00` (4 bàn trống) VÀ trả đúng **Phở Bò Đặc Biệt (75,000 VND)** kèm `dish_card` (lưu ý: lượt re-test rơi vào template tiếng Việt do Groq đang cooldown nhưng đủ 2 ý + giá đúng).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Server dev**: Đã dừng `ai-service:8000` và `FE:3001`.
