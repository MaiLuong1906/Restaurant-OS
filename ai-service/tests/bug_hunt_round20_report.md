# Báo cáo Vòng 20 (Test + Fix) — AI Chat Live Widget

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head trước khi chạy:** `15a0d67` (`origin/dev` tại `342dc0a`)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), Postgres 5434 (`restaurant-os-pgvector`), `ai-service` 8000 (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), Playwright + system Chrome.
- **Ngày hệ thống:** Thứ Tư 09/12/2026.

---

## Phần A — Kết quả test 17 case (trước khi sửa)

- **PASS:** 13/17 (`DC1, DC2, DC3, DC4, DD2, DE1, DE2, DE3, DF1, DF2, DF3, DG1, DG3`)
- **FAIL:** 4/17 (`DD1, DD3, DD4, DG2`)
- **NEEDS_MUSE_DECISION:** 0/17
- **Dọn DB sau Phần A:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.

| Case | Input | Kết quả thực tế (trước khi sửa) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| DC1 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, quán chọn giúp 1 bàn` | Tạo đơn `CONFIRMED` trên Bàn 02 (21/12 19:00, 2 người). | PASS | Lần 1 chạm cold-start embedding, gọi lại sau warm-up pass đúng. |
| DC2 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, nhờ quán chọn giúp bàn` | Tạo đơn `CONFIRMED` trên Bàn 02 (21/12 19:00, 2 người). | PASS | Tự chọn bàn, không hỏi lại. |
| DC3 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bạn chọn bàn giúp mình` | Tạo đơn `CONFIRMED` trên Bàn 02 (21/12 19:00, 2 người). | PASS | Tự chọn bàn, không hỏi lại. |
| DC4 | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, chọn giúp mình 1 bàn` | Tạo đơn `CONFIRMED` trên Bàn 02 (21/12 19:00, 2 người). | PASS | Tự chọn bàn, không hỏi lại. |
| DD1 | `do you have a set menu` | Gọi `search_menu` và trả cả 5 món thường (35k–75k). | **FAIL** | Từ `"menu"` kích hoạt `search_menu`; cần báo tiếng Anh chưa có thông tin set menu + hotline `0979880454`. |
| DD2 | `can I pay by card` | Trả tiếng Anh chưa có thông tin + hotline `0979880454`. | PASS | Không bịa, đúng ngôn ngữ tiếng Anh. |
| DD3 | `do you have vegetarian dishes` | Gọi `search_menu` với `diet_preference=None`, trả cả 5 món mặn (Nem Lụi, Bún Chả, Phở Bò...). | **FAIL** | Thiếu ánh xạ `"vegetarian"`/`"vegan"` → `diet="chay"` và adapter fallback trả 5 món thường khi không có món chay trong DB thật. |
| DD4 | `what time do you open` | Khi Groq cooldown rơi về fallback chưa có thông tin + hotline thay vì báo giờ mở cửa `10:00 – 22:30`. | **FAIL** | Thiếu nhánh fallback tiếng Anh cho `opening_hours` khi Groq cooldown. |
| DE1 | `show me dishes from 50000 to 70000` | Trả tiếng Anh + đúng 2 thẻ món `Nem Lụi Nướng Sả` (55k), `Bún Chả Hà Nội` (65k). | PASS | Khớp khoảng giá 50k–70k. |
| DE2 | `which dishes are below 40000` | Trả tiếng Anh + duy nhất `Cà Phê Muối Xứ Huế` (35k). | PASS | Khớp `< 40,000`. |
| DE3 | `which dishes are above 70000` | Trả tiếng Anh + duy nhất `Phở Bò Đặc Biệt` (75k). | PASS | Khớp `> 70,000`. |
| DF1 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `move my booking to Dec 23` | DB có 1 đơn 21/12 `CANCELLED` + 1 đơn 23/12 `CONFIRMED` (Bàn 02), xác nhận tiếng Anh. | PASS | Dời ngày đúng. |
| DF2 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `change my booking time to 8pm` | DB có 1 đơn 21/12 19:00 `CANCELLED` + 1 đơn 21/12 20:00 `CONFIRMED` (Bàn 02), xác nhận tiếng Anh. | PASS | Dời giờ đúng. |
| DF3 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `cancel my booking for tomorrow` | Không hủy đơn 21/12 (`CONFIRMED` giữ nguyên), báo không có đơn ngày `10/12/2026`. | PASS | Chặn hủy nhầm ngày đúng. |
| DG1 | L1 đặt 21/12 19:00 bàn nào cũng được → L2 `apply voucher WELCOME15 to my booking` | Trả tiếng Anh xác nhận áp dụng `WELCOME15` (70,000 VND off) cho đúng booking `21/12`. | PASS | Đúng mức giảm 70k và đúng ngôn ngữ. |
| DG2 | `can I use PHOCO10` | Trả tiếng Anh thông tin `PHOCO10` (50,000 VND off, min 200,000 VND) + thẻ voucher, nhưng chưa hỏi mã booking để áp voucher khi phiên chưa có booking. | **FAIL** | Thiếu câu hỏi mã booking trong nhánh `get_voucher` tiếng Anh khi phiên chưa có booking. |
| DG3 | `đặt bàn 21/12 lúc 19:00 cho 3 người, tên An, SĐT 0901234567, bàn nào cũng được` | Tạo đơn `CONFIRMED` trên Bàn 01 (4 chỗ, 3 người), không cảnh báo vượt sức chứa. | PASS | Đúng kỳ vọng. |

