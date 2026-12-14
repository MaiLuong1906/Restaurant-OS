# Báo cáo Bug Hunt Vòng 11 (Test + Fix)

- **Nhánh**: `ai/huy/fix-chat-booking-slots`
- **Head lúc chạy Giai đoạn A**: `e703934` (đã rebase trên `origin/dev` `de20cd2`)
- **Môi trường**: BE `dev` (`de20cd2`) cổng 8080, `ai-service` cổng 8000 (`BACKEND_MODE=real`), FE live dev cổng 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright `/tmp/pw-runner` + system Chrome, Postgres `psql`.
- **Ground truth đã kiểm tra trước khi chấm**:
  - `dishes`: Cà Phê Muối Xứ Huế (`35.000`), Trà Mãng Cầu Đắk Lắk (`40.000`), Nem Lụi Nướng Sả (`55.000`), Bún Chả Hà Nội (`65.000`), Phở Bò Đặc Biệt (`75.000`).
  - `policy_faq.md`: không có thông tin khu vực ngoài trời; có ghi không gian riêng cho đoàn 10–50 người (liên hệ hotline `0979880454`).
  - Voucher `PHOCO10`: giảm `50.000 VND` cho đơn tối thiểu `200.000 VND`.

---

## Phần A — Kết quả 17 case qua widget live (Giai đoạn A)

**Tổng kết Giai đoạn A**: **12/17 PASS**, **5/17 FAIL** (`BJ1`, `BK3`, `BL2`, `BL3`, `BM5`). DB sau test: `0` dòng (`customer_phone = '0901234567'`).

| Case | Input | Kết quả thực tế | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **BJ1** | T1 đặt 21/12 19:00 → T2 `"lùi lại 1 tiếng 30 phút"` | Đổi sang **20:00** (bỏ qua 30 phút); DB: `19:00 CANCELLED`, `20:00 CONFIRMED` | **FAIL** | Sai giờ (kỳ vọng `20:30`) |
| **BJ2** | T1 đặt 21/12 19:00 → T2 `"đổi giờ sang 19:30"` | Đổi sang `19:30` ngày `21/12` (Bàn 02); DB: `19:00 CANCELLED`, `19:30 CONFIRMED` | **PASS** | Đúng |
| **BJ3** | T1 đặt 2 người → T2 `"đổi thành 6 người"` | Đổi sang 6 người trên **Bàn 03**, không cảnh báo vượt sức chứa; DB: 1 đơn `CONFIRMED` | **PASS** | Đúng |
| **BJ4** | T1 đặt 21/12 19:00 → T2 `"hủy bàn 21/12"` | Hủy đúng đơn 21/12; DB: `CANCELLED` | **PASS** | Đúng |
| **BJ5** | T1 đặt 21/12 19:00 2 người (chưa chọn bàn) → T2 `"chọn Bàn 03"` | Tạo đơn thành công trên **Bàn 03** (6 chỗ cho 2 người); DB: `CONFIRMED` | **PASS** | Đúng |
| **BK1** | `"how much is the beef pho"` | Trả tiếng Anh: `The Beef Pho (Phở Bò Đặc Biệt) is priced at 75,000 VND.` | **PASS** | Đúng giá |
| **BK2** | `"book a table for 2 tomorrow at 7pm and what time do you close"` | Liệt kê 4 bàn trống `09/12/2026 19:00` + trả giờ đóng cửa `22:30` | **PASS** | Đủ 2 ý |
| **BK3** | `"quán có chỗ ngồi ngoài trời không"` | Nói chưa có thông tin, nhưng khuyên hỏi nhân viên, **không gợi ý hotline `0979880454`** | **FAIL** | Thiếu hotline theo tiêu chí AQ2/AQ3 |
| **BK4** | `"quán có phòng riêng không"` | Trả đúng theo `policy_faq.md`: có không gian riêng cho đoàn 10–50 người + hotline `0979 880 454` | **PASS** | Đúng dữ liệu RAG |
| **BL1** | `"món nào dưới 60.000"` | Liệt kê đúng 3 món: Cà Phê Muối (35k), Trà Mãng Cầu (40k), Nem Lụi (55k) | **PASS** | Đúng |
| **BL2** | `"món nào trên 60.000"` | Text đúng 2 món (65k, 75k) nhưng `dish_card` render cả 5 món (lọt 3 món ≤ 60.000 VND) | **FAIL** | Thiếu filter `budget_min` trong `search_menu` |
| **BL3** | `"voucher PHOCO10 dùng được cho đơn bao nhiêu"` | Không gọi `get_voucher`; hỏi lại mã đặt bàn như yêu cầu áp voucher vào đơn cũ | **FAIL** | Nhầm `"cho đơn"` với ngữ cảnh `redeem_voucher` |
| **BM1** | T1 đặt 21/12 19:00 → T2 `"cho tôi xem bàn trống lúc 19:00 ngày 22/12"` | Liệt kê 4 bàn trống ngày `22/12/2026 19:00`, không cảnh báo trùng SĐT | **PASS** | Đúng |
| **BM2** | T1 đặt 2 người → T2 `"thêm 3 người nữa"` | Đổi sang 5 người (Bàn 03); DB: `2 CANCELLED`, `5 CONFIRMED` | **PASS** | Đúng |
| **BM3** | T1 đặt Bàn 02 19:00 → T2 `"đổi bàn sang Bàn 01 lúc 19:30"` | Đổi cả bàn & giờ (Bàn 01, `19:30`); DB: 1 đơn `CONFIRMED` | **PASS** | Đúng |
| **BM4** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi quán có wifi không"` | Liệt kê 4 bàn trống + trả đúng Wifi miễn phí (`phoco2026`) | **PASS** | Đủ 2 ý |
| **BM5** | T1 đặt 21/12 19:00 → T2 `"tôi muốn đặt thêm 1 bàn nữa cho 2 người lúc 19:00 ngày 21/12"` → T3 `"đúng rồi"` | T2 hỏi xác nhận đúng, nhưng T3 `"đúng rồi"` trả câu chào mặc định; DB chỉ còn 1 đơn | **FAIL** | Không nhận câu xác nhận ngắn `"đúng rồi"` |

