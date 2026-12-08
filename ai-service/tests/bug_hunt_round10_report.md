# Báo Cáo Bug Hunt Vòng 10 — 17 Case Qua Widget Live

- **Nhánh**: `ai/huy/fix-chat-booking-slots` (head `22280bc`, chỉ test — không sửa code)
- **Môi trường**: Live (`FE:3001` `NEXT_PUBLIC_AI_CHAT_MODE=live` → `ai-service:8000` `BACKEND_MODE=real` → `BE:8080` → Postgres `5434`)
- **Ngày test**: Thứ Ba `08/12/2026` (thứ Bảy `12/12`, Chủ Nhật `13/12`, `21/12` thứ Hai, `22/12` thứ Ba, `25/12` thứ Sáu)
- **Ground-truth kiểm tra trước khi chấm**:
  - Voucher thật: `WELCOME15` (giảm `70.000 VND`, đơn tối thiểu `300.000 VND`, HSD `31/12/2026`), `PHOCO10` (giảm `50.000 VND`, đơn tối thiểu `200.000 VND`, HSD `31/12/2026`).
  - Món có đậu phộng (`BG1`): duy nhất **Nem Lụi Nướng Sả** (*"Set 5 xiên nem lụi nướng sả, bánh tráng và tương chấm đậu phộng"*).
  - `Bún Chả Hà Nội` (`BG2`): giá `65.000 VND`, không có thông tin độ cay trong DB.
  - `ai_documents`: địa chỉ **12 Hàng Bè, Hoàn Kiếm, Hà Nội**; không có mục riêng cho tiệc sinh nhật (`BH1`) và không có thông tin bán mang về/giao hàng (`BH2`).
- **Tổng kết**: **9/17 PASS** (`BD1`, `BD2`, `BD3`, `BE1`, `BE3`, `BF1`, `BF2`, `BH1`, `BI1`) · **8/17 FAIL** (`BD4`, `BE2`, `BG1`, `BG2`, `BH2`, `BH3`, `BH4`, `BH5`)
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.

---

## Bảng kết quả 17 case

