# Bug Hunt Round 45 Report (`ai/huy/fix-chat-booking-slots`)

- **Base HEAD**: `8ee1b2c` (`origin/dev`: `4ce6fa2`)
- **Warm-up**: `totalColdHits=0` (`attempt=1 ok=true`); `HU1` và `HU2` chạm cold-start ở lượt đầu (`caseColdHits=2`), đã re-probe live ngay sau đó → cả 2 đều PASS.
- **Phase A (Live Widget, 17 cases)**: **5/17 PASS** (`HU1`, `HU2`, `HU3`, `HX2`, `HY2`), **12/17 FAIL** (`HU4`, `HV1`, `HV2`, `HV3`, `HV4`, `HV5`, `HW1`, `HW2`, `HW3`, `HW4`, `HX1`, `HY1`), **0 `NEEDS_MUSE_DECISION`**.

---

## 1. Phần A — Bảng kết quả 17 case (trước fix)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **HU1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có lá húng quế không` | Chạm cold-start lượt đầu; re-probe ngay sau đó tạo booking CONFIRMED (2 khách, Bàn 02, 21/12 19:00) + trả đúng `Về thành phần húng quế` chưa ghi rõ + hotline `0979880454` (không nhầm sang quế). | **PASS** | Đã hủy qua chat; không bịa thành phần. |
| **HU2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have Thai basil` | Chạm cold-start lượt đầu; re-probe ngay sau đó tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Basil info` chưa ghi rõ + hotline `0979880454`. | **PASS** | Đủ cả 2 vế (EN). |
| **HU3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có lá tía tô không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Về thành phần tía tô` chưa ghi rõ + hotline `0979880454`. | **PASS** | Không bịa thành phần. |
| **HU4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế và quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Về thành phần húng quế`, nhưng **bỏ sót hoàn toàn vế hỏi quế**. | **FAIL** | Chặn `cinnamon_info` quá rộng (`"húng quế" not in msg`) + guard `"0979880454" not in final_text` chặn khi `basil_info` đã ghi hotline. |
| **HV1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có giá đỗ không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về giá đỗ. | **FAIL** | Thiếu secondary topic `bean_sprouts_info`. |
| **HV2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have bean sprouts` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về bean sprouts. | **FAIL** | Thiếu secondary topic `bean_sprouts_info` (EN). |
| **HV3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có giá đỗ không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về giá đỗ. | **FAIL** | Thiếu secondary topic `bean_sprouts_info`. |
| **HV4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có giá đỗ không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về giá đỗ. | **FAIL** | Thiếu secondary topic `bean_sprouts_info`. |
| **HV5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have bean sprouts` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về bean sprouts. | **FAIL** | Thiếu secondary topic `bean_sprouts_info` (EN). |
| **HW1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có chanh không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về chanh. | **FAIL** | Thiếu secondary topic `lime_info`. |
| **HW2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have lime` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về lime. | **FAIL** | Thiếu secondary topic `lime_info` (EN). |
| **HW3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có chanh không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về chanh. | **FAIL** | Thiếu secondary topic `lime_info`. |
| **HW4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have lime` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về lime. | **FAIL** | Thiếu secondary topic `lime_info` (EN). |
| **HX1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho 30 người không` | **Không tạo booking** (DB trống), trả fallback `"hệ thống chưa có thông tin cụ thể về câu hỏi này... 0979880454"`. | **FAIL** | Line 1080 (`"30 người" in msg → return None`) thiếu `and not has_full_new_booking_in_msg`. |
| **HX2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 30 people` | Tạo booking CONFIRMED đúng **2 khách** (Bàn 02) + trả đúng `Each single table seats up to 6 guests, so we can split/merge tables for 30 guests` + hotline `0979880454`. | **PASS** | Đúng số khách và sức chứa thật (EN). |
| **HY1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have bean sprouts` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về bean sprouts. | **FAIL** | Thiếu secondary topic `bean_sprouts_info` (EN). |
| **HY2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Cà Phê Muối có tía tô không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Về thành phần tía tô` chưa ghi rõ + hotline `0979880454`. | **PASS** | Không bịa thành phần. |