### Danh sách 5 bug tìm được ở Giai đoạn A

1. **BJ1**: `"lùi lại 1 tiếng 30 phút"` chỉ dịch `+60` phút (20:00) thay vì `+90` phút (`20:30`).
2. **BK3**: `"quán có chỗ ngồi ngoài trời không"` thiếu chủ đề `outdoor_seating` trong `_detect_unmatched_policy_topic` nên không gợi ý hotline `0979880454`.
3. **BL2**: `"món nào trên 60.000"` thiếu bộ lọc `budget_min` / `strict_over` trong `search_menu`, làm `dish_card` trả cả 3 món ≤ 60.000 VND.
4. **BL3**: `"voucher PHOCO10 dùng được cho đơn bao nhiêu"` bị khớp `"cho đơn"` vào luồng `redeem_voucher` hỏi mã đặt bàn thay vì gọi `get_voucher` trả điều kiện đơn tối thiểu `200.000 VND`.
5. **BM5**: Sau khi AI hỏi xác nhận đặt thêm bàn thứ 2, câu xác nhận ngắn `"đúng rồi"` không khớp `_is_confirm_extra_booking_intent` nên rơi về câu chào mặc định, không tạo đơn thứ 2.

---

## Phần B — Sửa bug & Kiểm chứng (Giai đoạn B)

- **NEEDS_MUSE_DECISION**: Không có (cả 5 bug đều rõ ràng theo dữ liệu thật và tiêu chí).
- **File đã sửa**: `ai-service/services/chat_engine.py`, `ai-service/tests/eval_golden.py`, `ai-service/tests/test_chat_and_tools.py`, `ai-service/tests/eval_report.md`, `ai-service/tests/bug_hunt_round11_report.md`.

### Chi tiết 5 bug đã sửa

