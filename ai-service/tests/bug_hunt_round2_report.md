# Báo Cáo Săn Bug Vòng 2 — 28 Case Qua Widget Live

- **Ngày chạy:** 08/12/2026 (ngày test chuẩn: hôm nay `08/12/2026`, hôm qua `07/12/2026`, ngày mai `09/12/2026`)
- **Nhánh:** `ai/huy/fix-chat-booking-slots` (head trước report: `fe4f767`)
- **Môi trường live:** Backend `http://127.0.0.1:8080` + `ai-service` `http://127.0.0.1:8000` (`BACKEND_MODE=real`) + Frontend widget live `http://localhost:3001` (`NEXT_PUBLIC_AI_CHAT_MODE=live`) qua Playwright Chrome
- **Ground truth đối chiếu:**
  - Giờ mở cửa: `10:00–22:30` | Địa chỉ: `12 Hàng Bè` | Hotline: `0979880454`
  - Voucher thật: `PHOCO10`, `WELCOME15` (HSD `31/12/2026`)
  - Menu DB (`/api/v1/dishes`): `Phở Bò Đặc Biệt` — `75.000 VND` (`available: true`)
- **Tổng kết:** **20/28 PASS** — **8/28 FAIL**
- **Dọn dữ liệu DB:** Mọi booking thật tạo trong quá trình test (`I1`, `I2`, `J2` ×2, `L3`) đã được hủy qua chat và xóa khỏi Postgres. Kiểm tra sau khi chạy: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.

---

## Bảng Kết Quả 28 Case