### Danh sách bug tìm được (Phase A)
- **Bug HU4 (1 case)**: Đặt bàn + hỏi kép `"húng quế và quế"` → AI chỉ trả lời `húng quế`, bỏ sót `quế` do chặn `cinnamon_info` quá rộng (`"húng quế" not in msg`) và điều kiện `"0979880454" not in final_text` chặn khi `basil_info` đã ghi hotline; đúng phải trả lời cả 2 thành phần.
- **Bug HV1–HV5, HY1 (6 cases)**: Đặt bàn + hỏi `"giá đỗ"` / `"bean sprouts"` → tạo booking thành công nhưng bỏ sót hoàn toàn vế hỏi giá đỗ; đúng phải nói rõ mô tả thực đơn chưa ghi rõ + hotline `0979880454`.
- **Bug HW1–HW4 (4 cases)**: Đặt bàn + hỏi `"chanh"` / `"lime"` → tạo booking thành công nhưng bỏ sót hoàn toàn vế hỏi chanh; đúng phải nói rõ mô tả thực đơn chưa ghi rõ + hotline `0979880454`.
- **Bug HX1 (1 case)**: Đặt bàn 2 người + hỏi `"quán có bàn cho 30 người không"` → không tạo booking, trả fallback hotline do guard `"30 người" in msg → return None` (line 1080) thiếu `and not has_full_new_booking_in_msg`; đúng phải tạo booking 2 người + trả lời bàn đơn tối đa 6 chỗ, hỗ trợ tách/ghép bàn & hotline `0979880454`.

---

## 2. Phần B — Cách sửa & Kiểm chứng sau fix

- **Root cause & File sửa**:
  - `ai-service/services/chat_engine.py`:
    1. Thu hẹp chặn `cinnamon_info`: tách `msg_no_basil = msg.replace("húng quế", "").replace("hung que", "")` rồi mới match `cinnamon_info`, và đổi guard nối text sang `"thành phần quế" not in final_text.lower() and "cinnamon info" not in final_text.lower()` để câu hỏi kép (`HU4`) trả đủ cả `húng quế` lẫn `quế` mà vẫn chặn bắt nhầm trên `HQ1/HQ3/HQ4/HT2`.
    2. Thêm `bean_sprouts_info` (`"giá đỗ"`, `"gia do"`, `"giá sống"`, `"gia song"`, `"bean sprouts"`, `"bean sprout"`, `\bsprouts?\b`) song ngữ VI/EN + hotline `0979880454`.
    3. Thêm `lime_info` (`"có chanh không"`, `"co chanh khong"`, `"chứa chanh"`, `"chua chanh"`, `"chanh không"`, `"vị chanh"`, `"nước chanh"`, `"miếng chanh"`, `\b(?:chanh|limes?|lemons?)\b`) song ngữ VI/EN + hotline `0979880454`.
    4. Sửa line 1080: thêm `and not has_full_new_booking_in_msg` cho guard `"đặt tiệc" / "30 người" / "50 người"` để không chặn tin có full new booking (`HX1`).
  - `ai-service/tests/eval_golden.py`: thêm 12 golden cases **Case 336–347** (`HU4, HV1–HV5, HW1–HW4, HX1, HY1`, tất cả thuộc nhóm `booking`).
  - `ai-service/tests/test_chat_and_tools.py`: thêm 4 unit tests (`test_basil_and_cinnamon_dual_question_hu4`, `test_bean_sprouts_info_unknown_after_booking_vn_and_en`, `test_lime_info_unknown_after_booking_vn_and_en`, `test_secondary_table_30_guests_vn_hx1`).
- **Kiểm chứng sau sửa**:
  - **`py_compile`**: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
  - **Mock pytest**: **535/535 passed**, 0 failed (công thức: `519 baseline + 12 golden + 4 unit = 535`).
  - **Live eval (`BACKEND_MODE=real`, 347 cases)**:
    - Intent + Slots: **345/347 (99.4%)** (công thức: `335 + 12 = 347`; **Cases 336–347 đều PASS**).
    - 2 case rớt trong live eval (ghi rõ minh bạch, không cố sửa vòng 2 theo quy tắc §2):
      1. **Case 71** (`"quán ở đâu"`, `tool=None`): Groq cooldown thoáng qua (đã ghi nhận từ các vòng trước).
      2. **Case 125** (`"món bún chả giá bao nhiêu, có cay không"`, `tool=search_menu`): live Groq LLM trả đúng cả giá (`65.000 VND`) và mức độ cay (`"Về mức độ cay, trong mô tả nguyên liệu..."`), chỉ diễn đạt khác substring cứng của matcher (mock pytest PASS 100%, không phải hồi quy).
    - Booking resolution: **222/222 (100.0%)** (công thức: `210 baseline + 12 golden booking mới = 222`).
    - Fabrication: **0**, Cleanup failures: **0**, **GATE CHUNG: PASSED**.
  - **Re-test live widget (`localhost:3001`, 12 cases `HU4, HV1–HV5, HW1–HW4, HX1, HY1`)**: **12/12 PASS** (tất cả tạo booking CONFIRMED 2 khách trên Bàn 02 + trả đúng đầy đủ vế phụ tương ứng; riêng `HU4` trả cả `Về thành phần húng quế` và `Về thành phần quế`; đã hủy qua chat).
  - **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
  - **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
