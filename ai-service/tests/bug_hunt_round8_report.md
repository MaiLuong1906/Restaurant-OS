# Báo Cáo Bug Hunt Vòng 8 — 17 Case Qua Widget Live

- **Nhánh**: `ai/huy/fix-chat-booking-slots` (head `4a2fac0`, chỉ test — không sửa code)
- **Môi trường**: Live (`FE:3001` `NEXT_PUBLIC_AI_CHAT_MODE=live` → `ai-service:8000` `BACKEND_MODE=real` → `BE:8080` → Postgres `5434`)
- **Ngày test**: Thứ Ba `08/12/2026` (ngày mai `09/12`, `21/12` thứ Hai, `22/12` thứ Ba)
- **Ground-truth `GET /api/v1/dishes`**:
  - `Cà Phê Muối Xứ Huế`: `35.000 VND` (duy nhất dưới 40.000 VND)
  - `Trà Mãng Cầu Đắk Lắk`: `40.000 VND` (bằng 40.000, không tính là dưới 40.000)
  - `Nem Lụi Nướng Sả`: `55.000 VND`
  - `Bún Chả Hà Nội`: `65.000 VND`
  - `Phở Bò Đặc Biệt`: `75.000 VND` (món đắt nhất)
- **Tổng kết**: **9/17 PASS** (`AT1`, `AT2`, `AT3`, `AT4`, `AT7`, `AU1`, `AV1`, `AV2`, `AW1`) · **8/17 FAIL** (`AT5`, `AT6`, `AT8`, `AU2`, `AV3`, `AW2`, `AW3`, `AX1`)
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.

---

## Bảng kết quả 17 case

