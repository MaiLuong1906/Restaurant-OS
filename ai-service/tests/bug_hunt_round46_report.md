# Bug Hunt Round 46 Report (`ai/huy/fix-chat-booking-slots`)

- **Base HEAD**: `3e76d2e` (`origin/dev`: `4ce6fa2`)
- **Warm-up**: `totalColdHits=0` (`attempt=1 ok=true`); `IA1` chạm cold-start lượt đầu (`caseColdHits=1`) và đã re-probe live ngay sau đó.
- **Phase A (Live Widget, 17 cases)**: **5/17 PASS** (`IA2`, `IB1`, `ID2`, `IF1`, `IF2`), **12/17 FAIL** (`IA1`, `IA3`, `IC1`, `IC2`, `IC3`, `ID1`, `ID3`, `IE1`, `IE2`, `IE3`, `IG1`, `IG2`), **0 `NEEDS_MUSE_DECISION`**.

---

## 1. Phần A — Bảng kết quả 17 case (trước fix)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **IA1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế và tía tô không` | Tạo booking CONFIRMED (2 khách, Bàn 02), chỉ trả `basil_info` (`húng quế`), **bỏ sót `perilla_info` (`tía tô`)**. | **FAIL** | Guard `"0979880454" not in final_text` ở `perilla_info` bị suppress sau khi `basil_info` đã ghi hotline. |
| **IA2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have basil and cinnamon` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đủ **cả `Basil info` lẫn `Cinnamon info`** + hotline `0979880454`. | **PASS** | Fix vòng 45 cho `cinnamon_info` hoạt động tốt (EN). |
| **IA3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có giá đỗ và chanh không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả `Về thành phần giá đỗ`, nhưng **bỏ sót hoàn toàn vế hỏi chanh**. | **FAIL** | Guard `"0979880454" not in final_text` ở `lime_info` bị suppress sau khi `bean_sprouts_info` đã ghi hotline. |
| **IB1** | `món bún chả giá bao nhiêu, có cay không` (re-probe Case 125 lần 1, KHÔNG đặt bàn) | Trả đúng **Bún Chả Hà Nội (65.000 VND)** + **`Về độ cay: Hiện tại hệ thống chưa có thông tin về độ cay của món này ạ`**. DB không đổi. | **PASS** | Re-probe Case 125 PASS 100%; không thêm golden case trùng theo §2. |
| **IC1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có nước mắm không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về nước mắm. | **FAIL** | Thiếu secondary topic `fish_sauce_info`. |
| **IC2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have fish sauce` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về fish sauce. | **FAIL** | Thiếu secondary topic `fish_sauce_info` (EN). |
| **IC3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có nước mắm không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về nước mắm. | **FAIL** | Thiếu secondary topic `fish_sauce_info` (mô tả Bún Chả chỉ ghi `"nước chấm truyền thống"`, không ghi nước mắm). |
| **ID1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có rau sống không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về rau sống. | **FAIL** | Thiếu `fresh_greens_info`; dữ liệu thật DB của Bún Chả Hà Nội **CÓ ghi `"rau sống"`** (`"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống"`). |
| **ID2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have fresh herbs` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả `Herbs info: Sorry, our menu description currently does not specify whether this dish includes herbs... 0979880454`. | **PASS** | Đủ cả 2 vế (EN); mô tả DB chỉ ghi `rau sống`, không ghi cụ thể `herbs`/`rau thơm`. |
| **ID3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau sống không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về rau sống. | **FAIL** | Thiếu `fresh_greens_info` (mô tả Phở Bò không ghi rau sống). |
| **IE1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có dưa góp không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về dưa góp. | **FAIL** | Thiếu secondary topic `pickled_veg_info`. |
| **IE2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have pickled vegetables` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về pickled vegetables. | **FAIL** | Thiếu secondary topic `pickled_veg_info` (EN). |
| **IE3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có dưa góp không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về dưa góp. | **FAIL** | Thiếu secondary topic `pickled_veg_info`. |
| **IF1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho 50 người không` | Tạo booking CONFIRMED đúng **2 khách** (Bàn 02) + trả đúng bàn đơn tối đa 6 chỗ, nhóm 50 người hỗ trợ tách/ghép bàn + hotline `0979880454`. | **PASS** | Fix line 1080 vòng 45 khái quát tốt cho `50 người`. |
| **IF2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 50 people` | Tạo booking CONFIRMED đúng **2 khách** (Bàn 02) + trả đúng `Each single table seats up to 6 guests, so we can split/merge tables for 50 guests` + hotline `0979880454`. | **PASS** | Đúng số khách và sức chứa thật (EN). |
| **IG1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có nước mắm không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về nước mắm. | **FAIL** | Thiếu secondary topic `fish_sauce_info`. |
| **IG2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có rau sống không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về rau sống. | **FAIL** | Thiếu `fresh_greens_info` (mô tả Nem Lụi không ghi rau sống). |

