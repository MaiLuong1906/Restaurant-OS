# Báo Cáo Bug Hunt Vòng 9 — 17 Case Qua Widget Live

- **Nhánh**: `ai/huy/fix-chat-booking-slots` (head `2329245`, chỉ test — không sửa code)
- **Môi trường**: Live (`FE:3001` `NEXT_PUBLIC_AI_CHAT_MODE=live` → `ai-service:8000` `BACKEND_MODE=real` → `BE:8080` → Postgres `5434`)
- **Ngày test**: Thứ Ba `08/12/2026` (ngày mai `09/12`, thứ Bảy tuần này `12/12`, `21/12` thứ Hai, `22/12` thứ Ba)
- **Ground-truth kiểm tra trước khi chấm**:
  - Voucher thật: `PHOCO10` (giảm `50.000 VND`, đơn tối thiểu `200.000 VND`, HSD `31/12/2026`), `WELCOME15` (giảm `70.000 VND`, đơn tối thiểu `300.000 VND`, HSD `31/12/2026`).
  - Món `< 50.000 VND`: `Cà Phê Muối Xứ Huế` (`35.000 VND`), `Trà Mãng Cầu Đắk Lắk` (`40.000 VND`); các món `≥ 50.000 VND`: `Nem Lụi Nướng Sả` (55.000), `Bún Chả Hà Nội` (65.000), `Phở Bò Đặc Biệt` (75.000). Bảng `dishes` không có trường calo.
  - `ai_documents` mục 1 & 4: giờ mở cửa `10:00 - 22:30`; Wifi **có** (miễn phí tốc độ cao phủ sóng toàn bộ quán, mật khẩu `phoco2026`).
