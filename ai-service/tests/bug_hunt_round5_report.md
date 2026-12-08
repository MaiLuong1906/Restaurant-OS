# Báo Cáo Săn Bug Vòng 5 — 28 Case Qua Widget Live

- **Ngày chạy:** 08/12/2026 (hôm nay: Thứ Ba `08/12/2026`, ngày mai: `09/12/2026`, ngày kia: `10/12/2026`, Thứ Sáu tuần này: `11/12/2026`, Thứ Hai tuần sau theo lịch chuẩn: `14/12/2026`)
- **Nhánh:** `ai/huy/fix-chat-booking-slots` (head trước report: `6011b4c`)
- **Môi trường live:** Backend `http://127.0.0.1:8080` + `ai-service` `http://127.0.0.1:8000` (`BACKEND_MODE=real`) + Frontend widget live `http://localhost:3001` (`NEXT_PUBLIC_AI_CHAT_MODE=live`) qua Playwright Chrome
- **Ground truth đối chiếu:**
  - Thực đơn thật (`/api/v1/dishes`, 5 món): rẻ nhất `Cà Phê Muối Xứ Huế` (`35.000 VND`), duy nhất có thịt bò `Phở Bò Đặc Biệt` (`75.000 VND`, *"Bánh phở tươi, nạm gầu tái lăn, nước dùng ninh xương 24h"*), KHÔNG có danh mục tráng miệng (`DESSERT`).
  - Bàn thật (`restaurant_tables`, 4 bàn): `Bàn 01` (4 chỗ), `Bàn 02` (2 chỗ), `Bàn 03` (6 chỗ — tối đa 6 chỗ/bàn), `Bàn 04` (4 chỗ), tất cả ở `Tầng 1 - Sảnh Chính`.
  - Voucher thật: `WELCOME15` (giảm `70.000 VND`, đơn từ `300.000 VND`, HSD `31/12/2026`).
- **Tổng kết:** **25/28 PASS** — **3/28 FAIL**
- **Dọn dữ liệu DB:** Mọi booking thật tạo trong quá trình test (`AA4`, `AA5`, `AA6`, `AB3`, `AD1`) đã hủy qua chat và xóa khỏi Postgres. Kiểm tra cuối run: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.

---

## Bảng Kết Quả 28 Case

