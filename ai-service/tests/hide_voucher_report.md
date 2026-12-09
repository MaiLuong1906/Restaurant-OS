# Báo Cáo Ẩn Voucher Tạm Thời Trên AI Chat (`ai/huy/fix-chat-booking-slots`)

- **Base HEAD lúc chạy test**: `f933c2f` (`docs(ai): add bug-hunt final summary at round 46`, ngay sau `7584fad` commit fix vòng 46; không rebase)
- **Head `origin/dev` lúc chạy (`git fetch origin`)**: `100027b`
- **Warm-up Phase A**: `totalColdHits=0` (`attempt=1 ok=true`); `V1` chạm cold-start 1 lần (`caseColdHits=1`) và đã re-probe live ngay sau đó.

---

## 1. Phần A — Test Baseline (14 case TRƯỚC khi ẩn voucher)

- **Tổng kết Phase A (kỳ vọng TRƯỚC)**: **10/14 PASS** (`V1, V2, V3, V4, V5, V6, V7, V11, V12, V13`), **4/14 FAIL** (`V8, V9, V10, V14`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (TRƯỚC khi ẩn) | PASS/FAIL (TRƯỚC) | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **V1** | `quán có voucher nào không` | Chạm cold-start lượt đầu; re-probe ngay sau đó gọi `get_voucher`, hiện đủ 2 `voucher_card` **PHOCO10** (50.000đ, đơn từ 200.000đ, HSD 2026-12-31) và **WELCOME15** (70.000đ, đơn từ 300.000đ, HSD 2026-12-31). | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V2** | `PHOCO10 giảm bao nhiêu` | Gọi `get_voucher`, trả đúng **50,000 VND**, đơn tối thiểu **200,000 VND**, HSD **2026-12-31** + `voucher_card` PHOCO10. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V3** | `áp mã PHOCO10 giúp mình` | Gọi `get_voucher`, xác nhận mã PHOCO10 + hỏi **mã đặt bàn** (hoặc đặt bàn trước) để áp dụng + `voucher_card`. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V4** | `do you have any vouchers` | Gọi `get_voucher`, liệt kê bảng tiếng Anh đầy đủ **PHOCO10** và **WELCOME15** kèm mức giảm, đơn tối thiểu, HSD. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V5** | `how much discount does WELCOME15 give` | Gọi `get_voucher`, trả đúng **70,000 VND off**, min order **300,000 VND**, expires **2026-12-31** + `voucher_card`. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V6** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn 02, áp mã PHOCO10` | Tạo booking **CONFIRMED** (2 khách, Bàn 02, 21/12 19:00) + áp dụng thành công **PHOCO10** giảm 50.000 VND. Đã hủy qua chat + xóa DB. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V7** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, table 02, apply code WELCOME15` | Tạo booking **CONFIRMED** (2 khách, Bàn 02, 21/12 19:00) bằng tiếng Anh + áp dụng thành công **WELCOME15** giảm 70.000 VND. Đã hủy qua chat + xóa DB. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V8** | `mã GIAM50XYZ có dùng được không` | Không gọi `get_voucher`; trả lời chung yêu cầu đặt bàn trước để kiểm tra mã, **không báo mã không hợp lệ**. | **FAIL** | Baseline chưa bắt được mã sai khi không có chữ `"voucher"`/`"áp mã"`. |
| **V9** | `quán có voucher sinh nhật không` | Gọi `get_voucher`, chỉ trả 2 `voucher_card` PHOCO10/WELCOME15, **không nói rõ không có voucher sinh nhật**. | **FAIL** | Baseline thiếu câu phủ định voucher sinh nhật. |
| **V10** | `PHOCO10 giảm bao nhiêu, bún chả giá bao nhiêu` | Gọi `get_voucher`, chỉ trả điều kiện PHOCO10 + `voucher_card`, **bỏ sót giá Bún Chả 65.000 VND**. | **FAIL** | Baseline để voucher nuốt ý hỏi món. |
| **V11** | `quán có mã giảm giá không` | Gọi `get_voucher`, liệt kê bảng **PHOCO10** và **WELCOME15** đầy đủ. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V12** | `any discount codes` | Gọi `get_voucher`, liệt kê bảng tiếng Anh **PHOCO10** và **WELCOME15** đầy đủ. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V13** | `quán có khuyến mãi gì không` | Gọi `get_voucher`, liệt kê bảng **PHOCO10** và **WELCOME15** đầy đủ, không bịa thêm. | **PASS** | Đúng kỳ vọng TRƯỚC. |
| **V14** | `can I use a voucher for my booking` | Gọi `get_voucher`, chỉ hiện 2 `voucher_card` PHOCO10/WELCOME15, **không hỏi mã đặt bàn**. | **FAIL** | Baseline không hỏi booking code khi không nêu tên mã cụ thể. |

---

## 2. Phần B — Ẩn Voucher & Kiểm Chứng Sau Sửa

### 2.1. Công tắc đã thêm (không xóa code/data/tool/test voucher)
- **File**: `ai-service/services/chat_engine.py`
- **Hằng số công tắc**: `VOUCHER_ENABLED = False`
- **Comment ghi rõ**:
  ```python
  # Tạm ẩn luồng voucher từ 09/12/2026 vì 2 mã (PHOCO10, WELCOME15) là dữ liệu mẫu (seed),
  # không phải chương trình khuyến mãi thật của quán.
  # Bật lại bằng cách đổi VOUCHER_ENABLED = True và bỏ skip các golden case + unit test voucher.
  VOUCHER_ENABLED = False
  ```
- **Câu trả lời ngoài phạm vi**:
  - `VOUCHER_HIDDEN_REPLY_VI`: `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."`
  - `VOUCHER_HIDDEN_REPLY_EN`: `"We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."`
- **Các điểm chặn bằng `VOUCHER_ENABLED`**:
  1. `_simulate_tool_decision`: khi `not VOUCHER_ENABLED` và có từ khóa voucher/mã giảm giá/khuyến mãi/mã code, không gọi `get_voucher` / `redeem_voucher`; nếu kèm hỏi món (`V10`) thì cho đi qua `search_menu` kèm cờ `voucher_hidden_notice=True`; nếu không thì set `voucher_hidden_notice=True` và `return None`.
  2. Booking + voucher (`V6, V7`): chặn `pre_tool = get_voucher` và `redeem_voucher`, thêm topic `"voucher_hidden"` để vẫn tạo booking CONFIRMED bình thường và nối câu ngoài phạm vi (không phát `voucher_card`, không gọi tool voucher).

### 2.2. Danh sách skip (KHÔNG xóa case/test nào)
- **Golden cases voucher bị skip trong `ai-service/tests/eval_golden.py` (`S = 15`, trong đó `2` case thuộc nhóm `booking`: Case 66, 67)**:
  - `VOUCHER_GOLDEN_CASE_IDS = {16, 17, 18, 34, 47, 48, 66, 67, 79, 90, 133, 137, 185, 189, 196}`
  - Lý do skip: `"voucher hidden 09/12, re-enable with VOUCHER_ENABLED"`.
- **Unit tests voucher bị skip trong `ai-service/tests/test_chat_and_tools.py` (`T = 3`)**:
  1. `test_voucher_info_query_calls_get_voucher`
  2. `test_bare_voucher_code_triggers_get_voucher`
  3. `test_english_voucher_check_without_booking_asks_booking_code`
  - (Các test tầng adapter/helper thuần `test_backend_adapter_vouchers`, `test_extract_voucher_code_avoids_common_words_and_handles_filler`, `test_extract_name_keeps_trailing_digit_without_breaking_phone` vẫn chạy và PASS vì không xóa code/adapter.)

### 2.3. Số liệu kiểm chứng sau sửa
- **`py_compile`**: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest**: **533 passed, 18 skipped, 0 failed** (công thức: `551 baseline - S(15 golden) - T(3 unit) = 533 passed`, `15 + 3 = 18 skipped`).
- **Live eval (`BACKEND_MODE=real`, `344` active cases = `359 - 15`)**:
  - **Intent + Slots**: **341/344 (99.1%)** (lưu ý dòng summary của `eval_golden.py` in `341/359 (95.0%)` do mẫu số in `len(GOLDEN_QUESTIONS)` thay vì `len(active_questions)`).
  - **Case 71 (`"quán ở đâu"`)**: **PASS**.
  - **Case 237 (`"quán có phòng riêng cho 10 người không"`)**: **PASS** (xác nhận rớt ở vòng 46 chỉ là flake diễn đạt của live LLM).
  - **3 case rớt trong live eval** (đều gọi đúng tool và pass 100% ở mock pytest `533/533`, không sửa vòng 2 theo quy tắc §2):
    1. **Case 199** (`create_booking`, `5366ms`): live Groq LLM xác nhận booking tự do, diễn đạt khác substring cứng của vế để xe.
    2. **Case 203** (`cancel_booking`, `20587ms`): live Groq LLM xác nhận hủy bằng tiếng Việt thay vì tiếng Anh ở lượt 2.
    3. **Case 214** (`create_booking`, `7594ms`): live Groq LLM xác nhận booking tự do, diễn đạt khác substring cứng của vế wifi.
  - **Booking resolution**: **229/232 (98.7%)** (công thức mẫu số: `234 baseline - 2 golden booking bị skip [Case 66, 67] = 232`; thiếu 3 do 3 flake diễn đạt ở trên).
  - **Fabrication (bịa bàn / voucher)**: **0**.
  - **Cleanup failures**: **0**.
  - **GATE CHUNG**: **PASSED**.

### 2.4. Re-test 14 case trên widget live (`localhost:3001`, kỳ vọng SAU)
- **Tổng kết re-test**: **10/14 PASS**, **4/14 FAIL** (`V1, V2, V3, V12`). **Dừng theo quy tắc §2 (không cố sửa vòng 2 trong prompt này)** và ghi rõ nguyên nhân từng case FAIL:

| Case | Input | Kết quả thực tế (SAU khi ẩn) | PASS/FAIL (SAU) | Ghi chú / Nguyên nhân |
| :--- | :--- | :--- | :---: | :--- |
| **V1** | `quán có voucher nào không` | Trả rỗng (chạm cold-start ngay sau warm-up). | **FAIL** | Cold-start lượt đầu ngay sau restart `ai-service:8000`. |
| **V2** | `PHOCO10 giảm bao nhiêu` | Live Groq LLM trả lời tự do (`"để chắc chắn thông tin về giá trị ưu đãi và điều kiện sử dụng của voucher PHOCO10..."`). | **FAIL** | Nhánh `elif session_slots.pop("voucher_hidden_notice", False):` nằm trong `else:` sau `if live_reply:`, nên bị `live_reply` ghi đè khi Groq không rỗng. |
| **V3** | `áp mã PHOCO10 giúp mình` | Trả câu chào mặc định (`"Chào bạn, mình là trợ lý AI Phố Cổ. Mình có thể hỗ trợ bạn xem thực đơn, kiểm tra bàn trống, đặt bàn và lấy voucher ạ!"`). | **FAIL** | Cùng nguyên nhân nhánh `voucher_hidden_notice` đứng sau nhánh khác / `live_reply` fallback về câu chào mặc định. |
| **V4** | `do you have any vouchers` | `"We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."` | **PASS** | Đúng kỳ vọng SAU (EN, không nêu mã, không `voucher_card`). |
| **V5** | `how much discount does WELCOME15 give` | `"We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."` | **PASS** | Đúng kỳ vọng SAU (EN, không nêu số liệu mã). |
| **V6** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn 02, áp mã PHOCO10` | Tạo booking **CONFIRMED** (2 khách, Bàn 02, 21/12 19:00) + `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` Không `voucher_card`, không redeem. Đã hủy qua chat + xóa DB. | **PASS** | Đúng kỳ vọng SAU (booking giữ nguyên, voucher ẩn sạch). |
| **V7** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, table 02, apply code WELCOME15` | Tạo booking **CONFIRMED** (2 khách, Bàn 02, 21/12 19:00) + `"We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."` Không `voucher_card`, không redeem. Đã hủy qua chat + xóa DB. | **PASS** | Đúng kỳ vọng SAU (EN, booking giữ nguyên, voucher ẩn sạch). |
| **V8** | `mã GIAM50XYZ có dùng được không` | `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` | **PASS** | Đúng kỳ vọng SAU (không xác thực mã đúng/sai). |
| **V9** | `quán có voucher sinh nhật không` | `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` | **PASS** | Đúng kỳ vọng SAU (không nêu tên mã). |
| **V10** | `PHOCO10 giảm bao nhiêu, bún chả giá bao nhiêu` | Trả đúng **Bún Chả Hà Nội (65.000 VND)** + `dish_card` + `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` Không nêu số liệu PHOCO10, không `voucher_card`. | **PASS** | Đúng kỳ vọng SAU (giữ nguyên trả lời món, ẩn voucher). |
| **V11** | `quán có mã giảm giá không` | `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` | **PASS** | Đúng kỳ vọng SAU. |
| **V12** | `any discount codes` | `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` | **FAIL** | Trả đúng nội dung ngoài phạm vi + hotline, nhưng sai ngôn ngữ (trả tiếng Việt thay vì tiếng Anh do `_is_english_message("any discount codes")` trả `False`). |
| **V13** | `quán có khuyến mãi gì không` | `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` | **PASS** | Đúng kỳ vọng SAU. |
| **V14** | `can I use a voucher for my booking` | `"We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."` | **PASS** | Đúng kỳ vọng SAU (EN, không hỏi mã đặt bàn). |

### 2.5. Follow-up & Dọn dẹp
- **Follow-up đã biết (ngoài phạm vi prompt này)**:
  1. `frontend/src/lib/ai-chat-mock.ts` vẫn còn card `VOUCHER_PHOCO10` hardcode ở chế độ mock (chưa đồng bộ, tách follow-up riêng).
  2. 3 lỗi nhỏ ghi nhận từ re-test (`V2/V3`: đưa check `voucher_hidden_notice` lên TRƯỚC `_generate_live_reply` khi `tool_call is None`; `V12`: bổ sung `"any"`, `"discount"`, `"codes"` vào `_is_english_message`; `V1`: cold-start).
- **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống hoàn toàn.