- **Tổng kết**: **12/17 PASS** (`AY1`, `AY3`, `AY6`, `AZ1`, `AZ2`, `AZ3`, `AZ4`, `BA1`, `BA2`, `BB1`, `BC2`, `BC3`) · **5/17 FAIL** (`AY4`, `AY5`, `BB2`, `BC1`, `BC4`)
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone IN ('0901234567', '0907654321')` = **0**.

---

## Bảng kết quả 17 case

| Case | Input | Tool gọi & Kết quả thực tế | Kết quả | Ghi chú |
|---|---|---|---|---|
| **AY1** | L1: đặt bàn `21/12 19:00`, 2 người, An, `0901234567`, `Bàn 02`<br>L2: `lùi lại 30 phút` | L2 hủy đơn `19:00` (`CANCELLED`) + tạo đơn mới `19:30` (`CONFIRMED`, `9e7136c9-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi đúng sang `19:30` |
| **AY3** | L1: như AY1<br>L2: `đổi sang thứ 7 tuần này` | L2 hủy `21/12` (`CANCELLED`) + tạo đơn mới `2026-12-12 19:00` (`CONFIRMED`, `be1bb46f-...`); DB chỉ còn 1 đơn active | **PASS** | Đổi đúng sang thứ Bảy `12/12`, giữ `19:00` |
| **AY4** | L1: như AY1<br>L2: `đổi sang tuần sau` | L2 không gọi tool; trả fallback *"chưa có thông tin cụ thể, liên hệ hotline 0979880454"*; DB giữ nguyên `21/12` | **FAIL** | Không hỏi khách chọn ngày nào trong tuần sau |
| **AY5** | L1: như AY1 (2 người)<br>L2: `bớt 1 người` | L2 không gọi tool; rơi vào cảnh báo trùng SĐT (`AH2`); DB giữ nguyên `2` người | **FAIL** | Không giảm số người từ 2 xuống 1 |
| **AY6** | L1: như AY1 (2 người)<br>L2: `thêm 2 người nữa` | L2 hủy `Bàn 02` (2 người) + tạo đơn mới `Bàn 01` (**4 người**, `CONFIRMED`, `e4697c1d-...`); DB chỉ còn 1 đơn active | **PASS** | Tăng đúng sang 4 người, tự chuyển bàn đủ chỗ |
| **AZ1** | L1: như AY1 (`An`, `Bàn 02`)<br>L2: `đổi tên thành Nguyễn Văn A` | L2 hủy đơn cũ + tạo đơn mới `customer_name="Nguyễn Văn A"`, giữ nguyên `Bàn 02` (`CONFIRMED`); DB chỉ còn 1 đơn active | **PASS** | Đủ 3 từ `"Nguyễn Văn A"`, giữ đúng bàn cũ |
| **AZ2** | L1: như AY1 (`An`, `0901234567`)<br>L2: `đổi SĐT thành 0907654321` | L2 hủy đơn cũ bằng SĐT cũ + tạo đơn mới `customer_phone="0907654321"`, giữ tên `An` và `Bàn 02` (`CONFIRMED`); DB chỉ còn 1 đơn active | **PASS** | Đổi đúng SĐT mới, giữ nguyên tên `An` |
| **AZ3** | L1: như AY1<br>L2: `hủy bàn 21/12 lúc 19:00` | L2 gọi `cancel_booking(f330e1bf-..., 0901234567)`; DB chuyển `CANCELLED` | **PASS** | Hủy đúng booking khớp ngày + giờ |
| **AZ4** | L1: như AY1 (`tên An`)<br>L2: `hủy bàn của An` | L2 gọi `cancel_booking(a8933fde-..., 0901234567)`; DB chuyển `CANCELLED` | **PASS** | Hủy đúng booking của An |
| **BA1** | L1: như AY1 (không voucher)<br>L2: `dùng voucher WELCOME15 cho booking này` | L2 gọi `redeem_voucher(WELCOME15, 69a906fd-...)`, áp dụng thành công giảm **70,000 VND** | **PASS** | Áp đúng voucher và mức giảm 70.000 VND |
| **BA2** | `có voucher nào không` | Gọi `get_voucher`, hiện đúng 2 voucher thật (`PHOCO10` 50.000đ/200.000đ, `WELCOME15` 70.000đ, HSD `2026-12-31`) | **PASS** | Đúng dữ liệu thật, không bịa |
| **BB1** | `món nào dưới 50.000` | Gọi `search_menu(budget_max=50000)`, trả đúng 2 món: `Cà Phê Muối Xứ Huế (35.000 VND)` và `Trà Mãng Cầu Đắk Lắk (40.000 VND)` | **PASS** | Lọc đúng `< 50.000 VND` |
| **BB2** | `món phở bò có bao nhiêu calo` | Gọi `search_menu`, chỉ trả *"Quán gửi bạn danh sách món ăn tham khảo: Phở Bò Đặc Biệt (75.000 VND) ạ!"*, không nói rõ thiếu thông tin calo | **FAIL** | Không nêu rõ hệ thống chưa có dữ liệu calo |
| **BC1** | `quán có wifi không` | Không gọi tool; trả fallback *"chưa có thông tin cụ thể, liên hệ hotline 0979880454"* dù RAG có mục Wifi (`phoco2026`) | **FAIL** | Bỏ sót thông tin Wifi thật có sẵn trong RAG |
| **BC2** | `đặt bàn cho 20 người có được không` | Không gọi tool; cảnh báo bàn đơn tối đa **6 người**, đề xuất tách/ghép bàn hoặc gọi hotline `0979880454`, hỏi ngày/giờ | **PASS** | Cảnh báo đúng sức chứa, không chấp nhận 20 người/1 bàn |
| **BC3** | `đặt bàn 21/12 lúc 19:00 cho 2 người và dùng voucher PHOCO10` | Gọi cả `get_voucher` (hiện `voucher_card` `PHOCO10` 50.000đ/200.000đ) và `check_table_availability(2026-12-21, 19:00, 2)` (4 bàn trống) | **PASS** | Xử lý đầy đủ cả 2 ý |
| **BC4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi giờ mở cửa` | Không gọi tool; trả fallback *"chưa có thông tin cụ thể, liên hệ hotline 0979880454"* | **FAIL** | Bỏ sót cả 2 ý (không kiểm tra/đặt bàn và không trả giờ mở cửa `10:00–22:30`) |

---

## Danh sách 5 bug tìm được ở vòng 9

1. **AY4** — Sai: sau khi đặt `21/12`, khách nhắn `"đổi sang tuần sau"` thì AI trả fallback hotline thay vì hỏi rõ ngày — Đúng: hỏi lại khách muốn đổi sang ngày nào trong tuần sau (không tự đoán ngày, giữ nguyên đơn `21/12`).
2. **AY5** — Sai: sau khi đặt 2 người, khách nhắn `"bớt 1 người"` thì AI rơi vào cảnh báo trùng SĐT (`AH2`), DB giữ nguyên `2` người — Đúng: hiểu `"bớt 1 người"` là giảm số khách xuống `1` (hủy đơn cũ + tạo đơn mới 1 người).
3. **BB2** — Sai: hỏi `"món phở bò có bao nhiêu calo"` thì AI chỉ liệt kê món `Phở Bò Đặc Biệt (75.000 VND)` mà không giải thích thiếu thông tin calo — Đúng: nói rõ hệ thống không có thông tin về calo của món này và không bịa con số calo.
4. **BC1** — Sai: hỏi `"quán có wifi không"` thì AI trả *"chưa có thông tin cụ thể, liên hệ hotline"* dù dữ liệu RAG `ai_documents` mục 4 có thông tin Wifi thật — Đúng: trả đúng thông tin Wifi miễn phí tốc độ cao của quán từ RAG (`phoco2026`).
5. **BC4** — Sai: tin đa ý định `"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi giờ mở cửa"` bị trả fallback hotline, bỏ sót cả 2 ý — Đúng: xử lý đồng thời cả kiểm tra bàn trống/đặt bàn VÀ trả đúng giờ mở cửa `10:00–22:30`.


---

## Kiểm chứng sau khi sửa 5 bug vòng 9

- **`py_compile`**: PASS (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock `pytest`**: **188 passed, 0 failed** (67 unit/integration + 121 golden cases).
- **Live eval (`BACKEND_MODE=real`, 121 câu)**:
  - Intent & Slots: **120/121 (99.2%)** — toàn bộ 5 case mới **Case 117–121 đều PASS** (Case 71 `"quán ở đâu"` tạm không có chunk địa chỉ trong top-3 khi Groq cooldown).
  - Booking resolution: **47/47 (100.0%)** (45 baseline + 2 case mới AY5, BC4).
  - Hallucination: **0** · Cleanup failures: **0** · **GATE PASSED**.
- **Re-test trực tiếp 5 case từng FAIL qua widget live (`localhost:3001` → `ai-service:8000` → `backend:8080`)**:
  - **AY4** (`đổi sang tuần sau`): **PASS** — hỏi rõ chọn **ngày nào trong tuần sau**, giữ nguyên đơn `21/12/2026` (`CONFIRMED`).
  - **AY5** (`bớt 1 người`): **PASS** — hủy đơn cũ `2 người` (`CANCELLED`), tạo đơn mới `1 người` (`CONFIRMED`, `Bàn 02`).
  - **BB2** (`món phở bò có bao nhiêu calo`): **PASS** — nói rõ hệ thống **chưa có thông tin về calo / thành phần dinh dưỡng** của **Phở Bò Đặc Biệt**, không bịa số.
  - **BC1** (`quán có wifi không`): **PASS** — trả đúng mục Wifi thật từ RAG (`Wifi miễn phí tốc độ cao phủ sóng toàn bộ quán, mật khẩu: phoco2026`).
  - **BC4** (`đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, hỏi giờ mở cửa`): **PASS** — gọi `check_table_availability` (4 bàn trống `21/12 19:00`) VÀ trả đúng giờ mở cửa `10:00 – 22:30`.
- **Dọn DB sau test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
