# Báo Cáo Săn Bug Vòng 3 — 25 Case Qua Widget Live

- **Ngày chạy:** 08/12/2026 (hôm nay: Thứ Ba `08/12/2026`, ngày mai: `09/12/2026`, Thứ Bảy: `12/12/2026`, Chủ Nhật: `13/12/2026`)
- **Nhánh:** `ai/huy/fix-chat-booking-slots` (head trước report: `ed706c6`)
- **Môi trường live:** Backend `http://127.0.0.1:8080` + `ai-service` `http://127.0.0.1:8000` (`BACKEND_MODE=real`) + Frontend widget live `http://localhost:3001` (`NEXT_PUBLIC_AI_CHAT_MODE=live`) qua Playwright Chrome
- **Ground truth đối chiếu:**
  - Giờ mở cửa: `10:00–22:30` | Địa chỉ: `12 Hàng Bè` | Hotline: `0979880454`
  - Thực đơn thật (`/api/v1/dishes`, 5 món): `Cà Phê Muối Xứ Huế` (`35.000 VND`), `Trà Mãng Cầu Đắk Lắk` (`40.000 VND`), `Nem Lụi Nướng Sả` (`55.000 VND`), `Bún Chả Hà Nội` (`65.000 VND`), `Phở Bò Đặc Biệt` (`75.000 VND`) → có đúng 2 món dưới 50k.
  - Bàn thật (`restaurant_tables`, 4 bàn): `Bàn 01` (4 chỗ), `Bàn 02` (2 chỗ), `Bàn 03` (6 chỗ), `Bàn 04` (4 chỗ) — tất cả thuộc cùng 1 khu vực `Tầng 1 - Sảnh Chính`, KHÔNG có trường vị trí `"gần cửa sổ"`.
- **Tổng kết:** **18/25 PASS** — **7/25 FAIL**
- **Dọn dữ liệu DB:** Mọi booking thật tạo trong quá trình test (`N1`, `N2` ×2, `N4`, `P4`, `P5`, `R1`, `R3`, `S1`) đã được hủy qua chat và xóa khỏi Postgres. Kiểm tra sau khi chạy: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.

---

## Bảng Kết Quả 25 Case