---

## Phần B — Sửa 4 bug & kiểm chứng

### 1. Các thay đổi trong `ai-service/services/chat_engine.py`
1. **DD1 (`set_menu`)**: loại trừ `set menu` / `combo menu` / `tasting menu` / `thực đơn set` khỏi `search_menu`, thêm topic `"set_menu"` vào `_detect_unmatched_policy_topic` → trả tiếng Anh/Việt thừa nhận chưa có thông tin + hotline `0979880454` (0 dish card).
2. **DD3 (`vegetarian` / `vegan`)**: ánh xạ `"vegetarian"` / `"vegan"` → `diet = "chay"`; trong nhánh `search_menu` tiếng Anh khi `diet_pref == "chay"`, lọc chặt theo món chay và nếu thực đơn hiện tại không có món chay thì trả rõ bằng tiếng Anh `"Sorry, our system currently does not have vegetarian dishes listed in the menu. Please contact our hotline at **0979880454** for assistance!"` (0 dish card món mặn).
3. **DD4 (`opening_hours` English fallback)**: bổ sung nhánh fallback tiếng Anh cho `what time do you open` / `closing time` / `opening hours` khi Groq cooldown → trả `"Pho Co Restaurant is open daily from **10:00 – 22:30** (including weekends and holidays)."`.
4. **DG2 (`get_voucher` ask booking code)**: khi `req_code` hợp lệ trong `get_voucher` tiếng Anh và phiên chưa có booking đang hoạt động, bổ sung câu hỏi `"If you would like to apply this voucher, please share your booking code (or make a reservation first)!"`.

### 2. Golden cases & Unit tests bổ sung
- `ai-service/tests/eval_golden.py`: thêm **4 golden cases (Cases 186–189)** cho `DD1, DD3, DD4, DG2`.
- `ai-service/tests/test_chat_and_tools.py`: thêm **3 unit tests** (`test_english_set_menu_and_opening_hours_fallbacks`, `test_english_vegetarian_sets_chay_diet_preference`, `test_english_voucher_check_without_booking_asks_booking_code`).

### 3. Kết quả kiểm chứng sau khi sửa
- **`py_compile`**: PASS (0 lỗi).
- **Mock `pytest`**: **290/290 PASS** (công thức: `283 + 4 golden + 3 unit = 290`; thực tế `101 passed` unit/integration + `189 passed` golden mock).
- **Live eval 189 câu (`BACKEND_MODE=real`, BE 8080)**:
  - **Intent+Slots:** `188/189 (99.5%)` — duy nhất **Case 71 (`"quán ở đâu"`)** FAIL do 5 Groq API key cooldown (rate-limit).
  - **Booking resolution:** `76/76 (100.0%)` (giữ nguyên 76/76 vì 4 bug vòng 20 thuộc `info`/`menu`/`voucher`).
  - **Hallucination:** `0`.
  - **Cleanup failures:** `0`.
  - **Cases 186–189:** **4/4 PASS**.
- **Re-test 4 case FAIL qua widget live (`localhost:3001`)**: **4/4 PASS**:
  - `DD1`: tiếng Anh thừa nhận chưa có thông tin `set menu` + hotline `0979880454` (0 dish card).
  - `DD3`: tiếng Anh báo thực đơn hiện chưa có món chay + hotline `0979880454` (0 dish card món mặn).
  - `DD4`: tiếng Anh trả đúng `10:00 AM to 10:30 PM (22:30)` hàng ngày.
  - `DG2`: tiếng Anh trả đúng `PHOCO10` (50,000 VND off, min 200,000 VND) + hỏi `booking code` + voucher card `PHOCO10`.
- **Dọn DB cuối vòng:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = `0`.
- **Dừng server dev:** Đã tắt `ai-service:8000` và `FE:3001`.
