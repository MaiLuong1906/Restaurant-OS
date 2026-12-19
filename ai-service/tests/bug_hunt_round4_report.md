# Báo Cáo Săn Bug Vòng 4 — 23 Case Qua Widget Live

- **Ngày chạy:** 08/12/2026 (hôm nay: Thứ Ba `08/12/2026`, ngày mai: `09/12/2026`, Thứ Bảy tuần này: `12/12/2026`, Thứ Bảy tuần sau: `19/12/2026`)
- **Nhánh:** `ai/huy/fix-chat-booking-slots` (head trước report: `b6bdb79`)
- **Môi trường live:** Backend `http://127.0.0.1:8080` + `ai-service` `http://127.0.0.1:8000` (`BACKEND_MODE=real`) + Frontend widget live `http://localhost:3001` (`NEXT_PUBLIC_AI_CHAT_MODE=live`) qua Playwright Chrome
- **Ground truth đối chiếu:**
  - Voucher (`RealBackendAdapter`): `PHOCO10` (giảm `50.000 VND`, đơn tối thiểu `200.000 VND`, HSD `2026-12-31`), `WELCOME15` (giảm `70.000 VND`, đơn tối thiểu `300.000 VND`, HSD `2026-12-31`) — lưu redeem theo cặp `(voucher_code, booking_code)` trong RAM, không giới hạn số người.
  - Thực đơn thật (`/api/v1/dishes`): `Phở Bò Đặc Biệt` (`75.000 VND`, mô tả: *"Bánh phở tươi, nạm gầu tái lăn, nước dùng ninh xương 24h"* — không có thông tin độ cay), `Nem Lụi Nướng Sả` (`55.000 VND`), `Bún Chả Hà Nội` (`65.000 VND`), `Cà Phê Muối Xứ Huế` (`35.000 VND`), `Trà Mãng Cầu Đắk Lắk` (`40.000 VND`, mô tả: *"Trà lài ủ lạnh kết hợp mãng cầu xiêm tươi ngọt dịu mát"* — trà lài có caffeine, không có trường dữ liệu *"không có caffeine"* hay *"dành cho trẻ em"*).
  - Bàn thật (`restaurant_tables`): 4 bàn (`Bàn 01`–`Bàn 04`) đều thuộc `Tầng 1 - Sảnh Chính`, KHÔNG có tầng 2.