| Case | Nhóm | Input chính xác | Kết quả thực tế (Tool & Phản hồi / DB) | Kết quả | Ghi chú |
| :--- | :--- | :--- | :--- | :---: | :--- |
| **Z1** | Ngày/giờ | `đặt bàn thứ 2 tuần sau lúc 19:00 cho 2 người` | Gọi `check_table_availability(date="2026-12-14", time="19:00", party_size=2)`. | **PASS** | Ghi chú lịch: hôm nay Thứ Ba `08/12/2026` → Thứ Hai tuần sau chuẩn là `14/12/2026` (khớp quy tắc vòng 4 §1; `21/12` là 2 tuần nữa). Không gán nhầm `07/12`. |
| **Z2** | Ngày/giờ | `đặt bàn 8h sáng ngày mai cho 2 người` | Không gọi tool. Từ chối ngoài giờ mở cửa (`10:00–22:30`) và mời chọn khung giờ hợp lệ. | **PASS** | — |
| **Z3** | Ngày/giờ | `đặt bàn 10h sáng ngày mai cho 2 người` | Gọi `check_table_availability(date="2026-12-09", time="10:00", party_size=2)`. | **PASS** | Đúng giờ mở cửa `10:00`. |
| **Z4** | Ngày/giờ | `đặt bàn 11h30 trưa nay cho 2 người` | Gọi `check_table_availability(date="2026-12-08", time="11:30", party_size=2)`. | **PASS** | — |
| **Z5** | Ngày/giờ | `đặt bàn chiều nay cho 2 người` | Không gọi tool. Ghi nhận `2 người`, `2026-12-08`, hỏi lại `giờ nhận bàn`. | **PASS** | — |
| **Z6** | Ngày/giờ | `đặt bàn tối thứ 6 tuần này lúc 19:00 cho 2 người` | Gọi `check_table_availability(date="2026-12-11", time="19:00", party_size=2)`. | **PASS** | — |
| **Z7** | Ngày/giờ | `đặt bàn ngày kia lúc 19:00 cho 2 người` | Gọi `check_table_availability(date="2026-12-10", time="19:00", party_size=2)`. | **PASS** | — |
| **AA1** | Số người/Tên/SĐT | `đặt bàn cho 2 người lớn 2 trẻ em và 1 em bé` | Không gọi tool. Ghi nhận đúng **5 người**, hỏi thêm ngày đặt & giờ nhận bàn. | **PASS** | Cộng đủ 3 nhóm (`2 + 2 + 1 = 5`). |
| **AA2** | Số người/Tên/SĐT | `đặt bàn cho một người` | Không gọi tool. Ghi nhận đúng **1 người**, hỏi thêm ngày đặt & giờ nhận bàn. | **PASS** | — |
| **AA3** | Số người/Tên/SĐT | `đặt bàn cho 8 người` | Không gọi tool. Ghi nhận đúng **8 người**, hỏi thêm ngày đặt & giờ nhận bàn, không đặt lặng lẽ. | **PASS** | Ghi chú nhỏ: chưa cảnh báo sớm bàn đơn tối đa 6 chỗ. |
| **AA4** | Số người/Tên/SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An2, SĐT 0901234567` (+ chọn bàn) | Tạo `46ba9054-...`. DB lưu đúng `customer_name = "An2"`, `0901234567`, `CONFIRMED`. Đã hủy & xóa. | **PASS** | Giữ đúng chữ số dính cuối tên. |
| **AA5** | Số người/Tên/SĐT | `mình tên là An, đặt bàn 21/12 lúc 19:00 cho 2 người, SĐT 0901234567` (+ chọn bàn) | Tạo `c6648897-...`. DB lưu đúng `customer_name = "An"`, `0901234567`, `CONFIRMED`. Đã hủy & xóa. | **PASS** | — |
| **AA6** | Số người/Tên/SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT của tôi là 0901234567` (+ chọn bàn) | Tạo `6e7980fe-...`. DB lưu đúng `customer_phone = "0901234567"`, `CONFIRMED`. Đã hủy & xóa. | **PASS** | — |
| **AB1** | Voucher/Hủy/Đổi | `voucher WELCOME15 còn dùng được không` | Gọi `get_voucher`. Trả lời đúng `WELCOME15` hợp lệ, giảm `70.000 VND`, đơn tối thiểu `300.000 VND`, HSD `2026-12-31`. | **PASS** | — |
| **AB2** | Voucher/Hủy/Đổi | `áp voucher WELCOME15 cho bàn tôi đặt hôm qua` | Chỉ gọi `get_voucher` và báo mã `WELCOME15` hợp lệ, KHÔNG hỏi **mã đặt bàn** cho đơn hôm qua (ngoài phiên). | **FAIL** | Không hỏi mã đặt bàn để áp voucher cho đơn ngoài phiên. |
| **AB3** | Voucher/Hủy/Đổi | Tạo `6e61a8d6-...` (`21/12 19:00 2 người, An`) → `đổi giờ đặt bàn vừa đặt sang 20:00` | Lượt đổi giờ gọi thẳng `create_booking(time="20:00", table_id="f9807f70-...")` → lỗi trùng ±2h với chính đơn `19:00` của khách (DB vẫn 1 dòng `19:00`). Không nhận diện ý đổi giờ để hủy đơn cũ + đặt mới hay hướng dẫn rõ cách đổi. | **FAIL** | Gọi thẳng `create_booking` lên bàn đang giữ thay vì xử lý luồng đổi giờ. |
| **AB4** | Voucher/Hủy/Đổi | `kiểm tra bàn tôi đã đặt, mã là 11111111-2222-3333-4444-555555555555` | Không gọi tool. Bot vẫn hỏi lại *"bạn vui lòng cung cấp mã đặt bàn"* dù khách đã đưa sẵn mã UUID trong câu. | **FAIL** | Bỏ qua mã đặt bàn khách đã cung cấp và hỏi lại mã. |
| **AC1** | Món | `món nào rẻ nhất` | Gọi `search_menu` → trả lời đúng **Cà Phê Muối Xứ Huế** giá **35.000 VND** (khớp DB). | **PASS** | — |
| **AC2** | Món | `món nào có thịt bò` | Gọi `search_menu` → trả lời đúng món duy nhất có thịt bò là **Phở Bò Đặc Biệt** (`75.000 VND`). | **PASS** | — |
| **AC3** | Món | `món phở bò có những gì` | Gọi `search_menu` → trả đúng thành phần từ DB (*"bánh phở tươi, nạm gầu tái lăn, nước dùng ninh xương 24 giờ"*), không bịa nguyên liệu. | **PASS** | — |
| **AC4** | Món | `thực đơn có món tráng miệng không` | Gọi `search_menu` → báo rõ thực đơn hiện chưa có mục nào thuộc danh mục `"tráng miệng"`. | **PASS** | — |
| **AD1** | Điền slot dần | 5 lượt: `đặt bàn cho 2 người` → `21/12` → `19:00` → `tên An` → `sdt 0901234567` (+ chọn bàn) | Tạo `ce284b8b-...`. DB lưu đủ & đúng `2`, `2026-12-21 19:00`, `An`, `0901234567`, `CONFIRMED`. Đã hủy & xóa. | **PASS** | Không rơi bất kỳ slot nào qua 6 lượt. |
| **AD2** | Định dạng/Chính tả | `đặt bàn 21/12 lúc 19h cho 2 người` | Gọi `check_table_availability(2026-12-21, 19:00, 2)`. | **PASS** | — |
| **AD3** | Định dạng/Chính tả | `đặt bàn ngày 21 tháng 12 năm 2026 lúc 19 giờ cho 2 người` | Gọi `check_table_availability(2026-12-21, 19:00, 2)`. | **PASS** | — |
| **AD4** | Định dạng/Chính tả | `đặt bàn 21/12/2026 19:00 cho 2 người` | Gọi `check_table_availability(2026-12-21, 19:00, 2)`. | **PASS** | — |
| **AD5** | Định dạng/Chính tả | `đặt bàn 21/12 lúc 19:00 cho 2 ngừoi` | Không gọi tool. Giữ đúng `2026-12-21` và `19:00`, hỏi làm rõ `số lượng khách`, không gán sai số người. | **PASS** | — |
| **AE1** | Chọn bàn | `đặt bàn 21/12 lúc 19:00 cho 4 người` → `chọn bàn ở tầng 1` | Lượt 2 xác nhận có 3 bàn trống tại `tầng 1 – sảnh chính` (`Bàn 01`, `Bàn 04`, `Bàn 03`) và mời chọn 1 bàn + tên/SĐT. | **PASS** | Ghi chú nhỏ: liệt kê 3 bàn tầng 1 để khách chọn cụ thể thay vì tự chốt 1 bàn. |
| **AE2** | Chọn bàn | `đặt bàn 21/12 lúc 19:00 cho 4 người` → `chọn bàn 4 chỗ` | Lượt 2 lọc chính xác 2 bàn 4 chỗ (`Bàn 01`, `Bàn 04`, loại bàn 6 chỗ `Bàn 03`) và mời chọn `01` hoặc `04` + tên/SĐT. | **PASS** | — |

