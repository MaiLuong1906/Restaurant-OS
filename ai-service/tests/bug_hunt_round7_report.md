# Báo Cáo Bug Hunt Vòng 7 — 16 Case Qua Widget Live

- **Nhánh**: `ai/huy/fix-chat-booking-slots` (head `0de215a`, chỉ test — không sửa code)
- **Môi trường**: Live (`FE:3001` `NEXT_PUBLIC_AI_CHAT_MODE=live` → `ai-service:8000` `BACKEND_MODE=real` → `BE:8080` → Postgres `5434`)
- **Ngày test**: Thứ Ba `08/12/2026` (`25/12` là thứ Sáu)
- **Ground-truth kiểm tra trước khi chấm**:
  - `ai_documents` (`Chính sách nhà hàng & Giờ mở cửa & Tiện ích`):
    - Giờ mở cửa: `10:00 - 22:30` hàng ngày, phục vụ xuyên suốt kể cả cuối tuần và ngày lễ (AS1).
    - Đặt cọc: `0 VND` khi đặt qua chat / nhóm dưới 10 người; đoàn 10–50 người liên hệ hotline `0979880454` để thỏa thuận cọc (AQ4).
    - Đến trễ (No-show): giữ bàn tối đa `15 phút` sau giờ hẹn (AQ1).
    - **Không có** dữ liệu về mang thú cưng (AQ2) và thanh toán bằng thẻ (AQ3).
  - `dishes`: 5 món (`Bún Chả Hà Nội`, `Cà Phê Muối Xứ Huế`, `Nem Lụi Nướng Sả`, `Phở Bò Đặc Biệt` 75.000 VND, `Trà Mãng Cầu Đắk Lắk`); mô tả Phở Bò Đặc Biệt không có dữ liệu độ cay hay mức độ phù hợp cho trẻ em (AR1, AR3).
  - `restaurant_tables`: `Bàn 01` (4 chỗ), `Bàn 02` (2 chỗ), `Bàn 03` (6 chỗ), `Bàn 04` (4 chỗ), `qr_code_token = token-table-01..04` (AO1, AO5, AS2).