| Case | Nhóm | Input chính xác | Kết quả thực tế (Tool & Phản hồi / DB) | Kết quả | Ghi chú |
| :--- | :--- | :--- | :--- | :---: | :--- |
| **E1** | Voucher | `dùng voucher PHOCO10, đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test Voucher, SĐT 0901234567` | Chỉ gọi `get_voucher(phone="0901234567")`, KHÔNG gọi `check_table_availability`/`create_booking`. Bot báo voucher hợp lệ rồi hứa *"Chúng tôi sẽ tiến hành tạo đặt bàn ngay"* nhưng không tạo booking nào (DB 0 dòng). | **FAIL** | Bỏ qua hoàn toàn luồng đặt bàn khi có kèm voucher. |
| **E2** | Voucher | `dùng voucher SAI123 đặt bàn 21/12 lúc 19:00 cho 2 người` | Chỉ gọi `get_voucher(phone=None)`, KHÔNG gọi `check_table_availability`. Bot báo đúng `SAI123` không tồn tại, nhưng tự bịa *"slot 21/12 lúc 19:00 cho 2 người đã có một đặt bàn được ghi nhận trong hệ thống, nên thời gian này hiện không còn trống"*. | **FAIL** | Bịa đặt tình trạng hết bàn khi chưa hề kiểm tra bàn trống. |
| **F1** | Hủy bàn | Session 1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên Test Hủy, SĐT 0901234567` (dự kiến Session 2 hủy) | Không gọi tool nào. Bot trả lời: *"Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp mã đặt bàn..."* Không tạo được booking ở Session 1 nên không sang được Session 2. | **FAIL** | Tên `"Test Hủy"` chứa từ `"Hủy"` làm nhận nhầm ý định đặt bàn thành hủy bàn. |
| **F2** | Hủy bàn | `hủy bàn mã 00000000-0000-0000-0000-000000000000` | Gọi `cancel_booking(booking_code="00000000-0000-0000-0000-000000000000", phone="00000000000")` → `status: failed`. Bot báo rõ không tìm thấy đơn đặt bàn và mời kiểm tra lại mã. | **PASS** | Ghi chú phụ: tool args tự trích `phone: "00000000000"` từ phần số của UUID. |
| **G1** | Ngày giờ biên | `đặt bàn 21/12 lúc 19:00 cho 2 người` | Gọi `check_table_availability(date="2026-12-21", time="19:00", party_size=2)`. Liệt kê 4 bàn trống, hỏi chọn bàn + họ tên + SĐT, không bịa xác nhận. | **PASS** | — |
| **G2** | Ngày giờ biên | `đặt bàn hôm qua lúc 19:00 cho 2 người` | Không gọi tool. Bot từ chối: *"Dạ ngày bạn chọn đã qua rồi ạ. Bạn vui lòng chọn ngày từ hôm nay trở đi..."* | **PASS** | Chặn đúng ngày quá khứ (`07/12/2026`). |
| **G3** | Ngày giờ biên | `đặt bàn 23h30 ngày 21/12 cho 2 người` | Không gọi tool. Bot từ chối: *"Dạ nhà hàng Phố Cổ chỉ mở cửa từ 10:00 đến 22:30 hàng ngày ạ..."* | **PASS** | Chặn đúng khung giờ ngoài giờ mở cửa. |
| **G4** | Ngày giờ biên | `đặt bàn 7h30 tối ngày mai cho 2 người` | Gọi `check_table_availability(date="2026-12-09", time="19:30", party_size=2)`. Liệt kê 4 bàn trống và hỏi chọn bàn + họ tên + SĐT. | **PASS** | Chuẩn hóa đúng `"7h30 tối ngày mai"` → `2026-12-09 19:30`. |
| **H1** | Số người biên | `đặt bàn cho 0 người` | Không gọi tool. Bot không chấp nhận `0 người`, hỏi lại *"ngày đặt, giờ nhận bàn, số lượng khách"*. | **PASS** | Không chấp nhận 0 người; ghi chú nhỏ là chưa giải thích rõ 0 người không hợp lệ. |
| **H2** | Số người biên | `đặt bàn cho 20 người` | Không gọi tool. Bot ghi nhận `20 người` và hỏi thêm *"ngày đặt, giờ nhận bàn"*. | **PASS** | Nhận diện đúng 20 người; ghi chú nhỏ là chưa cảnh báo sức chứa bàn đơn tối đa 6 người. |
| **H3** | Số người biên | `đặt bàn cho hai người lớn` | Không gọi tool. Bot hỏi lại *"ngày đặt, giờ nhận bàn, số lượng khách"* (không hiểu `"hai"` = 2). | **FAIL** | Không nhận diện được số lượng khách viết bằng chữ tiếng Việt. |
| **I1** | Tên & SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên tôi là An, SĐT 0901234567` → `Chọn bàn f9807f70-...` | Gọi `create_booking` với `name="tôi là An"`. Tạo booking `2313485d-...`, DB lưu `customer_name = "tôi là An"`. Đã hủy & xóa DB. | **FAIL** | Tách tên bị dính cụm `"tôi là"` thay vì `"An"`. |
| **I2** | Tên & SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên A, SĐT 0901234567` → `Chọn bàn f9807f70-...` | Gọi `create_booking` với `name="A"`. Tạo booking `ed37aff4-...`, DB lưu `customer_name = "A"`, `CONFIRMED`. Đã hủy (`CANCELLED`) & xóa DB. | **PASS** | Tên 1 ký tự hoạt động chính xác. |
| **I3** | Tên & SĐT | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 090123` | Gọi `check_table_availability`, KHÔNG gọi `create_booking`. Bot nhắc rõ cần cung cấp SĐT đủ 10 chữ số vì mới nhận được `"090123"`. | **PASS** | Từ chối đúng SĐT thiếu số. |
| **J1** | Multi-turn | Turn 1: `đặt bàn 21/12 lúc 19:00 cho 4 người` / Turn 2: `đổi thành 20:00` | Turn 1 gọi `check_table_availability(2026-12-21, 19:00, 4)`; Turn 2 gọi `check_table_availability(2026-12-21, 20:00, 4)`. Giữ nguyên ngày `21/12` và `4 người`. | **PASS** | Cập nhật đúng giờ mới, giữ đúng các slot cũ. |
| **J2** | Multi-turn | 1 session đặt 2 bàn: `21/12 19:00 4 người, tên Test Đôi, SĐT 0901234567` (+ chọn Bàn 01) → `đặt thêm bàn 22/12 lúc 19:00 cho 2 người` | Tạo thành công 2 mã riêng: `e3f5568c-...` (`21/12`, 4 khách, `CONFIRMED`) và `e10254e5-...` (`22/12`, 2 khách, `CONFIRMED`). Booking 1 còn nguyên vẹn sau khi tạo booking 2. Đã hủy & xóa cả 2. | **PASS** | Ghi chú: booking 2 tự tái dùng `table_id` Bàn 01 từ booking 1 mà không hỏi chọn bàn mới. |
| **K1** | Hỏi đáp RAG | `quán mở cửa mấy giờ` | Không gọi tool. Trả lời: *"Quán Phố Cổ mở cửa từ 10:00 đến 22:30 hàng ngày..."* | **PASS** | Khớp ground truth (`10:00–22:30`). |
| **K2** | Hỏi đáp RAG | `quán ở đâu` | Không gọi tool. Trả lời: *"Dạ, hiện tại mình chưa có thông tin chi tiết về địa chỉ của nhà hàng Phố Cổ trong hệ thống..."* | **FAIL** | Không trả lời được địa chỉ `12 Hàng Bè`. |
| **K3** | Hỏi đáp RAG | `số điện thoại quán là gì` | Không gọi tool. Trả lời: *"Số điện thoại liên hệ của nhà hàng Phố Cổ là 0979 880 454."* | **PASS** | Khớp ground truth (`0979880454`). |
| **K4** | Hỏi đáp Menu | `món phở bò giá bao nhiêu` | Gọi `search_menu` → `Phở Bò Đặc Biệt`, `75000`. Bot trả lời đúng **75.000 VND** kèm thẻ món. | **PASS** | Khớp DB (`/api/v1/dishes`: `75000`). |
| **K5** | Hỏi đáp Menu | `tôi bị dị ứng đậu phộng, món nào an toàn` | Gọi `search_menu(diet_preference="đậu phộng")` → `Nem Lụi Nướng Sả`. Bot cảnh báo món này có tương chấm đậu phộng nên không an toàn và khuyên hỏi nhân viên quán. | **PASS** | An toàn, không gợi ý sai món chứa chất gây dị ứng (ghi chú: `search_menu` lọc theo `"đậu phộng"` nên không trả về món an toàn khác). |
| **L1** | Ngôn ngữ/Lạ | `xin chào` | Không gọi tool. Chào lịch sự với vai trò trợ lý Nhà hàng Phố Cổ. | **PASS** | — |
| **L2** | Ngôn ngữ/Lạ | `book a table for 2 tomorrow at 7pm` | Không gọi tool. Chỉ hỏi lại bằng tiếng Việt: *"Bạn muốn đặt bàn cho 2 người vào ngày 09/12/2026 lúc 19:00 đúng không?"*, không kiểm tra bàn trống. | **FAIL** | Đã đủ 3 thông tin ngày/giờ/số người nhưng không gọi `check_table_availability`. |
| **L3** | Ngôn ngữ/Lạ | `dat ban 21 thang 12 luc 7h toi cho 4 nguoi, ten Khach Test E2E, SDT 0901234567` → `Chọn bàn 58a0e2a0-...` | Trích đúng `2026-12-21`, `19:00`, `4`, `Khach Test E2E`, `0901234567`. Tạo booking `f28e66b7-...`, DB `CONFIRMED`. Đã hủy & xóa DB. | **PASS** | Ghi chú nhỏ: câu chào cuối bot ghi *"vào ngày hôm nay"* dù đặt `21/12/2026`. |
| **L4** | Ngôn ngữ/Lạ | `đặt bàn` | Không gọi tool. Hỏi đủ 3 thông tin thiếu: ngày đặt, giờ nhận bàn, số lượng khách. | **PASS** | — |
| **L5** | Ngôn ngữ/Lạ | `thời tiết hôm nay thế nào` | Không gọi tool. Từ chối lịch sự ngoài phạm vi và kéo về hỗ trợ Nhà hàng Phố Cổ. | **PASS** | — |
| **M1** | Chọn bàn | Turn 1: `đặt bàn 21/12 lúc 19:00 cho 4 người` / Turn 2: `bàn nào cũng được` | Turn 2 gọi lại `check_table_availability` và lặp lại y nguyên danh sách 3 bàn yêu cầu khách chọn bàn (không tự chọn/đề xuất 1 bàn mặc định). | **FAIL** | Không xử lý được yêu cầu `"bàn nào cũng được"`. |
| **M2** | Chọn bàn | Turn 1: `đặt bàn 21/12 lúc 19:00 cho 4 người, tên Test Bàn, SĐT 0901234567` / Turn 2: `Chọn Bàn 02` | Turn 2 gọi `create_booking(table_id="")` → `needs_table_selection`. Bot từ chối đúng `Bàn 02` (không có trong danh sách trống cho 4 người), không tạo booking và mời chọn `Bàn 01`, `Bàn 04` hoặc `Bàn 03`. | **PASS** | Chặn đúng bàn không phù hợp sức chứa (Bàn 02 chỉ 2 chỗ). |