1. **BJ1** — Root cause: regex `_extract_relative_time_shift_minutes` chỉ bắt `(\d+)\s*(tiếng|giờ|phút)` và bỏ qua phần phút đi kèm. Đã mở rộng regex hỗ trợ `N tiếng M phút` và `N tiếng rưỡi` cho cả lùi và đẩy sớm. Thêm **Golden Case 130** + unit test `test_relative_time_shift_hours_and_minutes`.
2. **BK3** — Root cause: `_detect_unmatched_policy_topic` chưa có topic `outdoor_seating`. Đã bổ sung nhận diện `ngoài trời` / `outdoor` / `sân thượng` / `rooftop` / `ban công` / `vỉa hè` và trả lời rõ chưa có thông tin kèm hotline `0979880454`. Thêm **Golden Case 131**.
3. **BL2** — Root cause: nhánh `search_menu` chỉ trích xuất `budget_max` (`dưới X`), chưa có `budget_min` (`trên X` / `từ X`). Đã bổ sung parse `budget_min` + `strict_over`, lọc `dishes` trước khi phát `dish_card` và gọi LLM. Thêm **Golden Case 132**.
4. **BL3** — Root cause: cụm `"cho đơn"` trong `"voucher PHOCO10 dùng được cho đơn bao nhiêu"` kích hoạt `has_apply_booking_ctx`. Đã thêm `is_voucher_info_query` (`đơn bao nhiêu`, `đơn tối thiểu`, `điều kiện`, `giảm bao nhiêu`, `hạn sử dụng`...) để định tuyến sang `get_voucher`. Thêm **Golden Case 133** + unit test `test_voucher_info_query_calls_get_voucher`.
5. **BM5** — Root cause: `_is_confirm_extra_booking_intent` yêu cầu cụm dài (`"đúng rồi, đặt thêm"`), không nhận câu xác nhận ngắn (`"đúng rồi"`, `"vâng"`, `"ok"`, `"có"`, `"xác nhận"`) khi `pending_extra_booking` đang chờ. Đã bổ sung cờ `has_pending_extra=True` và loại trừ `table_id` của đơn đầu khi chọn bàn cho đơn thứ 2. Thêm **Golden Case 134** + unit test `test_confirm_extra_booking_short_affirmative`.

### Số liệu kiểm chứng sau sửa

- **`py_compile`**: **PASS** (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **206/206 passed, 0 failed** — Công thức kỳ vọng: `198 baseline + 5 golden (Cases 130–134) + 3 unit tests = 206` (`72 unit/integration + 134 golden`).
- **Live eval (`BACKEND_MODE=real`, 134 cases với BE `dev` `de20cd2`)**:
  - Intent+Slots: **133/134 (99.3%)** — **GATE PASSED** (kỳ vọng `129 + 5 = 134`; case rớt duy nhất là **Case 71 — `"quán ở đâu"`** do Groq cooldown).
  - Booking resolution: **52/52 (100.0%)** (`50 + 2` case booking mới: Case 130 & Case 134).
  - Bịa bàn / voucher: **0**
  - Cleanup failures: **0**
  - Cases 130–134: **5/5 PASS**.
- **Re-test 5 case FAIL của Giai đoạn A qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**: **5/5 PASS**
  - **BJ1**: **PASS** — DB `2026-12-21 19:00 CANCELLED` + `2026-12-21 20:30 CONFIRMED` (Bàn 02).
  - **BK3**: **PASS** — Trả rõ chưa có thông tin chỗ ngồi ngoài trời + hotline `0979880454`.
  - **BL2**: **PASS** — Chỉ trả 2 món & 2 `dish_card` (`Bún Chả Hà Nội` 65.000 VND, `Phở Bò Đặc Biệt` 75.000 VND).
  - **BL3**: **PASS** — Gọi `get_voucher`, trả đúng `PHOCO10` giảm `50,000 VND` cho đơn tối thiểu `200,000 VND` + voucher card.
  - **BM5**: **PASS** — T3 `"đúng rồi"` tạo thành công đơn thứ 2 trên **Bàn 01** (khác Bàn 02); DB có 2 đơn `CONFIRMED` (`Bàn 02` & `Bàn 01`).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Server dev**: Đã dừng `ai-service:8000` và `FE:3001`.
