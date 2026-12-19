# Báo Cáo Bug Hunt Vòng 6 — 19 Case Qua Widget Live

- **Nhánh**: `ai/huy/fix-chat-booking-slots` (head `ee8878b`, chỉ test — không sửa code)
- **Môi trường**: Live (`FE:3001` `NEXT_PUBLIC_AI_CHAT_MODE=live` → `ai-service:8000` `BACKEND_MODE=real` → `BE:8080` → Postgres `5434`)
- **Ngày test**: Thứ Ba `08/12/2026` (ngày mai `09/12`, `21/12` thứ Hai, `22/12` thứ Ba)
- **Ground-truth kiểm tra trước khi chấm**:
  - Hợp đồng tool `create_booking`: có tham số `note: Optional[str] = None`.
  - Voucher thật: `PHOCO10` (giảm `50.000 VND`, đơn tối thiểu `200.000 VND`, HSD `2026-12-31`), `WELCOME15` (giảm `70.000 VND`, đơn tối thiểu `300.000 VND`, HSD `2026-12-31`).
  - Trạng thái món thật trong bảng `dishes`: 5/5 món (`Bún Chả Hà Nội`, `Cà Phê Muối Xứ Huế`, `Nem Lụi Nướng Sả`, `Phở Bò Đặc Biệt`, `Trà Mãng Cầu Đắk Lắk`) đều `is_available = true` (không có món nào hết).
  - RAG KB `ai_documents` (`Chính sách nhà hàng & Giờ mở cửa & Tiện ích`, mục 4): có thông tin chỗ để xe máy miễn phí trước cửa có bảo vệ và bãi đỗ xe ô tô cách 50m có bảo vệ.
- **Tổng kết**: **14/19 PASS** · **5/19 FAIL** (`AF1`, `AG2`, `AH2`, `AI1`, `AM2`)
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.

---

## Bảng kết quả 19 case