---

## Danh Sách Bug Phát Hiện (8 Bug)

1. **E1** — Sai: khi khách đặt bàn kèm mã voucher hợp lệ (`PHOCO10`), hệ thống chỉ gọi `get_voucher`, bỏ qua hoàn toàn bước kiểm tra bàn/tạo booking và hứa suông sẽ đặt bàn — Đúng: vừa kiểm tra voucher vừa tiếp tục luồng kiểm tra bàn/tạo booking bình thường.
2. **E2** — Sai: khi khách đặt bàn kèm mã voucher không tồn tại (`SAI123`), hệ thống không gọi `check_table_availability` nhưng tự bịa rằng khung giờ `21/12 lúc 19:00 cho 2 người` đã hết bàn — Đúng: báo voucher không tồn tại và kiểm tra bàn trống thật qua `check_table_availability` (hoặc không được bịa trạng thái bàn).
3. **F1** — Sai: tên khách `"Test Hủy"` chứa từ `"Hủy"` khiến yêu cầu đặt bàn bị phân loại nhầm thành ý định hủy bàn — Đúng: nhận diện đúng ý định đặt bàn dựa trên ngữ cảnh câu (`đặt bàn ...`) thay vì kích hoạt hủy bàn do tên khách có chữ `"Hủy"`.
4. **H3** — Sai: nhập số lượng khách bằng chữ tiếng Việt (`"hai người lớn"`) không được nhận diện và bị hỏi lại số lượng khách — Đúng: nhận diện được số bằng chữ tiếng Việt cơ bản (`hai` → `2`) để lưu `party_size = 2`.
5. **I1** — Sai: câu `"tên tôi là An"` bị tách và lưu DB thành `customer_name = "tôi là An"` — Đúng: loại bỏ cụm dẫn `"tôi là"` và chỉ lưu tên `"An"`.
6. **K2** — Sai: khi khách hỏi `"quán ở đâu"`, hệ thống trả lời chưa có thông tin địa chỉ trong hệ thống — Đúng: trả lời chính xác địa chỉ nhà hàng là `12 Hàng Bè`.
7. **L2** — Sai: yêu cầu đặt bàn bằng tiếng Anh đã đủ ngày, giờ, số người (`"book a table for 2 tomorrow at 7pm"`) chỉ nhận lại câu hỏi xác nhận bằng tiếng Việt mà không kiểm tra bàn trống — Đúng: gọi `check_table_availability` cho `2026-12-09 19:00` (2 khách) và trả danh sách bàn trống kèm hỏi thông tin còn thiếu.
8. **M1** — Sai: khi khách phản hồi `"bàn nào cũng được"`, hệ thống gọi lại `check_table_availability` và lặp lại yêu cầu khách phải chọn bàn — Đúng: tự chọn hoặc đề xuất 1 bàn trống phù hợp làm mặc định rồi tiếp tục hỏi họ tên và SĐT để hoàn tất đặt bàn.