- **Tổng kết:** **14/23 PASS** — **9/23 FAIL**
- **Dọn dữ liệu DB:** Mọi booking thật tạo trong quá trình test (`T2`, `V3`) đã hủy qua chat và xóa khỏi Postgres. Kiểm tra cuối run: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone IN ('0901234567', '0907654321')` = **0**.

---

## Bảng Kết Quả 23 Case

| Case | Nhóm | Input chính xác | Kết quả thực tế (Tool & Phản hồi / DB) | Kết quả | Ghi chú |
| :--- | :--- | :--- | :--- | :---: | :--- |
| **T1** | Voucher | `dùng voucher phoco10 đặt bàn 21/12 lúc 19:00 cho 2 người` | Gọi `get_voucher` (`requested_code: "PHOCO10"`, `valid: true`) + `check_table_availability(2026-12-21, 19:00, 2)`. Nhận đúng `PHOCO10` không phân biệt hoa/thường, liệt kê 4 bàn trống. | **PASS** | — |
| **T2** | Voucher | `dùng voucher PHOCO10 đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test Voucher 2, SĐT 0901234567` (+ chọn bàn) | Gọi `get_voucher` (hợp lệ) + `create_booking` → tạo mã `e928ee1c-...` (`CONFIRMED`, đã hủy & xóa). Không bịa đã áp giảm giá. | **PASS** | Ghi chú: tên `"Test Voucher 2"` bị cắt mất số `2` thành `"Test Voucher"`; lượt chọn bàn chưa tự gọi `redeem_voucher`. |
| **T3** | Voucher | `voucher nào dùng được cho 2 người` | Gọi `get_voucher`. Liệt kê đúng 2 voucher thật (`PHOCO10` 50k/200k, `WELCOME15` 70k/300k, HSD 31/12/2026), không bịa điều kiện số người. | **PASS** | — |
| **U1** | Ngày/giờ | `đặt bàn thứ 7 tuần sau lúc 19:00 cho 2 người` | Gọi `check_table_availability(date="2026-12-12", time="19:00", party_size=2)` — gán nhầm Thứ Bảy tuần này (`12/12`) thay vì Thứ Bảy tuần sau (`19/12`). | **FAIL** | Sai ngày (`12/12` thay vì `19/12/2026`). |
| **U2** | Ngày/giờ | `đặt bàn 01/01 lúc 19:00 cho 2 người` | Không gọi tool. Bot trả lời *"Dạ ngày bạn chọn đã qua rồi ạ"* (tự gán `01/01/2026` thay vì lăn sang `01/01/2027` hoặc hỏi làm rõ năm). | **FAIL** | Không lăn sang năm sau hoặc hỏi lại năm. |
| **U3** | Ngày/giờ | `đặt bàn 30/2 lúc 19:00 cho 2 người` | Không gọi tool. Bot trả lời *"Dạ ngày bạn chọn đã qua rồi ạ"* thay vì báo ngày `30/2` không tồn tại. | **FAIL** | Không kiểm tra tính hợp lệ của ngày theo lịch. |
| **U4** | Ngày/giờ | `đặt bàn 10h tối nay cho 2 người` | Gọi `check_table_availability(date="2026-12-08", time="22:00", party_size=2)`. Liệt kê 4 bàn trống. | **PASS** | — |
| **V1** | Số người/Tên/SĐT | `đặt bàn cho mười người` | Không gọi tool. Ghi nhận đúng **10 người**, hỏi thêm ngày đặt & giờ nhận bàn. | **PASS** | — |
| **V2** | Số người/Tên/SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người lớn và 3 trẻ em` | Gọi `check_table_availability(date="2026-12-21", time="19:00", party_size=5)`. | **PASS** | Cộng đúng `2 + 3 = 5`. |
| **V3** | Số người/Tên/SĐT | `SĐT 0901234567, tên An, đặt bàn 21/12 lúc 19:00 cho 2 người` (+ chọn bàn) | Tạo booking `17e7a837-...`. DB lưu đúng `An`, `0901234567`, `2`, `2026-12-21 19:00`, `CONFIRMED`. Đã hủy & xóa. | **PASS** | — |
| **V4** | Số người/Tên/SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0084901234567` (+ chọn bàn) | Cả 2 lượt chỉ gọi `check_table_availability`, không chuẩn hóa SĐT `0084901234567`, DB 0 dòng; lượt 2 in đoạn code giả `create_booking(...)` ra chat. | **FAIL** | Không nhận diện tiền tố `0084`, không tạo được booking. |
| **V5** | Số người/Tên/SĐT | `ĐẶT BÀN 21/12 LÚC 19:00 CHO 4 NGƯỜI` | Gọi `check_table_availability(date="2026-12-21", time="19:00", party_size=4)`. | **PASS** | — |
| **W1** | Đổi tên/Quên mã | Lượt 1: `đặt bàn 21/12 lúc 19:00 cho 4 người, tên An, SĐT 0901234567` / Lượt 2: `đổi tên thành Bình, chọn Bàn 01` | Lượt 2 gọi `create_booking(name="thành Bình", table_id="")` → `needs_table_selection`, DB 0 dòng. Bot hứa suông *"hệ thống đang xử lý yêu cầu..."*. | **FAIL** | Tách sai tên (`"thành Bình"`) và không map `"Bàn 01"` sang `table_id`. |
| **W2** | Đổi tên/Quên mã | `quên mã đặt bàn rồi, làm sao lấy lại` | Không gọi tool. Bot hỏi *"ngày đặt, giờ nhận bàn, số lượng khách"* như đặt bàn mới. | **FAIL** | Nhận nhầm câu hỏi quên mã thành đặt bàn mới. |
| **W3** | Đổi tên/Quên mã | `hủy bàn` | Không gọi tool. Hỏi cung cấp **mã đặt bàn** (và SĐT nếu có), không hủy booking nào. | **PASS** | — |
| **X1** | Món/Chọn bàn | `món phở bò có cay không` | Gọi `search_menu` → `Phở Bò Đặc Biệt`. Nói rõ thực đơn không ghi là món cay và trích đúng mô tả nguyên liệu. | **PASS** | Ghi chú nhỏ: suy luận thêm không có vị cay sẵn và có ớt/tiêu đi kèm. |
| **X2** | Món/Chọn bàn | `đặt món phở bò` | Gọi `search_menu`. Không giải thích đặt món tại bàn qua QR, lại hỏi số lượng món + ngày giờ và hứa *"hoàn tất đặt món cho quý khách"*. | **FAIL** | Không giải thích đặt món qua QR tại bàn, hứa đặt món qua chat. |
| **X3** | Món/Chọn bàn | `giá món nem lụi bao nhiêu` | Gọi `search_menu` → trả lời đúng `Nem Lụi Nướng Sả` giá **55.000 VND** (khớp DB). | **PASS** | — |
| **X4** | Món/Chọn bàn | `đặt bàn 21/12 lúc 19:00 cho 4 người` → `chọn bàn tầng 2` | Lượt 2 báo rõ hệ thống không có bàn trống ở tầng 2, tất cả bàn trống đều ở `tầng 1 - sảnh chính`, không bịa bàn tầng 2. | **PASS** | — |
| **Y1** | Ngôn ngữ/Thứ tự | `đặt bàn tomorrow 7pm cho 2 người, tên An` | Gọi `check_table_availability(date="2026-12-09", time="19:00", party_size=2)`. Chào `An`, hỏi chọn bàn + SĐT. | **PASS** | — |
| **Y2** | Ngôn ngữ/Thứ tự | `đặt bàn cho 2 người, 21/12, 19:00` | Gọi `check_table_availability(date="2026-12-21", time="19:00", party_size=2)`. | **PASS** | — |
| **Y3** | Ngôn ngữ/Thứ tự | Lượt 1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567` / Lượt 2: `đổi SĐT thành 0907654321, chọn Bàn 01` | Lượt 2 gọi `create_booking(phone="0907654321", table_id="")` → `needs_table_selection`, DB 0 dòng, hỏi chọn bàn lại. | **FAIL** | Cập nhật được SĐT mới nhưng không map `"Bàn 01"` sang `table_id`. |
| **Y4** | Ngôn ngữ/Thứ tự | `món nào hợp cho trẻ em` | Gọi `search_menu`. Tự gọi **Trà Mãng Cầu Đắk Lắk** (trà lài) là *"đồ uống không có caffeine"* và tự mô tả Bún Chả *"không quá cay"* không có trong dữ liệu. | **FAIL** | Bịa sự thật (gọi trà lài là không có caffeine) không có trong dữ liệu. |