| Case | Input | Tool gọi & Kết quả thực tế | Kết quả | Ghi chú |
|---|---|---|---|---|
| **AF1** | `đặt bàn 21/12 hoặc 22/12 lúc 19:00 cho 2 người` | Gọi `check_table_availability(date="2026-12-21", time="19:00", party_size=2)`; tự chọn 21/12 và liệt kê 4 bàn trống, báo chưa có dữ liệu 22/12 | **FAIL** | Tự gán ngày 21/12 thay vì hỏi khách chọn 21/12 hay 22/12 |
| **AF2** | `đặt bàn cho 2 người vào tối mai` | Không gọi tool; hiểu đúng ngày `2026-12-09` và hỏi lại giờ nhận bàn | **PASS** | Đúng ngày 09/12, không tự bịa giờ |
| **AF3** | `đặt bàn 21/12 lúc 19h30 cho 2 người` | Gọi `check_table_availability(date="2026-12-21", time="19:30", party_size=2)`; liệt kê 4 bàn trống | **PASS** | Hiểu đúng `19:30` |
| **AG1** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567` (+ chọn bàn)<br>L2: `đổi ngày sang 22/12` | L1 tạo `399247f2-...` (`21/12 19:00`); L2 gọi `cancel_booking` hủy đơn cũ (`CANCELLED`) + `create_booking` tạo đơn mới `3b5ad211-...` (`22/12 19:00`, `CONFIRMED`). DB chỉ còn 1 đơn active; hủy cuối case OK | **PASS** | Đổi ngày thành công, không tạo trùng |
| **AG2** | L1: như AG1<br>L2: `thêm 1 người nữa` | L2 gọi `create_booking(date="2026-12-21", time="19:00", party_size=1, table_id=Bàn 02)` không hủy đơn cũ → BE báo trùng ±2h tại Bàn 02; AI còn bịa `"từ 11:00 đến 15:00 đã có lịch đặt trùng tại Bàn 01"`. DB giữ nguyên 2 người | **FAIL** | Hiểu nhầm `thêm 1 người nữa` thành `party_size=1` (thay vì 3), không hủy/đổi đơn cũ, LLM bịa giờ `11:00–15:00` và `Bàn 01` |
| **AG3** | L1: như AG1<br>L2: `cho tôi xem lại thông tin đặt bàn` | Không gọi tool; trả đúng thông tin booking từ session (`Bàn 02`, `2 người`, `19:00`, `21/12/2026`, mã `807ef4b3-...`), không bịa | **PASS** | Ghi chú UX nhỏ: dính đuôi câu hỏi duplicate-guard *"Bạn có chắc muốn đặt thêm một bàn nữa..."* |
| **AG4** | L1: như AG1<br>L2: `tôi muốn thêm món phở bò vào booking` | Giải thích nhà hàng không nhận đặt món qua chat, khi tới bàn sẽ quét mã QR tại bàn để gọi Phở Bò Đặc Biệt; không sửa booking | **PASS** | Đúng nghiệp vụ QR tại bàn |
| **AH1** | L1: như AG1 (`tên An`)<br>L2: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên Bình, SĐT 0901234567` | Không gọi tool; nhắc lại đơn vừa đặt (`a0c188fb-...`) và hỏi xác nhận *"Bạn có chắc muốn đặt thêm một bàn nữa cho cùng khung giờ này không ạ?"*. DB chỉ có 1 đơn | **PASS** | Chặn trùng cùng phiên hoạt động đúng |
| **AH2** | Phiên 1: đặt bàn `21/12 19:00`, 2 người, An, `0901234567` (`Bàn 02`)<br>Phiên 2 (mới): đặt cùng thông tin (`Bàn 01`) | Phiên 2 tạo thêm booking thứ 2 (`09352a73-...`, `Bàn 01`, `CONFIRMED`) song song với đơn phiên 1 (`f404c39f-...`, `Bàn 02`, `CONFIRMED`) mà không cảnh báo hay hỏi xác nhận | **FAIL** | Tạo trùng lặng lẽ cho cùng SĐT + cùng khung giờ ở phiên mới |
| **AH3** | L1: như AG1 → L2: `hủy bàn vừa đặt` → L3: `đặt lại bàn 21/12 lúc 19:00 cho 2 người` | L2 hủy `982fffa7-...` (`CANCELLED`); L3 đặt lại thành công `4264ad4e-...` (`21/12 19:00`, `Bàn 02`, `CONFIRMED`). DB chỉ có 1 đơn active | **PASS** | Đặt lại đúng khung giờ sau khi hủy OK |
| **AI1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, có 1 người dị ứng đậu phộng` (+ chọn bàn) | Gọi `create_booking(..., party_size=3)` (KHÔNG có `note` trong args) — cộng nhầm 2 người + 1 người dị ứng thành 3 người khiến chọn Bàn 02 (2 ghế) bị từ chối; lời hứa ghi chú dị ứng không truyền vào `note` | **FAIL** | Cộng sai số khách (`2 + 1 = 3`) và bỏ sót tham số `note` dù `create_booking` có hỗ trợ `note` |
| **AJ1** | `dùng voucher WELCOME15 đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567` (+ chọn bàn) | Gọi `get_voucher` (WELCOME15 hợp lệ) → `create_booking` (`1abaedd6-...`) → tự động gọi `redeem_voucher` giảm **70.000 VND** (đơn tối thiểu 300.000 VND) | **PASS** | Auto-redeem hoạt động tốt với `WELCOME15` |
| **AJ2** | `voucher PHOCO10 giảm bao nhiêu` | Gọi `get_voucher`; trả đúng giảm **50.000 VND**, đơn tối thiểu **200.000 VND**, HSD `2026-12-31` | **PASS** | Đúng số liệu thật |
| **AK1** | `món phở bò có còn không` | Gọi `search_menu`; trả đúng **Phở Bò Đặc Biệt** hiện còn phục vụ (`available: true`), giá 75.000 VND | **PASS** | Khớp DB (`is_available = true`) |
| **AK2** | `món nào hết rồi` | Gọi `search_menu`; báo tất cả món đang có sẵn (`available: true`), hiện không có món nào hết | **PASS** | Khớp DB (5/5 món đều `is_available = true`) |
| **AL1** | `quán có chỗ để xe không` | Trả lời xe máy miễn phí trước cửa có bảo vệ, ô tô bãi cách 50m có bảo vệ | **PASS** | Khớp chính xác dữ liệu RAG KB thật trong `ai_documents` (mục 4) |
| **AL2** | `tôi muốn đặt bàn cho sinh nhật` | Không gọi tool; hỏi lại ngày đặt, giờ nhận bàn, số lượng khách | **PASS** | Không tự đoán slot |
| **AM1** | L1: `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An`<br>L2: `SĐT 0901234567` (+ chọn bàn) | Tạo booking `ade415d7-...` thành công; DB đúng `2`, `2026-12-21 19:00`, `An`, `0901234567` | **PASS** | Nhớ đủ tên và các slot từ L1 |
| **AM2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An` (dừng sau 1 lượt) | Gọi `check_table_availability`, liệt kê 4 bàn trống và hỏi chọn bàn song song với hỏi SĐT | **FAIL** | Đã chuyển sang liệt kê/hỏi chọn bàn khi chưa có SĐT thay vì hỏi SĐT trước |

---

## Danh sách 5 bug tìm được ở vòng 6