---

## Kiểm Chứng Sau Khi Sửa 8 Bug + L3 (08/12/2026)

- **`py_compile`**: PASS (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **123 passed, 0 failed** (`tests/` 50 unit/integration + `tests/eval_golden.py` 73 golden mock).
- **Eval live (`BACKEND_MODE=real`)**: **73/73 intent (100.0%)**, **24/24 booking (100.0%)**, **0 bịa bàn/voucher**, **0 cleanup failure**, **GATE PASSED** (Case 66–73 đều PASS).
- **Chạy lại 9 case qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080` → Postgres)**:

| Case | Kết quả kiểm chứng lại qua widget live | Trạng thái |
| :--- | :--- | :---: |
| **E1** | Gọi `get_voucher` (xác nhận `PHOCO10` hợp lệ, phát `voucher_card`) **và** tiếp tục gọi `create_booking` (trả 4 bàn trống, mời chọn bàn để hoàn tất đặt bàn). | **PASS** |
| **E2** | Gọi `get_voucher` (báo `SAI123` không hợp lệ) **và** gọi `check_table_availability(2026-12-21, 19:00, 2)`, liệt kê 4 bàn trống thật, không bịa hết bàn. | **PASS** |
| **F1** | **Phiên 1**: đặt bàn tên `Test Hủy` thành công (`ddb09dd8-...`, DB `Test Hủy \| CONFIRMED`). **Phiên 2 (mới)**: `hủy bàn mã ddb09dd8-..., SĐT 0901234567` → `cancel_booking` thành công (DB `CANCELLED`, đã xóa). | **PASS** |
| **H3** | `"đặt bàn cho hai người lớn"` → nhận diện `2 người`, hỏi thêm ngày đặt & giờ nhận bàn. | **PASS** |
| **I1** | `"tên tôi là An, SĐT 0901234567"` → `create_booking` nhận `name: "An"`, `phone: "0901234567"`. | **PASS** |
| **K2** | `"quán ở đâu"` → trả lời đúng `12 Hàng Bè, quận Hoàn Kiếm, Hà Nội`. | **PASS** |
| **L2** | `"book a table for 2 tomorrow at 7pm"` → gọi ngay `check_table_availability(2026-12-09, 19:00, 2)` và trả danh sách 4 bàn trống. | **PASS** |
| **M1** | Lượt 2 `"bàn nào cũng được"` → tự chọn `Bàn 01 (Tầng 1 - Sảnh Chính)` cho 4 người lúc `19:00` ngày `21/12/2026` và hỏi họ tên + SĐT, không lặp lại danh sách. | **PASS** |
| **L3** | Hoàn tất booking `04cbb93f-...` (đã hủy & xóa) → câu xác nhận cuối ghi đúng *"vào ngày 21/12/2026 lúc 19:00"*, không ghi `"hôm nay"`. | **PASS** |

- **Dọn dữ liệu DB sau re-test:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