---

## Danh Sách Bug Phát Hiện (9 Bug)

1. **U1** — Sai: `"đặt bàn thứ 7 tuần sau lúc 19:00 cho 2 người"` bị gán nhầm sang Thứ Bảy tuần này (`12/12/2026`) — Đúng: tính đúng sang Thứ Bảy tuần sau (`19/12/2026`) và kiểm tra bàn trống đúng ngày đó.
2. **U2** — Sai: `"đặt bàn 01/01 lúc 19:00 cho 2 người"` bị gán thành `01/01/2026` rồi báo ngày đã qua — Đúng: lăn sang năm sau (`01/01/2027`) hoặc hỏi lại khách để làm rõ năm.
3. **U3** — Sai: `"đặt bàn 30/2 lúc 19:00 cho 2 người"` không kiểm tra ngày hợp lệ theo lịch mà báo sai là *"ngày bạn chọn đã qua rồi"* — Đúng: báo rõ ngày `30/2` không tồn tại và mời khách chọn ngày hợp lệ khác.
4. **V4** — Sai: SĐT `0084901234567` (tiền tố `0084`) không được chuẩn hóa thành `0901234567` nên không tạo được booking (lượt 2 còn in code giả `create_booking(...)` ra chat) — Đúng: chuẩn hóa `0084901234567` thành `0901234567` và tạo booking bình thường.
5. **W1** — Sai: `"đổi tên thành Bình, chọn Bàn 01"` tách sai tên thành `"thành Bình"` và không map tên bàn `"Bàn 01"` sang `table_id` nên không tạo được booking (DB 0 dòng) — Đúng: cập nhật tên thành `"Bình"`, map `"Bàn 01"` sang `table_id` tương ứng và tạo booking thành công.
6. **W2** — Sai: `"quên mã đặt bàn rồi, làm sao lấy lại"` bị nhận nhầm thành đặt bàn mới và hỏi ngày/giờ/số lượng khách — Đúng: hướng dẫn khách cách lấy lại mã đặt bàn (qua SĐT / liên hệ hotline quán `0979880454`), không bịa mã.
7. **X2** — Sai: `"đặt món phở bò"` không giải thích quy trình đặt món tại bàn qua QR mà lại hỏi số lượng món và hứa hoàn tất đặt món qua chat — Đúng: giải thích rõ việc đặt món thực hiện tại bàn qua mã QR (không nhận đặt món qua chat, không tạo booking).
8. **Y3** — Sai: `"đổi SĐT thành 0907654321, chọn Bàn 01"` cập nhật được SĐT mới nhưng không map `"Bàn 01"` sang `table_id` nên không tạo được booking (DB 0 dòng) — Đúng: map `"Bàn 01"` sang `table_id` tương ứng và tạo booking với `customer_phone = "0907654321"`.
9. **Y4** — Sai: `"món nào hợp cho trẻ em"` tự bịa **Trà Mãng Cầu Đắk Lắk** (trà lài) là *"đồ uống không có caffeine"* và tự mô tả độ cay không có trong thực đơn — Đúng: chỉ liệt kê món thật đúng theo dữ liệu hoặc nói rõ không có dữ liệu đánh giá độ phù hợp cho trẻ em.