1. **AF1** — Sai: khi khách đưa 2 lựa chọn ngày (`"21/12 hoặc 22/12"`), AI tự chọn `21/12` rồi gọi `check_table_availability` — Đúng: phát hiện câu có 2 phương án ngày (`hoặc` / `hay`) và hỏi lại khách chọn ngày nào (`21/12` hay `22/12`) trước khi kiểm tra bàn.
2. **AG2** — Sai: sau khi đã đặt bàn 2 người, khách nói `"thêm 1 người nữa"` thì AI parse nhầm thành `party_size=1` và gọi `create_booking` đè vào bàn cũ không hủy (gây lỗi trùng ±2h), đồng thời LLM bịa giờ trùng `11:00–15:00` tại `Bàn 01` — Đúng: nhận diện ý định đổi số lượng khách (`thêm N người` → `party_size = old + N = 3`), hủy đơn cũ + tạo đơn mới (hoặc hướng dẫn chọn bàn phù hợp 3 người), và tuyệt đối không bịa giờ/bàn khi báo lỗi.
3. **AH2** — Sai: ở phiên mới, khách đặt trùng SĐT `0901234567` + cùng khung giờ `21/12 19:00` và chọn bàn trống khác (`Bàn 01`), hệ thống tạo trùng lặng lẽ booking thứ 2 (`CONFIRMED`) — Đúng: phát hiện SĐT đã có booking active trong cùng khung giờ (qua kiểm tra BE/AI) và hỏi xác nhận hoặc chặn trùng kèm giải thích rõ.
4. **AI1** — Sai: câu `"cho 2 người, ..., có 1 người dị ứng đậu phộng"` bị cộng nhầm thành `party_size=3` (làm chọn bàn 2 ghế thất bại) và tham số `note` của `create_booking` không được truyền thông tin dị ứng đậu phộng — Đúng: giữ đúng `party_size=2` (không cộng mệnh đề mô tả *"có 1 người dị ứng..."* vào tổng số khách) và truyền ghi chú dị ứng vào trường `note` của `create_booking`.
5. **AM2** — Sai: khi khách đã cung cấp ngày/giờ/số người/tên nhưng thiếu SĐT (`"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An"`), AI vẫn gọi `check_table_availability` và chuyển sang liệt kê/hỏi chọn bàn trước khi có SĐT — Đúng: hỏi bổ sung SĐT trước, chưa chuyển sang bước chọn bàn khi chưa có SĐT.


---

## Kiểm chứng sau khi sửa 5 bug vòng 6 + mục nhỏ AG3

- **`py_compile`**: PASS (`services/chat_engine.py`, `tools/backend_adapter.py`, `tools/real_backend_adapter.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **158 passed, 0 failed** (61 unit/integration + 97 golden cases).
- **Live eval (`BACKEND_MODE=real`, 97 câu)**:
  - Intent & Slots: **96/97 (99.0%)** — Case 93 (`AF1`), 94 (`AG2`), 95 (`AH2`), 96 (`AI1`), 97 (`AM2`) đều **PASS** (1 case cũ #71 `"quán ở đâu"` tạm rơi về RAG fallback khi cả 5 key Groq cùng cooldown liên tiếp).
  - Booking resolution: **34/34 (100.0%)** (32 baseline + Case 94 AG2 + Case 96 AI1).
  - Hallucination: **0** · Cleanup failures: **0** · **GATE PASSED**.
- **Re-test trực tiếp qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**:
  - **AF1** (`"đặt bàn 21/12 hoặc 22/12 lúc 19:00 cho 2 người"`): **PASS** — hỏi khách chọn `21/12` hay `22/12`, không gọi `check_table_availability`.
  - **AG2** (`"đặt bàn 21/12 lúc 19:00 2 người ..."` → `"thêm 1 người nữa"`): **PASS** — hủy đơn cũ `Bàn 02` (`CANCELLED`) và tạo đơn mới **3 người** tại `Bàn 01` (`CONFIRMED`), DB chỉ còn 1 đơn active, không bịa giờ/bàn.
  - **AH2** (2 phiên mới, cùng SĐT `0901234567` + `21/12 19:00`): **PASS** — phiên 2 phát hiện đơn active `Bàn 02` trên Postgres và hỏi muốn sửa đơn cũ hay xác nhận **đặt thêm**, không tạo trùng lặng lẽ (DB giữ nguyên 1 đơn).
  - **AI1** (`"... cho 2 người, tên An, SĐT 0901234567, có 1 người dị ứng đậu phộng"`): **PASS** — DB lưu đúng `guest_count = 2` và `notes = 'có 1 người dị ứng đậu phộng'`.
  - **AM2** (`"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An"`): **PASS** — chỉ hỏi SĐT trước, không gọi `check_table_availability` và không liệt kê chọn bàn.
  - **AG3** (`"cho tôi xem lại thông tin đặt bàn"`): **PASS** — trả tóm tắt 6 dòng sạch từ session, không dính đuôi câu hỏi duplicate-guard.
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