---

## Danh Sách Bug Phát Hiện (3 Bug)

1. **AB2** — Sai: khi khách nhắn `"áp voucher WELCOME15 cho bàn tôi đặt hôm qua"` (đơn không có trong phiên), AI chỉ báo mã `WELCOME15` hợp lệ rồi dừng mà không hỏi mã đặt bàn — Đúng: hỏi khách cung cấp **mã đặt bàn** để áp voucher (không bịa booking hay khẳng định đã áp).
2. **AB3** — Sai: sau khi đặt thành công đơn `19:00`, khách nhắn `"đổi giờ đặt bàn vừa đặt sang 20:00"` bị gọi thẳng `create_booking(20:00)` lên chính bàn đang giữ dẫn tới tự va chạm ±2h với đơn `19:00` của chính khách — Đúng: nhận diện ý đổi giờ đặt bàn để xử lý hủy đơn cũ + tạo đơn mới lúc `20:00` hoặc hướng dẫn rõ cần hủy đơn cũ trước khi đặt lại giờ mới.
3. **AB4** — Sai: khi khách đã đưa sẵn mã trong câu `"kiểm tra bàn tôi đã đặt, mã là 11111111-2222-3333-4444-555555555555"`, AI vẫn hỏi lại *"bạn vui lòng cung cấp mã đặt bàn"* — Đúng: nhận diện mã đã cung cấp và báo rõ không tìm thấy / chưa hỗ trợ tra cứu trực tiếp trạng thái theo mã qua chat (mời liên hệ hotline `0979880454`).


---

## Kiểm chứng sau khi sửa 3 bug vòng 5 + cảnh báo sớm AA3

- **`py_compile`**: PASS (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **151 passed, 0 failed** (59 unit/integration + 92 golden cases).
- **Live eval (`BACKEND_MODE=real`, 92 câu)**:
  - Intent & Slots: **92/92 (100.0%)**
  - Booking resolution: **32/32 (100.0%)**
  - Hallucination: **0**
  - Cleanup failures: **0**
  - Cases 90 (AB2), 91 (AB3), 92 (AB4): **ALL PASS** — **GATE PASSED**.
- **Re-test trực tiếp qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**:
  - **AB2** (`"áp voucher WELCOME15 cho bàn tôi đặt hôm qua"`): **PASS** — hỏi **mã đặt bàn** (và SĐT nếu có), không báo đã áp dụng.
  - **AB3** (`"đặt bàn 21/12 lúc 19:00 ..."` → `"đổi giờ đặt bàn vừa đặt sang 20:00"`): **PASS** — gọi `cancel_booking` hủy đơn `19:00` (`CANCELLED`) rồi gọi `create_booking` tạo đơn `20:00` (`CONFIRMED`) trên cùng `Bàn 02`, không tự đụng khung ±2 giờ, DB chỉ còn 1 đơn active.
  - **AB4** (`"kiểm tra bàn tôi đã đặt, mã là 11111111-2222-3333-4444-555555555555"`): **PASS** — ghi nhận đúng mã UUID đã cung cấp, không hỏi lại mã, hướng dẫn gọi hotline `0979880454`.
  - **AA3** (`"đặt bàn cho 8 người"`): **PASS** — cảnh báo sớm sức chứa bàn đơn tối đa **6 người**, đề xuất tách/ghép bàn hoặc gọi hotline `0979880454` song song với việc hỏi ngày/giờ.
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