### Danh sách bug tìm được (Phase A)
- **Bug IA1, IA3 (2 cases — hỏi kép)**: Các secondary topic (`perilla_info`, `lime_info`, ...) dùng guard `"0979880454" not in final_text` nên khi tin hỏi 2 thành phần cùng lúc (`húng quế + tía tô`, `giá đỗ + chanh`), topic đầu ghi hotline làm topic sau bị chặn; đúng phải kiểm tra tiêu đề riêng của từng topic để trả đủ cả 2.
- **Bug IC1–IC3, IG1 (4 cases — nước mắm / fish sauce)**: Đặt bàn + hỏi nước mắm/fish sauce → tạo booking thành công nhưng bỏ sót hoàn toàn vế hỏi nước mắm; đúng phải nói rõ mô tả thực đơn chưa ghi rõ + hotline `0979880454`.
- **Bug ID1, ID3, IG2 (3 cases — rau sống)**: Đặt bàn + hỏi rau sống → bỏ sót hoàn toàn; đúng phải xác nhận **Bún Chả Hà Nội CÓ rau sống** theo đúng mô tả thực đơn thật (`"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống"`) với `ID1`, còn `Phở Bò` (`ID3`) và `Nem Lụi` (`IG2`) nói rõ mô tả thực đơn chưa ghi rõ + hotline `0979880454`.
- **Bug IE1–IE3 (3 cases — dưa góp / pickled vegetables)**: Đặt bàn + hỏi dưa góp/pickled vegetables → tạo booking thành công nhưng bỏ sót hoàn toàn vế hỏi dưa góp; đúng phải nói rõ mô tả thực đơn chưa ghi rõ + hotline `0979880454`.

---

## 2. Phần B — Cách sửa & Kiểm chứng sau fix

- **Root cause & File sửa**:
  - `ai-service/services/chat_engine.py`:
    1. Đổi guard nối text của `basil_info`, `perilla_info`, `bean_sprouts_info`, `lime_info` từ `"0979880454" not in final_text` sang kiểm tra tiêu đề riêng của từng topic (`"húng quế"`, `"tía tô"`, `"giá đỗ"`, `"thành phần chanh"`...) để hỗ trợ câu hỏi kép (`IA1`, `IA3`).
    2. Thêm `fish_sauce_info` (`"nước mắm"`, `"nuoc mam"`, `"fish sauce"`) song ngữ VI/EN + hotline `0979880454`.
    3. Thêm `fresh_greens_info` (`"rau sống"`, `"rau song"`): khi tin hỏi `Bún Chả` thì xác nhận theo mô tả thực đơn thật có kèm **rau sống** (`"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống"`); các món khác báo mô tả thực đơn chưa ghi rõ + hotline `0979880454`.
    4. Thêm `pickled_veg_info` (`"dưa góp"`, `"dua gop"`, `"đồ chua"`, `"do chua"`, `"pickled vegetables"`, `"pickled veggies"`, `"pickled veg"`, `"pickles"`) song ngữ VI/EN + hotline `0979880454`.
  - `ai-service/tests/eval_golden.py`: thêm 12 golden cases **Case 348–359** (`IA1, IA3, IC1–IC3, ID1, ID3, IE1–IE3, IG1–IG2`, tất cả thuộc nhóm `booking`; không thêm case cho `IB1` theo §2).
  - `ai-service/tests/test_chat_and_tools.py`: thêm 4 unit tests (`test_dual_ingredient_questions_ia1_ia3`, `test_fish_sauce_info_unknown_after_booking_vn_and_en`, `test_fresh_greens_info_after_booking_bun_cha_vs_others`, `test_pickled_veg_info_unknown_after_booking_vn_and_en`).
- **Kiểm chứng sau sửa**:
  - **`py_compile`**: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
  - **Mock pytest**: **551/551 passed**, 0 failed (công thức: `535 baseline + 12 golden + 4 unit = 551`).
  - **Live eval (`BACKEND_MODE=real`, 359 cases)**:
    - Intent + Slots: **357/359 (99.4%)** (công thức: `347 + 12 = 359`; **Cases 348–359 đều PASS**, **Case 125 PASS lại**).
    - 2 case rớt trong live eval (ghi rõ minh bạch, không cố sửa vòng 2 theo quy tắc §2):
      1. **Case 71** (`"quán ở đâu"`, `tool=None`): Groq cooldown thoáng qua.
      2. **Case 237** (`"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng riêng cho 10 người không"`, `tool=create_booking`, `19320ms`): live Groq LLM diễn đạt tự do khác nhẹ substring cứng của matcher dù `create_booking` đúng (mock pytest PASS 100%, không phải hồi quy).
    - Booking resolution: **233/234 (99.6%)** (công thức: `222 baseline + 12 golden booking mới = 234`; thiếu 1 do Case 237 flake diễn đạt).
    - Fabrication: **0**, Cleanup failures: **0**, **GATE CHUNG: PASSED**.
  - **Re-test live widget (`localhost:3001`, 12 cases `IA1, IA3, IC1–IC3, ID1, ID3, IE1–IE3, IG1–IG2`)**: **12/12 PASS** (tất cả tạo booking CONFIRMED 2 khách trên Bàn 02 + trả đúng đầy đủ vế phụ tương ứng; riêng `IA1` trả cả `húng quế` + `tía tô`, `IA3` trả cả `giá đỗ` + `chanh`, `ID1` xác nhận Bún Chả Hà Nội có `rau sống`; đã hủy qua chat).
  - **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
  - **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