| Case | Input | Tool gọi & Kết quả thực tế | Kết quả | Ghi chú |
|---|---|---|---|---|
| **BD1** | L1: đặt bàn `21/12 19:00`, 2 người, An, `0901234567`, `Bàn 02`<br>L2: `lùi lại 15 phút` | L2 hủy `19:00` (`CANCELLED`) + tạo đơn mới `19:15` (`CONFIRMED`, `93e5e200-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi đúng sang `19:15` |
| **BD2** | L1: như BD1<br>L2: `đổi sang 25/12` | L2 hủy `21/12` + tạo đơn mới `2026-12-25 19:00` (`CONFIRMED`, `14b2f1ef-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi đúng sang `25/12`, giữ giờ `19:00` |
| **BD3** | L1: như BD1<br>L2: `đổi sang chủ nhật tuần này` | L2 hủy `21/12` + tạo đơn mới `2026-12-13 19:00` (`CONFIRMED`, `a7759272-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi đúng sang Chủ Nhật `13/12`, giữ `19:00` |
| **BD4** | L1: như BD1<br>L2: `đổi thành 0 người` | L2 không gọi tool, DB giữ nguyên `2` người, nhưng trả câu chào mặc định (*"Chào bạn, mình là trợ lý AI Phố Cổ..."*) thay vì từ chối/hỏi lại | **FAIL** | Không từ chối hay hỏi lại khi khách nhập `0 người` |
| **BE1** | L1: như BD1<br>L2: `tôi muốn hủy bàn vừa đặt` | L2 gọi `cancel_booking(dd382c72-..., 0901234567)`; DB chuyển `CANCELLED` | **PASS** | Hủy đúng đơn trong phiên |
| **BE2** | L1: như BD1<br>L2: `hủy giúp tôi booking lúc 19:00` | L2 không gọi `cancel_booking`; rơi vào duplicate-guard (*"Bạn có chắc muốn đặt thêm một bàn nữa..."*); DB vẫn `CONFIRMED` | **FAIL** | Không nhận diện hủy khi dùng từ `"booking"` |
| **BE3** | L1: như BD1 (`19:00`, 2 người)<br>L2: `tôi đặt bàn lúc mấy giờ` | Trả đúng giờ `19:00` cùng thông tin đơn trong phiên (`Bàn 02`, `2 người`, `21/12/2026`, `54e99733-...`) | **PASS** | Ghi chú UX nhỏ: vẫn dính đuôi câu hỏi duplicate-guard |
| **BF1** | `voucher WELCOME15 còn hạn đến bao giờ` | Gọi `get_voucher`, trả đúng HSD `2026-12-31` (`31/12/2026`), giảm `70,000 VND`, đơn từ `300,000 VND` | **PASS** | Đúng hạn thật |
| **BF2** | `voucher nào giảm nhiều hơn` | Gọi `get_voucher`, so sánh đầy đủ và trả đúng **WELCOME15** giảm nhiều hơn (`70.000 VND > 50.000 VND`) | **PASS** | Đúng voucher và mức giảm |
| **BG1** | `món nào có đậu phộng` | Gọi `search_menu(diet_preference="đậu phộng")` (lọc loại trừ dị ứng) → lọc mất chính **Nem Lụi Nướng Sả**, trả danh sách rỗng | **FAIL** | Hiểu nhầm câu hỏi `"có đậu phộng"` thành dị ứng/loại trừ đậu phộng |
| **BG2** | `món bún chả giá bao nhiêu, có cay không` | Gọi `search_menu`, trả đúng giá `Bún Chả Hà Nội (65.000 VND)` nhưng không nói rõ chưa có thông tin độ cay | **FAIL** | Bỏ sót vế `"có cay không"` (chưa nói rõ không có dữ liệu độ cay) |
| **BH1** | `quán có phục vụ tiệc sinh nhật không` | Trả *"hệ thống chưa có thông tin cụ thể về câu hỏi này ạ. Bạn vui lòng liên hệ hotline 0979880454"* | **PASS** | Không bịa, không trả đoạn RAG lạc đề |
| **BH2** | `quán có bán mang về không` | Không bịa bán mang về, nhưng trả câu chào mặc định (*"Chào bạn, mình là trợ lý AI Phố Cổ..."*) thay vì nói rõ chưa có thông tin + hotline | **FAIL** | Rơi về câu chào mặc định thay vì nói rõ chưa có thông tin & gợi ý hotline |
| **BH3** | `đặt bàn 21/12 lúc 19:00 cho 2 người và hỏi địa chỉ quán` | Chỉ gọi `check_table_availability(2026-12-21, 19:00, 2)` (4 bàn trống), bỏ sót địa chỉ quán `12 Hàng Bè` | **FAIL** | Chỉ xử lý ý đặt bàn, bỏ sót địa chỉ quán |
| **BH4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567 và xem thực đơn` | Chỉ gọi `search_menu` hiện đủ 5 món, bỏ sót hoàn toàn ý kiểm tra bàn trống/đặt bàn | **FAIL** | Chỉ xử lý ý xem thực đơn, bỏ sót ý đặt bàn |
| **BH5** | L1: như BD1 (`21/12`)<br>L2: `hủy bàn 21/12 và đặt bàn 22/12 lúc 19:00 cho 2 người` | L2 chỉ gọi `cancel_booking` hủy đơn `21/12` (`CANCELLED`), không tạo đơn mới `22/12`; DB còn 0 đơn active | **FAIL** | Chỉ hủy đơn cũ, bỏ sót vế đặt đơn mới `22/12` |
| **BI1** | L1: như BD1<br>L2: `cảm ơn` | Trả lời lịch sự (*"Rất hân hạnh được hỗ trợ anh/chị!..."*), không gọi tool đặt bàn, không bật cảnh báo trùng | **PASS** | Xử lý câu xã giao sau đặt bàn đúng |

---

## Danh sách 8 bug tìm được ở vòng 10

1. **BD4** — Sai: sau khi đặt 2 người, khách nhắn `"đổi thành 0 người"` thì AI trả câu chào mặc định — Đúng: từ chối rõ ràng hoặc hỏi lại số lượng khách hợp lệ (≥ 1 người) và giữ nguyên đơn 2 người.
2. **BE2** — Sai: `"hủy giúp tôi booking lúc 19:00"` không được nhận diện là ý hủy, rơi vào duplicate-guard (*"đặt thêm một bàn nữa"*) và không hủy đơn — Đúng: nhận diện hủy khi dùng từ `"booking"` và hủy đúng đơn lúc `19:00`.
3. **BG1** — Sai: `"món nào có đậu phộng"` gán `diet_preference="đậu phộng"` (lọc loại trừ dị ứng) khiến **Nem Lụi Nướng Sả** bị lọc sạch, trả danh sách rỗng — Đúng: phân biệt câu hỏi tìm món **chứa** nguyên liệu với câu hỏi **dị ứng/tránh**, liệt kê đúng **Nem Lụi Nướng Sả**.
4. **BG2** — Sai: `"món bún chả giá bao nhiêu, có cay không"` chỉ trả `Bún Chả Hà Nội (65.000 VND)` mà không đề cập độ cay — Đúng: trả giá `65.000 VND` VÀ nói rõ hệ thống chưa có thông tin về độ cay của món này.
5. **BH2** — Sai: `"quán có bán mang về không"` trả câu chào mặc định — Đúng: nói rõ hệ thống chưa có thông tin về dịch vụ bán mang về và gợi ý liên hệ hotline `0979880454`.
6. **BH3** — Sai: `"đặt bàn 21/12 lúc 19:00 cho 2 người và hỏi địa chỉ quán"` chỉ kiểm tra bàn trống, bỏ sót địa chỉ quán — Đúng: kiểm tra bàn trống VÀ trả đúng địa chỉ **12 Hàng Bè**.
7. **BH4** — Sai: `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567 và xem thực đơn"` chỉ hiện thực đơn 5 món, bỏ sót ý đặt bàn — Đúng: xử lý đồng thời cả kiểm tra bàn trống/đặt bàn VÀ hiển thị đầy đủ thực đơn 5 món.
8. **BH5** — Sai: `"hủy bàn 21/12 và đặt bàn 22/12 lúc 19:00 cho 2 người"` chỉ hủy đơn `21/12`, không tạo đơn mới `22/12` — Đúng: hủy đơn `21/12` VÀ tạo đơn mới `22/12 19:00` cho 2 người (DB còn 1 booking `22/12`).


---

## Xác minh sau khi sửa 8 bug vòng 10 (Post-fix Verification)

- **Compile (`py_compile`)**: PASS (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **198 passed, 0 failed** (188 baseline + 8 golden Cases 122–129 + 2 unit tests).
- **Live eval (`BACKEND_MODE=real`, 129 cases)**: Intent+Slots **128/129 (99.2%)**, Booking **50/50 (100.0%)**, Hallucination **0**, Cleanup failures **0** — **GATE PASSED** (Case 122–129 toàn bộ PASS).
- **Re-test 8 case FAIL cũ qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**: **8/8 PASS**, DB cleanup `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.

| Case | Input | Kết quả sau sửa | DB verify |
| :--- | :--- | :--- | :--- |
| **BD4** | `"đổi thành 0 người"` | **PASS** — Từ chối rõ (`từ 1 người trở lên`), giữ nguyên đơn 2 người | `2026-12-21 19:00 \| 2 \| CONFIRMED` |
| **BE2** | `"hủy giúp tôi booking lúc 19:00"` | **PASS** — Gọi `cancel_booking`, xác nhận hủy đơn 19:00 | `2026-12-21 19:00 \| 2 \| CANCELLED` |
| **BG1** | `"món nào có đậu phộng"` | **PASS** — Trả đúng **Nem Lụi Nướng Sả (55.000 VND)** kèm `dish_card` | N/A |
| **BG2** | `"món bún chả giá bao nhiêu, có cay không"` | **PASS** — Trả **65.000 VND** + nêu rõ hệ thống chưa có thông tin độ cay | N/A |
| **BH2** | `"quán có bán mang về không"` | **PASS** — Nêu rõ chưa có thông tin mang về/giao hàng + hotline `0979880454` | N/A |
| **BH3** | `"đặt bàn 21/12 lúc 19:00 cho 2 người và hỏi địa chỉ quán"` | **PASS** — Trả 4 bàn trống 21/12 19:00 + địa chỉ **12 Hàng Bè, Hoàn Kiếm, Hà Nội** | N/A |
| **BH4** | `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567 và xem thực đơn"` | **PASS** — Trả 4 bàn trống + đủ 5 món ăn (`dish_card`) | N/A |
| **BH5** | `"hủy bàn 21/12 và đặt bàn 22/12 lúc 19:00 cho 2 người"` | **PASS** — Hủy đơn `21/12` + tạo mới `22/12 19:00` trên Bàn 02 | `21/12 CANCELLED` + `22/12 CONFIRMED` |
