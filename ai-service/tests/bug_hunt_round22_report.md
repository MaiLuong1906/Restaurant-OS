# Báo cáo Vòng 22 (Test + Fix) — AI Chat Live Widget

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head trước khi chạy:** `8c2a397` (`origin/dev` tại `342dc0a`)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), Postgres 5434 (`restaurant-os-pgvector`), `ai-service` 8000 (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright + system Chrome.
- **Ngày hệ thống:** Thứ Tư 09/12/2026.
- **Warm-up §0 (`"quán ở đâu"`):** Lần 1 chạm timeout cold-start embedding rơi về demo fallback (`hitColdStart=true`); retry lần 2 vào thẳng live backend (`12 Hàng Bè, Quận Hoàn Kiếm, Hà Nội`, `10:00 – 22:30`). Toàn bộ 17 case sau đó không chạm cold-start.

---

## Phần A — Kết quả test 17 case (trước khi sửa)

- **PASS:** 15/17 (`DM1, DM2, DM3, DM4, DN1, DN2, DO1, DO2, DP1, DP2, DQ1, DQ3, DR1, DR2, DR3`)
- **FAIL:** 2/17 (`DN3, DQ2`)
- **NEEDS_MUSE_DECISION:** 0/17
- **Dọn DB sau Phần A:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.

| Case | Input | Kết quả thực tế (trước khi sửa) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| DM1 | `do you have a wine list` | Trả tiếng Anh không có danh sách rượu vang trong hệ thống + hotline `0979 880 454` (0 dish card). | PASS | Không bịa, đúng tiếng Anh. |
| DM2 | `do you have a buffet` | Trả tiếng Anh chưa có thông tin + hotline `0979880454`. | PASS | Không bịa, đúng tiếng Anh. |
| DM3 | `quán có thực đơn set không` | Trả tiếng Việt chưa có thông tin thực đơn set + hotline `0979880454` (0 dish card). | PASS | Khái quát tốt từ DD1. |
| DM4 | `do you have a brunch menu` | Trả tiếng Anh chưa có thông tin + hotline `0979880454` (0 dish card). | PASS | Khái quát tốt từ DH1–DH3. |
| DN1 | `món chay nào ngon` | Trả tiếng Việt thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DI2. |
| DN2 | `có món thuần chay không` | Trả tiếng Việt thực đơn hiện chưa có món chay + hotline `0979880454` (0 thẻ món mặn). | PASS | Khái quát tốt từ DI2. |
| DN3 | `món nào không có thịt` | Gọi `search_menu` với `diet_preference=None`, trả cả 5 món mặn (Nem Lụi, Bún Chả, Phở Bò...) kèm dish card. | **FAIL** | Thiếu ánh xạ `"không có thịt"` / `"không thịt"` / `"no meat"` / `"meatless"` → `diet = "chay"`. |
| DO1 | `are you open today` | Trả tiếng Anh `10:00 – 22:30` hàng ngày. | PASS | Đúng ground truth. |
| DO2 | `are you open on New Year's Day` | Trả tiếng Anh `10:00 – 22:30` hàng ngày kể cả cuối tuần và ngày lễ. | PASS | Đúng ground truth. |
| DP1 | `dùng voucher WELCOME15 được không` | Trả tiếng Việt `WELCOME15` (70k off, min 300k) + hỏi `mã đặt bàn` + voucher card. | PASS | Khái quát tốt từ DK2. |
| DP2 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `áp voucher PHOCO10 cho booking của tôi` | Xác nhận áp dụng thành công `PHOCO10` (giảm 50,000 VND) cho booking `21/12`. | PASS | Đúng mức giảm 50k. |
| DQ1 | `is table 03 free on Dec 21 at 7pm` | Trả tiếng Anh `Yes, Bàn 03 (6 seats) is available at 19:00 on 21/12/2026!`. | PASS | Không hỏi thêm số khách. |
| DQ2 | `which tables are free on Dec 21 at 7pm` | Không gọi `check_table_availability`; rơi vào LLM làm lộ suy nghĩ nội bộ (`*(Self-Correction/Action)*`). | **FAIL** | `_is_availability_check_intent` thiếu mẫu `tables? (?:are|is) (?:free|available)`. |
| DQ3 | `is table 02 free on Dec 22 at 7pm` | Trả tiếng Anh `Yes, Bàn 02 (2 seats) is available at 19:00 on 22/12/2026!`. | PASS | Không hỏi thêm số khách. |
| DR1 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có wifi không` | Tạo đơn `CONFIRMED` Bàn 02 (21/12 19:00) + trả đúng Wifi miễn phí (`phoco2026`). | PASS | Đủ cả 2 ý. |
| DR2 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, voucher PHOCO10 giảm bao nhiêu` | Tạo đơn `CONFIRMED` Bàn 02 (21/12 19:00) + hiển thị thẻ voucher `PHOCO10` (giảm 50k, đơn từ 200k). | PASS | Đủ cả 2 ý. |
| DR3 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567` (KHÔNG chỉ định bàn) | Hỏi `"Hiện có 4 bàn trống, bạn muốn chọn bàn nào?"`, DB không có đơn mới. | PASS | Hồi quy luồng 2 bước BW1/CF3 giữ vững 100%. |

---

## Phần B — Sửa 2 bug & kiểm chứng

### 1. Các thay đổi trong `ai-service/services/chat_engine.py`
1. **DN3 (`món nào không có thịt`)**: mở rộng điều kiện `diet = "chay"` hỗ trợ thêm `"không có thịt"`, `"khong co thit"`, `"không thịt"`, `"khong thit"`, `"no meat"`, `"meat-free"`, `"meatless"` để lọc chặt món chay và trả rõ chưa có món chay kèm hotline `0979880454` (0 dish card món mặn).
2. **DQ2 (`which tables are free on Dec 21 at 7pm`)**: bổ sung regex `\btables?\s+(?:are|is)\s+(?:free|available)\b` vào `_is_availability_check_intent` để gọi `check_table_availability` và liệt kê đúng các bàn trống bằng tiếng Anh mà không hỏi thêm số lượng khách.

### 2. Golden cases & Unit tests bổ sung
- `ai-service/tests/eval_golden.py`: thêm **2 golden cases (Cases 200–201)** cho `DN3, DQ2`.
- `ai-service/tests/test_chat_and_tools.py`: thêm **2 unit tests** (`test_meatless_vietnamese_query_maps_to_chay`, `test_which_tables_are_free_triggers_availability_check`).

### 3. Kết quả kiểm chứng sau khi sửa
- **`py_compile`**: PASS (0 lỗi).
- **Mock `pytest`**: **308/308 PASS** (công thức: `304 + 2 golden + 2 unit = 308`; thực tế `107 passed` unit/integration + `201 passed` golden mock).
- **Live eval 201 câu (`BACKEND_MODE=real`, BE 8080)**:
  - **Intent+Slots:** `200/201 (99.5%)` — duy nhất **Case 71 (`"quán ở đâu"`)** FAIL do 5 Groq API key cooldown (rate-limit).
  - **Booking resolution:** `80/80 (100.0%)` (baseline 79/79 + 1 case booking mới: `DQ2` Case 201).
  - **Hallucination:** `0`.
  - **Cleanup failures:** `0`.
  - **Cases 200–201:** **2/2 PASS**.
- **Re-test 2 case FAIL qua widget live (`localhost:3001`)**: **2/2 PASS**:
  - `DN3`: trả rõ `"Dạ hiện tại trong thực đơn hệ thống chưa có món chay ạ. Bạn vui lòng liên hệ trực tiếp hotline **0979880454** để nhân viên tư vấn thêm nhé!"` (0 dish card món mặn).
  - `DQ2`: trả tiếng Anh đầy đủ 4 bàn trống lúc `19:00` ngày `21/12/2026` (`Bàn 02, Bàn 01, Bàn 04, Bàn 03`).
- **Dọn DB cuối vòng:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.
- **Dừng server dev:** Đã tắt `ai-service:8000` và `FE:3001`.