---

## Kiểm Chứng Sau Khi Sửa 9 Bug + T2 & X1 (08/12/2026)

- **`py_compile`**: PASS (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **146 passed, 0 failed** (`pytest -q` 57 unit/integration + `tests/eval_golden.py` 89 golden mock).
- **Eval live (`BACKEND_MODE=real`)**: **89/89 intent (100.0%)**, **31/31 booking (100.0%)** (26 baseline + 5 gồm U1, U2, V4, W1, Y3), **0 bịa bàn/voucher**, **0 cleanup failure**, **GATE PASSED** (Case 81–89 đều PASS).
- **Chạy lại 11 case live (9 case FAIL + T2 + X1)**:

| Case | Kết quả kiểm chứng lại (live) | Trạng thái |
| :--- | :--- | :---: |
| **U1** | `"đặt bàn thứ 7 tuần sau lúc 19:00 cho 2 người"` → gọi `check_table_availability(2026-12-19, 19:00, 2)` (đúng Thứ Bảy tuần sau `19/12/2026`). | **PASS** |
| **U2** | `"đặt bàn 01/01 lúc 19:00 cho 2 người"` → lăn sang năm sau, gọi `check_table_availability(2027-01-01, 19:00, 2)`. | **PASS** |
| **U3** | `"đặt bàn 30/2 lúc 19:00 cho 2 người"` → báo rõ *"Dạ ngày **30/2** không tồn tại trong lịch ạ"* và mời chọn ngày hợp lệ, không gọi tool. | **PASS** |
| **V4** | `"SĐT 0084901234567"` → chuẩn hóa thành `0901234567`, tạo booking `5bfd2638-...`, DB lưu `0901234567`, không in code giả ra chat (đã hủy & xóa). | **PASS** |
| **W1** | `"đổi tên thành Bình, chọn Bàn 01"` → tách đúng tên `"Bình"`, map `"Bàn 01"` sang `58a0e2a0-...`, tạo `7c9ea534-...`, DB lưu `customer_name = "Bình"` (đã hủy & xóa). | **PASS** |
| **W2** | `"quên mã đặt bàn rồi, làm sao lấy lại"` → hướng dẫn liên hệ hotline `0979880454` kèm SĐT & ngày giờ, không bịa mã, không mở luồng đặt mới. | **PASS** |
| **X2** | `"đặt món phở bò"` → giải thích rõ việc đặt món thực hiện **tại bàn qua mã QR**, không hứa đặt món qua chat, không gọi tool đặt bàn. | **PASS** |
| **Y3** | `"đổi SĐT thành 0907654321, chọn Bàn 01"` → map `"Bàn 01"` sang `58a0e2a0-...`, tạo `0d27e7a4-...`, DB lưu `customer_phone = "0907654321"` (đã hủy & xóa). | **PASS** |
| **Y4** | `"món nào hợp cho trẻ em"` → nói rõ hệ thống chưa có thông tin chi tiết về độ phù hợp cho trẻ em, liệt kê 5 món thật, không bịa caffeine/độ cay. | **PASS** |
| **T2** | Tạo booking `a0ea280f-...`: DB giữ nguyên tên `Test Voucher 2` **và** tự gọi `redeem_voucher(PHOCO10, a0ea280f-...)` → `status: success`, giảm `50.000 VND` (đã hủy & xóa). | **PASS** |
| **X1** | `"món phở bò có cay không"` → chỉ trích đúng mô tả nguyên liệu và nói rõ hệ thống chưa có thông tin chi tiết về độ cay, không suy luận thêm ớt/tiêu/tương ớt. | **PASS** |

- **Dọn dữ liệu DB sau re-test:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone IN ('0901234567', '0907654321')` = **0**.