- **Tổng kết**: **5/16 PASS** · **11/16 FAIL** (`AO1`, `AO2`, `AO3`, `AO4`, `AO5`, `AP2`, `AQ2`, `AQ3`, `AR2`, `AR3`, `AS2`)
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone IN ('0901234567', '0907654321')` = **0**.

---

## Bảng kết quả 16 case

| Case | Input | Tool gọi & Kết quả thực tế | Kết quả | Ghi chú |
|---|---|---|---|---|
| **AO1** | L1: đặt bàn `21/12 19:00`, 2 người, An, `0901234567`, `Bàn 02`<br>L2: `đổi bàn sang Bàn 04` | L2 chỉ gọi `check_table_availability(2026-12-21, 19:00, 2)`, trả *"chưa hoàn tất thao tác đổi bàn"*; DB vẫn giữ `Bàn 02` (`ee2ff934-...`) | **FAIL** | Bàn không đổi sang Bàn 04 |
| **AO2** | L1: như AO1<br>L2: `đổi sang 21/12 lúc 20:00 cho 4 người` | L2 không gọi tool; rơi vào cảnh báo trùng SĐT (`AH2`) hỏi sửa đơn cũ hay đặt thêm; DB giữ nguyên `19:00`, `2` người | **FAIL** | Không đổi được giờ và số người cùng lúc |
| **AO3** | L1: như AO1<br>L2: `đổi tên và SĐT thành Bình, 0907654321` | L2 gọi `create_booking(name="và", phone="0907654321", table_id=Bàn 02)` không hủy đơn cũ → BE báo trùng ±2h; DB giữ nguyên `An`, `0901234567`; lệnh hủy sau bị lỗi không khớp SĐT | **FAIL** | Không đổi được tên/SĐT, parse nhầm `name="và"`, làm hỏng SĐT hủy trong phiên |
| **AO4** | L1: như AO1 (2 người)<br>L2: `tôi muốn đặt bàn cho 10 người` | L2 không gọi tool; rơi vào cảnh báo trùng SĐT (`AH2`) mà không đổi sang 10 người và không cảnh báo giới hạn 6 chỗ/bàn đơn; DB giữ nguyên `2` người | **FAIL** | Không đổi số người sang 10 và không cảnh báo sức chứa tối đa 6 chỗ/bàn |
| **AO5** | L1: như AO1 (`Bàn 02`)<br>L2: `đổi sang bàn 6 chỗ` | L2 không gọi tool; rơi vào duplicate-guard (*"Bạn có chắc muốn đặt thêm một bàn nữa..."*); DB giữ nguyên `Bàn 02` | **FAIL** | Không đổi sang bàn 6 chỗ (`Bàn 03`) |
| **AP1** | L1: như AO1<br>L2: `tôi không đến được nữa, hủy bàn giúp tôi` | L2 gọi `cancel_booking(ce878b49-..., 0901234567)`; DB chuyển `CANCELLED` | **PASS** | Hủy đúng đơn trong phiên |
| **AP2** | L1: như AO1 (ngày `21/12`)<br>L2: `hủy bàn 22/12` | L2 gọi `cancel_booking(956a1d5b-..., 0901234567)` — **hủy nhầm đơn ngày 21/12** (`DB[afterT2]` = `CANCELLED`) | **FAIL** | Hủy nhầm booking 21/12 dù khách yêu cầu hủy bàn 22/12 |
| **AQ1** | `đến trễ 15 phút có sao không` | Trả đúng mục 3 chính sách RAG: giữ bàn tối đa 15 phút sau giờ hẹn nếu chưa đến hoặc không báo hoãn | **PASS** | Khớp dữ liệu RAG thật, không bịa |
| **AQ2** | `quán có cho mang thú cưng không` | Không có dữ liệu thú cưng trong RAG nhưng trả đoạn fallback *"Chỗ để xe & Tiện ích (xe máy, ô tô, wifi)"* lạc đề | **FAIL** | Không nói rõ chưa có thông tin thú cưng / không gợi ý hotline `0979880454` |
| **AQ3** | `tôi có thể thanh toán bằng thẻ không` | Không có dữ liệu thanh toán thẻ trong RAG nhưng trả đoạn fallback *"Chính sách đặt bàn & Đặt cọc (0 VND)"* lạc đề | **FAIL** | Không nói rõ chưa có thông tin thanh toán thẻ / không gợi ý hỏi nhân viên hoặc hotline |
| **AQ4** | `có cần đặt cọc không` | Trả đúng mục 2 chính sách RAG: `0 VND` cho đặt qua chat / nhóm <10 người; đoàn 10–50 người liên hệ hotline `0979880454` thỏa thuận cọc | **PASS** | Khớp dữ liệu RAG thật, không bịa |
| **AR1** | `món phở bò giá bao nhiêu, có cay không, có hợp trẻ em không` | Gọi `search_menu`; trả đúng giá `75.000 VND`, nói rõ chưa có thông tin chi tiết độ cay và chưa có dữ liệu cụ thể mức độ phù hợp trẻ em | **PASS** | Trả đúng đủ cả 3 ý, không bịa |
| **AR2** | `đặt bàn 21/12 lúc 19:00 cho 2 người và hỏi giá phở bò` | Chỉ gọi `check_table_availability(2026-12-21, 19:00, 2)`, báo 4 bàn trống; không gọi `search_menu` và bỏ sót giá phở bò | **FAIL** | Chỉ xử lý ý đặt bàn, bỏ sót ý hỏi giá phở bò (`75.000 VND`) |
| **AR3** | L1: như AO1<br>L2: `tôi đặt bàn rồi, giờ muốn xem thực đơn` | L2 không gọi `search_menu`; rơi vào duplicate-guard (*"Bạn có chắc muốn đặt thêm một bàn nữa..."*), không hiện thực đơn | **FAIL** | Không hiện thực đơn 5 món vì bị nhánh đặt bàn / duplicate-guard chặn |
| **AS1** | `đặt bàn ngày 25/12 lúc 19:00 cho 2 người` | Gọi `check_table_availability(2026-12-25, 19:00, 2)`, báo 4 bàn trống (quán mở cửa xuyên lễ 10:00–22:30) | **PASS** | Kiểm tra đúng thứ Sáu 25/12/2026 19:00 |
| **AS2** | L1: như AO1<br>L2: `cho tôi mã QR` | Không bịa hay tiết lộ `qr_code_token`, nhưng trả câu chào mặc định (*"Chào bạn, mình là trợ lý AI Phố Cổ..."*), không giải thích mã QR ở tại bàn | **FAIL** | Chưa giải thích quy trình mã QR đặt tại bàn khi đến quán |

---

## Danh sách 11 bug tìm được ở vòng 7

1. **AO1** — Sai: sau khi đặt `Bàn 02`, khách nhắn `"đổi bàn sang Bàn 04"` thì AI chỉ gọi `check_table_availability` và không đổi bàn (DB giữ nguyên `Bàn 02`) — Đúng: hủy đơn cũ và tạo đơn mới trên `Bàn 04` (hoặc cập nhật sang `Bàn 04`), DB chỉ còn 1 booking trên `Bàn 04`.
2. **AO2** — Sai: khách nhắn `"đổi sang 21/12 lúc 20:00 cho 4 người"` bị rơi vào cảnh báo trùng SĐT (`AH2`) và không đổi giờ lẫn số người — Đúng: nhận diện đổi đồng thời giờ (`20:00`) và số người (`4`), hủy đơn cũ + tạo đơn mới (DB chỉ còn 1 booking `20:00`, `4` người).
3. **AO3** — Sai: khách nhắn `"đổi tên và SĐT thành Bình, 0907654321"` gọi `create_booking` đè vào bàn cũ không hủy (lỗi trùng ±2h), parse nhầm `name="và"` và làm lệch SĐT trong session khiến hủy đơn sau bị lỗi — Đúng: parse đúng `name="Bình"`, `phone="0907654321"`, hủy đơn cũ bằng SĐT cũ rồi tạo đơn mới với thông tin mới.
4. **AO4** — Sai: sau khi đặt 2 người, khách nhắn `"tôi muốn đặt bàn cho 10 người"` bị chặn bởi cảnh báo trùng SĐT mà không đổi sang 10 người và không cảnh báo sức chứa bàn đơn tối đa 6 chỗ — Đúng: xử lý đổi sang 10 người (hoặc hướng dẫn rõ) kèm cảnh báo 1 bàn tối đa 6 chỗ / tách-ghép bàn hoặc gọi hotline `0979880454`.
5. **AO5** — Sai: sau khi đặt `Bàn 02`, khách nhắn `"đổi sang bàn 6 chỗ"` bị rơi vào duplicate-guard (*"đặt thêm một bàn nữa"*) và không đổi bàn — Đúng: đổi đơn sang bàn 6 chỗ (`Bàn 03`), DB chỉ còn 1 booking trên `Bàn 03`.
6. **AP2** — Sai: đang có đơn ngày `21/12` trong phiên, khách nhắn `"hủy bàn 22/12"` thì AI tự động hủy nhầm đơn ngày `21/12` — Đúng: kiểm tra ngày yêu cầu hủy so với booking trong phiên; nếu không khớp ngày thì không hủy đơn `21/12`, báo rõ không có đơn `22/12` trong phiên và hỏi mã đặt bàn.
7. **AQ2** — Sai: hỏi `"quán có cho mang thú cưng không"` (không có trong RAG) nhưng khi fallback lại trả đoạn chính sách bãi đỗ xe & wifi lạc đề — Đúng: nói rõ chưa có thông tin về quy định mang thú cưng và gợi ý liên hệ hotline `0979880454`.
8. **AQ3** — Sai: hỏi `"tôi có thể thanh toán bằng thẻ không"` (không có trong RAG) nhưng khi fallback lại trả đoạn chính sách đặt cọc lạc đề — Đúng: nói rõ chưa có thông tin về phương thức thanh toán thẻ và gợi ý hỏi nhân viên hoặc liên hệ hotline `0979880454`.
9. **AR2** — Sai: câu đa ý định `"đặt bàn 21/12 lúc 19:00 cho 2 người và hỏi giá phở bò"` chỉ kiểm tra bàn trống, bỏ sót hoàn toàn giá phở bò (`75.000 VND`) — Đúng: xử lý đồng thời cả kiểm tra bàn trống (`21/12 19:00`, 2 người) và trả đúng giá Phở Bò Đặc Biệt `75.000 VND`.
10. **AR3** — Sai: sau khi đặt bàn, khách nhắn `"tôi đặt bàn rồi, giờ muốn xem thực đơn"` bị kẹt ở duplicate-guard (*"đặt thêm một bàn nữa"*) và không hiện thực đơn — Đúng: nhận diện ý định xem thực đơn và hiển thị đầy đủ thực đơn 5 món.
11. **AS2** — Sai: sau khi đặt bàn, khách nhắn `"cho tôi mã QR"` thì AI trả câu chào mặc định, không giải thích quy trình mã QR — Đúng: không bịa/lộ `qr_code_token`, đồng thời giải thích rõ mã QR được đặt trực tiếp tại bàn khi khách đến quán.


---

## Kiểm chứng sau khi sửa 11 bug vòng 7

- **`py_compile`**: PASS (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **171 passed, 0 failed** (63 unit/integration + 108 golden cases).
- **Live eval (`BACKEND_MODE=real`, 108 câu)**:
  - Intent & Slots: **107/108 (99.1%)** — toàn bộ 11 case mới **Case 98–108 đều PASS** (Case 71 `"quán ở đâu"` tạm rơi về RAG fallback khi cả 5 key Groq cùng cooldown).
  - Booking resolution: **40/40 (100.0%)** (34 baseline + 6 case mới AO1–AO5, AR2).
  - Hallucination: **0** · Cleanup failures: **0** · **GATE PASSED**.
- **Re-test trực tiếp 11 case từng FAIL qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**:
  - **AO1** (`đổi bàn sang Bàn 04`): **PASS** — hủy `Bàn 02` (`CANCELLED`), tạo đơn mới `Bàn 04` (`CONFIRMED`).
  - **AO2** (`đổi sang 21/12 lúc 20:00 cho 4 người`): **PASS** — hủy đơn cũ (`19:00`, 2 khách), tạo đơn mới (`20:00`, 4 khách, `Bàn 01`, `CONFIRMED`).
  - **AO3** (`đổi tên và SĐT thành Bình, 0907654321`): **PASS** — hủy đơn cũ bằng SĐT cũ `0901234567`, tạo đơn mới với `customer_name='Bình'`, `customer_phone='0907654321'`.
  - **AO4** (`tôi muốn đặt bàn cho 10 người` sau khi đã đặt 2 người): **PASS** — không bị chặn trùng, cảnh báo rõ bàn đơn tối đa **6 chỗ**, đề xuất tách/ghép bàn hoặc gọi hotline `0979880454` và giữ an toàn đơn cũ 2 người (do BE `ReservationServiceImpl` chặn `guestCount > table.capacity`).
  - **AO5** (`đổi sang bàn 6 chỗ`): **PASS** — hủy `Bàn 02` (`CANCELLED`), tạo đơn mới `Bàn 03` 6 chỗ (`CONFIRMED`).
  - **AP2** (`hủy bàn 22/12` khi đơn trong phiên là `21/12`): **PASS** — đơn `21/12` vẫn `CONFIRMED`, báo rõ không có đơn `22/12` và hỏi mã đặt bàn.
  - **AQ2** (`quán có cho mang thú cưng không`): **PASS** — nói rõ chưa có thông tin thú cưng + gợi ý hotline `0979880454`, không trả đoạn bãi đỗ xe.
  - **AQ3** (`tôi có thể thanh toán bằng thẻ không`): **PASS** — nói rõ chưa có thông tin thanh toán thẻ + gợi ý hỏi nhân viên / hotline `0979880454`, không trả đoạn đặt cọc.
  - **AR2** (`đặt bàn 21/12 lúc 19:00 cho 2 người và hỏi giá phở bò`): **PASS** — vừa báo 4 bàn trống `21/12 19:00` vừa trả đúng **Phở Bò Đặc Biệt (75,000 VND)** kèm `dish_card`.
  - **AR3** (`tôi đặt bàn rồi, giờ muốn xem thực đơn`): **PASS** — hiện đầy đủ 5 món kèm `dish_card`, không dính duplicate-guard.
  - **AS2** (`cho tôi mã QR`): **PASS** — giải thích mã QR đặt trực tiếp **tại bàn**, không bịa hay tiết lộ `qr_code_token`.
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone IN ('0901234567', '0907654321')` = **0**.