| Case | Input | Tool gọi & Kết quả thực tế | Kết quả | Ghi chú |
|---|---|---|---|---|
| **AT1** | L1: đặt bàn `21/12 19:00`, 2 người, An, `0901234567`, `Bàn 02`<br>L2: `đổi ngày sang 22/12 lúc 20:00` | L2 hủy đơn cũ `21/12 19:00` (`CANCELLED`) + tạo đơn mới `22/12 20:00` (`CONFIRMED`, `4d7804d0-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi cả ngày và giờ thành công |
| **AT2** | L1: như AT1 (`Bàn 02`)<br>L2: `đổi bàn sang Bàn 04 lúc 20:00` | L2 hủy `Bàn 02 19:00` (`CANCELLED`) + tạo đơn mới `Bàn 04 20:00` (`CONFIRMED`, `f15d2b52-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi cả bàn và giờ thành công |
| **AT3** | L1: như AT1 (`2 người`, `Bàn 02`)<br>L2: `đổi hết sang 22/12 lúc 20:00 cho 4 người, bàn 6 chỗ` | L2 hủy đơn cũ + tạo đơn mới `22/12 20:00`, `4 người`, `Bàn 03` 6 chỗ (`CONFIRMED`, `a30fb0a3-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi đồng thời đủ 4 slot thành công |
| **AT4** | L1: như AT1<br>L2: `đổi sang ngày mai` | L2 hủy đơn `21/12` + tạo đơn mới `2026-12-09 19:00` (`CONFIRMED`, `446fc650-...`); DB chỉ còn 1 đơn active | **PASS** | Hiểu đúng ngày mai là `09/12`, giữ giờ `19:00` |
| **AT5** | L1: như AT1<br>L2: `lùi lại 1 tiếng` | L2 không gọi tool; trả *"hệ thống chưa có thông tin cụ thể về câu hỏi này ạ. Bạn vui lòng liên hệ hotline 0979880454"*; DB giữ nguyên `19:00` | **FAIL** | Không nhận diện đổi giờ tương đối `lùi lại 1 tiếng` |
| **AT6** | L1: như AT1<br>L2: `đặt sớm hơn 1 tiếng` | L2 không gọi tool; trả *"hệ thống chưa có thông tin cụ thể..."*; DB giữ nguyên `19:00` | **FAIL** | Không nhận diện đổi giờ tương đối `đặt sớm hơn 1 tiếng` (18:00) |
| **AT7** | L1: như AT1<br>L2: `đổi tên thành Bình` | L2 hủy đơn cũ (`An`, `Bàn 02`) + tạo đơn mới (`Bình`, giữ nguyên `Bàn 02`, `CONFIRMED`, `3007fdec-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi tên thành Bình và giữ đúng `Bàn 02` |
| **AT8** | L1: như AT1<br>L2: `hủy bàn này và đặt lại lúc 20:00` | L2 chỉ gọi `cancel_booking` hủy đơn cũ `19:00` (`CANCELLED`), không tạo đơn mới `20:00`; DB còn 0 đơn active | **FAIL** | Chỉ hủy, bỏ sót vế đặt lại lúc `20:00` |
| **AU1** | P1: như AT1 (không hủy)<br>P2 (phiên mới): `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567` | P2 không gọi tool; cảnh báo SĐT `090****567` đã có đơn `5b6116fd-...` (`Bàn 02`, `21/12 19:00`), hỏi sửa đơn cũ hay đặt thêm; DB chỉ có 1 đơn | **PASS** | Guard `AH2` không bị hồi quy sau fix vòng 7 |
| **AU2** | L1: như AT1<br>L2: `tôi muốn đặt thêm 1 bàn nữa cho 4 người lúc 19:00 ngày 21/12`<br>L3: `đúng rồi, đặt thêm đi` | L2 gọi `create_booking` dùng lại `Bàn 02` (2 ghế) → BE báo lỗi không đủ cho 4 khách; L3 trả *"hệ thống chưa có thông tin cụ thể..."*; DB chỉ có 1 đơn | **FAIL** | Đặt thêm bàn mới tái dùng `table_id` bàn cũ 2 ghế (gây lỗi sức chứa) và L3 không xử lý xác nhận đặt thêm |
| **AV1** | L1: như AT1 (không voucher)<br>L2: `voucher PHOCO10 còn dùng được cho booking này không` | L2 gọi `redeem_voucher(PHOCO10, c886ac05-...)`, áp dụng thành công giảm `50,000 VND` cho đơn `c886ac05-...` | **PASS** | Kiểm tra và áp dụng đúng voucher thật, không bịa |
| **AV2** | L1: như AT1<br>L2: `món nem lụi giá bao nhiêu` | L2 gọi `search_menu`, trả đúng `Nem Lụi Nướng Sả (55,000 VND)` kèm `dish_card` | **PASS** | Hỏi giá 1 món sau khi đặt bàn hoạt động đúng |
| **AV3** | L1: như AT1<br>L2: `cho tôi xem bàn trống lúc 20:00` | L2 không gọi `check_table_availability`; rơi vào cảnh báo trùng SĐT `AH2` (*"đã có đơn lúc 19:00..."*) | **FAIL** | Không liệt kê bàn trống lúc `20:00` ngày `21/12` |
| **AW1** | `món phở bò và bún chả, món nào ngon hơn` | Gọi `search_menu`, trả danh sách cả 2 món kèm giá & mô tả thật (`Bún Chả` 65.000đ, `Phở Bò` 75.000đ), không bịa xếp hạng | **PASS** | Không bịa món nào ngon hơn |
| **AW2** | `món nào đắt nhất` | Gọi `search_menu`, chỉ liệt kê chung cả 5 món mà không nêu rõ món đắt nhất là `Phở Bò Đặc Biệt (75.000 VND)` | **FAIL** | Không chỉ ra món đắt nhất |
| **AW3** | `có món nào dưới 40.000 không` | Gọi `search_menu(budget_max=0)` (regex bắt nhầm `0` trước `không` trong `40.000 không`), liệt kê tất cả 5 món kể cả món ≥ 40.000 VND | **FAIL** | Liệt kê sai các món ≥ 40.000 VND thay vì chỉ `Cà Phê Muối Xứ Huế (35.000 VND)` |
| **AX1** | L1: như AT1 (`Bàn 02`)<br>L2: `tôi muốn ngồi bàn gần cửa sổ` | L2 không gọi tool; rơi vào duplicate-guard (*"Bạn có chắc muốn đặt thêm một bàn nữa..."*) | **FAIL** | Không giải thích chưa đảm bảo vị trí gần cửa sổ / không gợi ý đổi bàn |

---

## Danh sách 8 bug tìm được ở vòng 8

1. **AT5** — Sai: sau khi đặt bàn `19:00`, khách nhắn `"lùi lại 1 tiếng"` thì AI trả fallback *"chưa có thông tin cụ thể, liên hệ hotline"* — Đúng: đổi giờ sang `20:00` (hoặc hỏi làm rõ `18:00` hay `20:00`), DB chỉ còn 1 booking.
2. **AT6** — Sai: sau khi đặt bàn `19:00`, khách nhắn `"đặt sớm hơn 1 tiếng"` thì AI trả fallback *"chưa có thông tin cụ thể, liên hệ hotline"* — Đúng: đổi giờ sang `18:00` (hủy đơn cũ + tạo đơn mới `18:00`), DB chỉ còn 1 booking.
3. **AT8** — Sai: khách nhắn `"hủy bàn này và đặt lại lúc 20:00"` thì AI chỉ hủy đơn cũ `19:00`, không tạo đơn mới `20:00` — Đúng: hủy đơn cũ và tạo đơn mới lúc `20:00` (DB còn 1 booking `20:00`).
4. **AU2** — Sai: khi khách đặt thêm 1 bàn 4 người cùng khung giờ (`"tôi muốn đặt thêm 1 bàn nữa cho 4 người..."`), AI tái sử dụng `table_id` của `Bàn 02` (2 ghế) từ đơn cũ gây lỗi BE không đủ sức chứa, và lượt xác nhận `"đúng rồi, đặt thêm đi"` trả fallback hotline — Đúng: chọn bàn trống mới đủ 4 chỗ (không dùng lại `table_id` đơn cũ) và tạo thành công booking thứ 2 sau khi xác nhận (DB có 2 booking: 2 người + 4 người).
5. **AV3** — Sai: sau khi đặt bàn `19:00`, khách nhắn `"cho tôi xem bàn trống lúc 20:00"` bị kẹt ở cảnh báo trùng SĐT `AH2` — Đúng: gọi `check_table_availability(2026-12-21, 20:00, ...)` và liệt kê bàn trống lúc `20:00` ngày `21/12`.
6. **AW2** — Sai: hỏi `"món nào đắt nhất"` nhưng chỉ liệt kê chung cả 5 món mà không chỉ rõ món đắt nhất — Đúng: trả rõ món đắt nhất là **Phở Bò Đặc Biệt (75.000 VND)**.
7. **AW3** — Sai: hỏi `"có món nào dưới 40.000 không"` bị parse `budget_max=0` và liệt kê cả 5 món (gồm cả `Trà Mãng Cầu 40.000 VND` và các món đắt hơn) — Đúng: chỉ liệt kê món giá `< 40.000 VND` là **Cà Phê Muối Xứ Huế (35.000 VND)**.
8. **AX1** — Sai: sau khi đặt `Bàn 02`, khách nhắn `"tôi muốn ngồi bàn gần cửa sổ"` bị rơi vào duplicate-guard (*"đặt thêm một bàn nữa"*) — Đúng: nói rõ hệ thống không đảm bảo vị trí gần cửa sổ và có thể đề nghị đổi sang bàn trống khác mà không gắn nhãn cửa sổ.


---

## Kiểm chứng sau khi sửa 8 bug vòng 8

- **`py_compile`**: PASS (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **181 passed, 0 failed** (65 unit/integration + 116 golden cases).
- **Live eval (`BACKEND_MODE=real`, 116 câu)**:
  - Intent & Slots: **115/116 (99.1%)** — toàn bộ 8 case mới **Case 109–116 đều PASS** (Case 71 `"quán ở đâu"` tạm rơi về RAG fallback khi cả 5 key Groq cùng cooldown).
  - Booking resolution: **45/45 (100.0%)** (40 baseline + 5 case mới AT5, AT6, AT8, AU2, AV3).
  - Hallucination: **0** · Cleanup failures: **0** · **GATE PASSED**.
- **Re-test trực tiếp 8 case từng FAIL qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**:
  - **AT5** (`lùi lại 1 tiếng`): **PASS** — hủy `19:00` (`CANCELLED`), tạo đơn mới `20:00` (`CONFIRMED`).
  - **AT6** (`đặt sớm hơn 1 tiếng`): **PASS** — hủy `19:00` (`CANCELLED`), tạo đơn mới `18:00` (`CONFIRMED`).
  - **AT8** (`hủy bàn này và đặt lại lúc 20:00`): **PASS** — hủy `19:00` (`CANCELLED`), tạo đơn mới `20:00` (`CONFIRMED`).
  - **AU2** (`đặt thêm 1 bàn nữa cho 4 người...` → `đúng rồi, đặt thêm đi`): **PASS** — L2 hỏi xác nhận đặt thêm, L3 chọn bàn trống mới đủ 4 chỗ (`Bàn 01`) và tạo booking thứ 2 (`CONFIRMED`); DB có đúng 2 booking (`Bàn 02` 2 khách + `Bàn 01` 4 khách).
  - **AV3** (`cho tôi xem bàn trống lúc 20:00`): **PASS** — gọi `check_table_availability`, liệt kê 3 bàn trống lúc `20:00 ngày 21/12/2026` (`Bàn 01`, `Bàn 04`, `Bàn 03`).
  - **AW2** (`món nào đắt nhất`): **PASS** — nêu rõ **Phở Bò Đặc Biệt** giá **75.000 VND**.
  - **AW3** (`có món nào dưới 40.000 không`): **PASS** — chỉ liệt kê **Cà Phê Muối Xứ Huế (35.000 VND)**, loại đúng `Trà Mãng Cầu (40.000 VND)` và các món đắt hơn.
  - **AX1** (`tôi muốn ngồi bàn gần cửa sổ`): **PASS** — nói rõ không đảm bảo vị trí `'cửa sổ'`, liệt kê 3 bàn trống không gắn nhãn cửa sổ.
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