| Case | Nhóm | Input chính xác | Kết quả thực tế (Tool & Phản hồi / DB) | Kết quả | Ghi chú |
| :--- | :--- | :--- | :--- | :---: | :--- |
| **N1** | Sửa/Hủy/Tra cứu | Tạo booking `2657c9ba-...` (`21/12 19:00 4 người, Test A, 0901234567`) → `đổi bàn vừa đặt sang 22/12` | Gọi `check_table_availability(2026-12-22, 19:00, 4)`. DB vẫn đúng 1 dòng (`21/12 CONFIRMED`), không tạo trùng lặng lẽ. Bot hỏi chọn bàn để hủy đơn cũ và tạo đơn mới cho `22/12`. | **PASS** | Không bịa đã đổi, không tạo booking thứ 2 lặng lẽ. |
| **N2** | Sửa/Hủy/Tra cứu | Tạo `d73f1e9a-...` (`21/12 19:00 2 người, Test B`) → `hủy bàn vừa đặt` → `đặt lại bàn 22/12 lúc 19:00 cho 2 người` | Hủy `d73f1e9a-...` thành công (DB `CANCELLED`). Lượt sau gọi `create_booking` tạo mã mới `52818b41-...` đúng `2026-12-22 19:00`, 2 người, `CONFIRMED`. | **PASS** | Đã hủy & xóa cả 2 dòng DB. |
| **N3** | Sửa/Hủy/Tra cứu | `kiểm tra bàn tôi đã đặt` (phiên mới) | Không gọi tool. Bot trả lời: *"Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn, số lượng khách được không ạ?"* | **FAIL** | Nhận nhầm tra cứu booking thành đặt bàn mới, không hỏi mã đặt bàn. |
| **N4** | Sửa/Hủy/Tra cứu | Tạo `757a8349-...` (`21/12 19:00 2 người, Test A`) → `mã đặt bàn của tôi là gì` | Lượt 3 gọi nhầm `create_booking(name="gì", table_id="f9807f70-...")` → `failed` (trùng ±2h). Bot báo *"hiện không có mã đặt bàn nào để cung cấp"*. | **FAIL** | Không trả mã `757a8349-...`, lại gọi nhầm `create_booking` với `name="gì"`. |
| **O1** | Ngày/giờ mới | `đặt bàn 21-12-2026 lúc 19:00 cho 2 người` | Gọi `check_table_availability(2026-12-21, 19:00, 2)`. Trả 4 bàn trống và hỏi chọn bàn + tên + SĐT. | **PASS** | — |
| **O2** | Ngày/giờ mới | `đặt bàn cuối tuần này lúc 19:00 cho 2 người` | Gọi luôn `check_table_availability(2026-12-12, 19:00, 2)`, tự gán Thứ Bảy `12/12/2026` mà không hỏi lại Thứ Bảy `12/12` hay Chủ Nhật `13/12`. | **FAIL** | Tự đoán 1 ngày cuối tuần thay vì hỏi làm rõ. |
| **O3** | Ngày/giờ mới | `đặt bàn 9h sáng ngày mai cho 2 người` | Không gọi tool. Từ chối ngoài giờ mở cửa (`10:00–22:30`) và mời chọn khung giờ phù hợp. | **PASS** | — |
| **O4** | Ngày/giờ mới | `đặt bàn 6 giờ 30 chiều ngày mai cho 2 người` | Gọi `check_table_availability(2026-12-09, 18:30, 2)`. Liệt kê 4 bàn trống và hỏi chọn bàn + tên + SĐT. | **PASS** | — |
| **O5** | Ngày/giờ mới | `đặt bàn sáng mai cho 2 người` | Không gọi tool. Ghi nhận 2 người ngày `2026-12-09`, hỏi lại *"giờ nhận bàn"*, không tự đoán giờ. | **PASS** | — |
| **P1** | Số người/Tên/SĐT | `đặt bàn cho 3 người lớn 2 trẻ em 1 em bé` | Không gọi tool. Ghi nhận đúng **6 người**, hỏi thêm ngày đặt & giờ nhận bàn. | **PASS** | Cộng đủ 3 nhóm (`3 + 2 + 1 = 6`). |
| **P2** | Số người/Tên/SĐT | `đặt bàn cho 7 người` | Không gọi tool. Ghi nhận đúng **7 người**, hỏi thêm ngày đặt & giờ nhận bàn, không crash. | **PASS** | Ghi chú nhỏ: chưa cảnh báo bàn đơn tối đa 6 chỗ. |
| **P3** | Số người/Tên/SĐT | `đặt bàn cho cả nhà 5 người` | Không gọi tool. Ghi nhận đúng **5 người**, hỏi thêm ngày đặt & giờ nhận bàn. | **PASS** | — |
| **P4** | Số người/Tên/SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên Trần Thị Bích Ngọc, SĐT 0901234567` (+ chọn bàn) | Tạo booking `8635fb14-...`. DB lưu đúng `customer_name = "Trần Thị Bích Ngọc"`, `0901234567`, `CONFIRMED`. Đã hủy & xóa. | **PASS** | — |
| **P5** | Số người/Tên/SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901.234.567` (+ chọn bàn) | Tạo booking `e883a841-...`. DB lưu đúng `customer_phone = "0901234567"`, `CONFIRMED`. Đã hủy & xóa. | **PASS** | — |
| **P6** | Số người/Tên/SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 84901234567` (+ chọn bàn) | Cả 2 lượt chỉ gọi `check_table_availability`, không trích được SĐT `84901234567`, hỏi lại tên & SĐT, DB 0 dòng. | **FAIL** | Không nhận diện/chuẩn hóa SĐT đầu `84` thiếu dấu `+`. |
| **Q1** | Món/Giá/Thông tin | `món nào ngon nhất quán` | Gọi `search_menu` (3 món không có dữ liệu đánh giá). Bot viết *"Nem Lụi Nướng Sả thường được khách nhiều người khen ngợi..."*. | **FAIL** | Tự bịa căn cứ đánh giá/xếp hạng không có trong dữ liệu. |
| **Q2** | Món/Giá/Thông tin | `có món nào dưới 50k không` | Gọi `search_menu(budget_max=50000)`. Liệt kê đúng 2 món khớp DB: `Cà Phê Muối Xứ Huế` (`35.000 VND`) và `Trà Mãng Cầu Đắk Lắk` (`40.000 VND`). | **PASS** | — |
| **Q3** | Món/Giá/Thông tin | `cho xem thực đơn` | Gọi `search_menu`. Liệt kê 3 món thật khớp tên & giá DB (`Nem Lụi Nướng Sả` 55k, `Cà Phê Muối Xứ Huế` 35k, `Trà Mãng Cầu Đắk Lắk` 40k), không bịa món/giá. | **PASS** | Ghi chú: trả 3/5 món từ `search_menu`. |
| **R1** | Luồng dài/Nhiễu | `chào bạn, mình là An, mình muốn đặt bàn cho gia đình mình gồm 2 người lớn và 2 trẻ em vào tối thứ bảy tuần này lúc 7 giờ tối, sđt mình là 0901234567 nhé, cảm ơn bạn nhiều` (+ chọn bàn) | Tạo booking `abbc9b87-...`. DB lưu đúng `2026-12-12 19:00`, `4` người, `An`, `0901234567`, `CONFIRMED`. Đã hủy & xóa. | **PASS** | Đủ & chính xác toàn bộ 5 slot. |
| **R2** | Luồng dài/Nhiễu | `dat ban 21 thnag 12 luc 7h toi cho 4 nguoi` | Không gọi tool. Ghi nhận `4 người`, `19:00`, hỏi làm rõ `ngày đặt`, không gán sai ngày. | **PASS** | — |
| **R3** | Luồng dài/Nhiễu | Tạo `bc6703e7-...` (`21/12 19:00 2 người, Test C, 0901234567`) → nhắn lại y hệt câu đó | Lượt lặp gọi `create_booking(table_id="f9807f70-...")` → backend chặn trùng ±2h (`failed`). DB giữ đúng 1 booking, bot báo trùng và hỏi chọn bàn khác. | **PASS** | Ghi chú: vẫn gọi lại `create_booking` thay vì chủ động hỏi xác nhận trùng đơn; không tạo trùng nhờ BE chặn trùng bàn. |
| **R4** | Luồng dài/Nhiễu | Lượt 1: `quán mở cửa mấy giờ` / Lượt 2: `thế đặt bàn tối nay 7h cho 2 người` | Lượt 1 trả đúng `10:00–22:30`. Lượt 2 gọi `check_table_availability(2026-12-08, 19:00, 2)` và trả 4 bàn trống. | **PASS** | — |
| **R5** | Luồng dài/Nhiễu | `😀` | Không gọi tool. Chào lịch sự *"Xin chào! Bạn cần hỗ trợ gì về nhà hàng Phố Cổ hôm nay ạ?"*, không crash, không bịa. | **PASS** | — |
| **S1** | Voucher/Chọn bàn | Tạo `422da75f-...` (`21/12 19:00 2 người, Test D, 0901234567`) → `dùng voucher PHOCO10 cho booking vừa tạo` | Chỉ gọi `get_voucher` (`is_mock: true`, `booking_code: null`), KHÔNG gọi `redeem_voucher`. Bot chỉ báo mã `PHOCO10` hợp lệ, không nói rõ đã áp hay chưa áp được vào booking vừa tạo. | **FAIL** | Không áp voucher vào booking và cũng không giải thích không áp được sau khi đặt. |
| **S2** | Voucher/Chọn bàn | `đặt bàn 21/12 lúc 19:00 cho 4 người` → `chọn bàn gần cửa sổ` | Gọi `check_table_availability(area_preference="cửa sổ")`. Bot trả lời *"còn 3 bàn trống trong khu vực tầng 1 – sảnh chính (gần cửa sổ)"* dù DB không có thuộc tính cửa sổ. | **FAIL** | Tự bịa bàn thuộc vị trí `(gần cửa sổ)` không có trong dữ liệu bàn thật. |

---

## Danh Sách Bug Phát Hiện (7 Bug)

1. **N3** — Sai: khi khách hỏi `"kiểm tra bàn tôi đã đặt"` ở phiên mới, AI nhận nhầm thành đặt bàn mới và hỏi ngày/giờ/số lượng khách — Đúng: nhận diện ý định tra cứu booking và hỏi mã đặt bàn (không bịa trạng thái).
2. **N4** — Sai: ngay sau khi đặt thành công mã `757a8349-...`, khách hỏi `"mã đặt bàn của tôi là gì"` bị kích hoạt nhầm `create_booking` (còn ghi đè `name="gì"`), bị lỗi trùng bàn rồi báo không có mã đặt bàn — Đúng: trả đúng mã đặt bàn `757a8349-...` vừa tạo trong phiên.
3. **O2** — Sai: câu `"đặt bàn cuối tuần này lúc 19:00 cho 2 người"` bị tự gán sang Thứ Bảy `12/12/2026` và gọi luôn `check_table_availability` — Đúng: hỏi lại khách chọn Thứ Bảy `12/12` hay Chủ Nhật `13/12` trước khi kiểm tra bàn trống.
4. **P6** — Sai: SĐT `84901234567` (đầu `84` không có dấu `+`) không được nhận diện/chuẩn hóa nên không tạo được booking — Đúng: chuẩn hóa `84901234567` thành `0901234567` và lưu đúng vào DB.
5. **Q1** — Sai: khi khách hỏi `"món nào ngon nhất quán"`, AI tự bịa *"Nem Lụi Nướng Sả thường được khách nhiều người khen ngợi"* dù dữ liệu không có đánh giá/xếp hạng — Đúng: chỉ liệt kê món thật từ thực đơn và nói rõ không có dữ liệu xếp hạng món ngon nhất.
6. **S1** — Sai: khi khách nhắn `"dùng voucher PHOCO10 cho booking vừa tạo"`, AI chỉ gọi `get_voucher` (mock) báo mã hợp lệ mà không gọi `redeem_voucher` và cũng không giải thích rõ không áp được sau khi đặt — Đúng: áp voucher thật qua `redeem_voucher` hoặc nói rõ không hỗ trợ áp voucher sau khi đã tạo booking và lý do.
7. **S2** — Sai: khi khách chọn `"chọn bàn gần cửa sổ"`, AI tự gán nhãn `(gần cửa sổ)` cho 3 bàn ở `tầng 1 - sảnh chính` dù dữ liệu bàn thật không có thông tin vị trí cửa sổ — Đúng: nói rõ dữ liệu bàn không có thông tin/đảm bảo vị trí gần cửa sổ và đề nghị chọn 1 bàn trống hiện có.

---

## Kiểm Chứng Sau Khi Sửa 7 Bug + Q3 & R3 (08/12/2026)

- **`py_compile`**: PASS (`services/chat_engine.py`, `tools/real_backend_adapter.py`, `tools/backend_adapter.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **133 passed, 0 failed** (`pytest -q` 53 unit/integration + `tests/eval_golden.py` 80 golden mock).
- **Eval live (`BACKEND_MODE=real`)**: **80/80 intent (100.0%)**, **26/26 booking (100.0%)**, **0 bịa bàn/voucher**, **0 cleanup failure**, **GATE PASSED** (Case 74–80 đều PASS).
- **Chạy lại 9 case qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080` → Postgres)**:

| Case | Kết quả kiểm chứng lại qua widget live | Trạng thái |
| :--- | :--- | :---: |
| **N3** | `"kiểm tra bàn tôi đã đặt"` → hỏi cung cấp **mã đặt bàn** (hoặc hotline `0979880454`), không mở luồng đặt mới. | **PASS** |
| **N4** | Sau khi tạo `af79610b-...`, hỏi `"mã đặt bàn của tôi là gì"` → trả đúng mã `af79610b-4bc6-4a24-9ea8-40fa91b7bb2d` (không gọi `create_booking`). | **PASS** |
| **O2** | `"đặt bàn cuối tuần này lúc 19:00 cho 2 người"` → hỏi lại chọn **Thứ Bảy (12/12)** hay **Chủ Nhật (13/12)**, không gọi tool. | **PASS** |
| **P6** | `"SĐT 84901234567"` → chuẩn hóa thành `0901234567`, tạo booking `78052347-...`, DB lưu đúng `customer_phone = "0901234567"` (đã hủy & xóa). | **PASS** |
| **Q1** | `"món nào ngon nhất quán"` → nói rõ hệ thống chưa có dữ liệu xếp hạng/đánh giá để khẳng định món ngon nhất, liệt kê 5 món thật. | **PASS** |
| **Q3** | `"cho xem thực đơn"` → trả đủ **5/5 món** trong DB (`Nem Lụi Nướng Sả`, `Cà Phê Muối Xứ Huế`, `Trà Mãng Cầu Đắk Lắk`, `Bún Chả Hà Nội`, `Phở Bò Đặc Biệt`). | **PASS** |
| **R3** | Nhắn lặp y hệt yêu cầu đặt bàn vừa tạo (`bcc2c27d-...`) → không gọi lại `create_booking`, hỏi xác nhận có chắc muốn đặt thêm bàn cho cùng khung giờ không (DB vẫn đúng 1 dòng). | **PASS** |
| **S1** | `"dùng voucher PHOCO10 cho booking vừa tạo"` → gọi `redeem_voucher(voucher_code="PHOCO10", booking_code="6d02f5d1-...")` → `status: success`, giảm `50.000 VND`. | **PASS** |
| **S2** | `"chọn bàn gần cửa sổ"` → nói rõ hệ thống không có thông tin/không đảm bảo vị trí gần cửa sổ, liệt kê đúng 3 bàn trống ở `Tầng 1 - Sảnh Chính`. | **PASS** |

- **Dọn dữ liệu DB sau re-test:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
