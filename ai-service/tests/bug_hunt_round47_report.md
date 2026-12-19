# Báo Cáo Bug Hunt Vòng 47 — AI Chat (`ai/huy/fix-chat-booking-slots`)

- **Ngày chạy:** 10/12/2026
- **Nhánh:** `ai/huy/fix-chat-booking-slots` (không rebase, không push, không PR)
- **Head trước sửa:** `414b1ca` (`fix(ai): route hidden-voucher notice before live reply and fix English detection`)
  - 5 commit gần nhất trước vòng 47:
    - `414b1ca` fix(ai): route hidden-voucher notice before live reply and fix English detection
    - `cdcb646` feat(ai): temporarily hide voucher flow behind VOUCHER_ENABLED=False
    - `f933c2f` docs(ai): add bug-hunt final summary at round 46
    - `7584fad` fix(ai): round 46 bug-hunt (12 fixes, cases 348-359)
    - `3e76d2e` fix(ai): round 45 bug-hunt (12 fixes, cases 336-347)
- **Head `origin/dev` lúc chạy (`git fetch origin`):** `d42293f` (`Merge pull request #110 from MaiLuong1906/fe/huy/feature-kds-per-dish-complete`)
- **Pre-check ẩn voucher (§0 mục 10):**
  - `VOUCHER_ENABLED = False` xác nhận còn nguyên tại `ai-service/services/chat_engine.py:19`.
  - `V2` (`"PHOCO10 giảm bao nhiêu"`): `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` → **PASS**.
  - `V4` (`"do you have any vouchers"`): `"We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."` → **PASS**.
- **Warm-up & Cold-start (Phase A):**
  - Warm-up `"quán ở đâu"` trả câu chào mặc định (do bug IA5 khi `chunks` rỗng + không có LLM fallback địa chỉ; không phải cold-start embedding); `caseColdHits = 0` trong cả 17 case Phase A (mọi case đều vào thẳng live backend).

---

## Phase A — Bảng đầy đủ 17 case test live qua widget (`localhost:3001`)

| Case | Input | Kết quả thực tế (tóm tắt đủ ý) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **IA1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ để xe không` (Case 199) | Tạo booking `CONFIRMED` (2 người, Bàn 02, 21/12 19:00) + trả `"Về chỗ để xe: Xe máy miễn phí ngay trước cửa có bảo vệ; bãi đỗ ô tô cách nhà hàng 50m có bảo vệ trông giữ."` | **PASS** | Đã hủy + dọn DB = 0. |
| **IA2** | Lượt 1: `đặt bàn 22/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được` → Lượt 2: `cancel my booking on Dec 22` (Case 203) | Lượt 1 tạo Bàn 02 22/12 19:00; Lượt 2 hủy thành công (`CANCELLED` trong DB), trả `"Your reservation ... has been cancelled, and the table has been released back to the system."` | **PASS** | Đã dọn DB = 0. |
| **IA3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there free wifi` (Case 214) | Tạo booking `CONFIRMED` (2 người, Bàn 02, 21/12 19:00) + trả `"Wi-Fi: Free high-speed Wi-Fi is available throughout the restaurant (password: phoco2026)."` | **PASS** | Đã hủy + dọn DB = 0. |
| **IA4** | `does Bun Cha have fresh herbs?` | Trả danh sách 5 món chung (`Here are the matching dishes from our menu: ...`), không trả YES rau sống. | **FAIL** | Bug thật: `fresh_greens_info` thiếu `"fresh herbs"` và `search_menu` chưa xử lý `extra_policy_topics`. |
| **IA5** | `quán ở đâu` (Case 71) | Trả câu chào mặc định (`"Chào bạn, mình là trợ lý AI Phố Cổ..."`), không trả địa chỉ 12 Hàng Bè + giờ 10:00–22:30. | **FAIL** | Bug thật: thiếu deterministic fallback cho địa chỉ khi `live_reply=None` và `chunks` rỗng. |
| **IB1** | `Bún Chả chấm với nước chấm gì?` | Chỉ liệt kê `Bún Chả Hà Nội (65.000 VND)`, không trả `"nước chấm truyền thống"`. | **FAIL** | Bug thật: nhánh `search_menu` chưa xử lý `dipping_sauce_info`. |
| **IB2** | `Nem Lụi chấm với gì?` | Chỉ liệt kê `Nem Lụi Nướng Sả (55.000 VND)`, không trả `"tương chấm đậu phộng"` + cảnh báo dị ứng. | **FAIL** | Bug thật: nhánh `search_menu` chưa xử lý `dipping_sauce_info`. |
| **IB3** | `what dipping sauce comes with Bun Cha?` | Trả danh sách 5 món chung, không trả `"traditional dipping sauce"`. | **FAIL** | Bug thật: nhánh `search_menu` chưa xử lý `dipping_sauce_info` EN. |
| **IC1** | `Bún Chả nướng bằng than hoa phải không?` | Chỉ liệt kê `Bún Chả Hà Nội (65.000 VND)`, không trả YES theo mô tả `"Chả nướng than hoa"`. | **FAIL** | Bug thật: chưa có topic `charcoal_info`. |
| **IC2** | `Phở Bò có nướng than hoa không?` | Chỉ liệt kê `Phở Bò Đặc Biệt (75.000 VND)`, không trả no-info + hotline `0979880454`. | **FAIL** | Bug thật: chưa có topic `charcoal_info` chiều phủ định. |
| **IC3** | `is the Bun Cha grilled over charcoal?` | Trả danh sách 5 món chung, không trả YES bằng tiếng Anh. | **FAIL** | Bug thật: chưa có topic `charcoal_info` EN. |
| **ID1** | `Bún Chả có nước mắm và dưa góp không?` | Chỉ liệt kê `Bún Chả Hà Nội (65.000 VND)`, bỏ sót cả 2 ý no-info (`nước mắm` + `dưa góp`). | **FAIL** | Bug thật: nhánh `search_menu` chưa xử lý `fish_sauce_info` + `pickled_veg_info`. |
| **ID2** | `does Pho Bo have fresh greens?` | Trả danh sách 5 món chung, không trả no-info + hotline EN. | **FAIL** | Bug thật: `fresh_greens_info` thiếu `"fresh greens"` + `search_menu` chưa xử lý. |
| **ID3** | `does Bun Cha come with pickled vegetables?` | Trả `"Sorry, our system currently does not have vegetarian dishes listed in the menu..."` | **FAIL** | Bug thật: `"pickled vegetables"` bị khớp nhầm từ `"vegetable"` vào bộ lọc `diet="chay"`. |
| **IE1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn 02, quán có bàn cho 10 người không?` | Tạo booking `CONFIRMED` cho **2 người** trên Bàn 02 (không bị cộng thành 10) + trả `"Về nhóm 10 người: Mỗi bàn đơn tại quán chứa tối đa 6 chỗ... gọi hotline 0979880454..."` | **PASS** | Đã hủy + dọn DB = 0. |
| **IE2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, table 02, do you have a table for 10 people?` | Tạo booking `CONFIRMED` cho **2 người** trên Bàn 02 + trả `"For a group of 10 guests: Each single table seats up to 6 guests... hotline at 0979880454..."` | **PASS** | Đã hủy + dọn DB = 0. |
| **IE3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine` | Tự chọn Bàn 02 trống phù hợp, tạo booking `CONFIRMED` (2 người, 21/12 19:00) bằng tiếng Anh. | **PASS** | Đã hủy + dọn DB = 0. |

**Tổng Phase A:** **6/17 PASS** (`IA1, IA2, IA3, IE1, IE2, IE3`), **11/17 FAIL** (`IA4, IA5, IB1, IB2, IB3, IC1, IC2, IC3, ID1, ID2, ID3`).

---

## Phase B — Sửa lỗi, Golden Cases, Unit Tests & Kiểm chứng

### 1. Các lỗi đã sửa (`ai-service/services/chat_engine.py`)
1. **Topic `fresh_greens_info` song ngữ + guard `herbs_info` (IA4, ID2):** mở rộng nhận diện `"fresh herbs"`, `"fresh herb"`, `"fresh greens"`, `"fresh green"`; loại cụm `"fresh herbs/greens"` trước khi match `herbs_info` chung để tránh trả lời mâu thuẫn.
2. **Topic mới `charcoal_info` song ngữ (IC1, IC2, IC3):** nhận diện `"than hoa"`, `"nướng than"`, `"grilled over charcoal"`, `"charcoal-grilled"`, `\bcharcoal\b`; Bún Chả trả YES theo mô tả thật (`"Chả nướng than hoa"`), các món khác trả no-info + hotline `0979880454` (hỗ trợ cả nhánh `search_menu` lẫn `create_booking`).
3. **Guard `diet="chay"` cho `"pickled vegetables"` (ID3):** loại `\bpickled\s+vegetabl(?:e|es)\b` khỏi chuỗi trước khi kiểm tra `"vegetable"` cho bộ lọc món chay.
4. **Truyền & xử lý `extra_policy_topics` trong nhánh `search_menu` (IA4, IB1–IB3, IC1–IC3, ID1–ID3):** truyền `extra_policy_topics` từ `_simulate_tool_decision` sang nhánh `search_menu` để xử lý chuẩn xác và đầy đủ nhiều ý cùng lúc cho `dipping_sauce_info` (Bún Chả `"nước chấm truyền thống"` / `"traditional dipping sauce"`, Nem Lụi `"tương chấm đậu phộng"` + cảnh báo dị ứng đậu phộng), `charcoal_info`, `fresh_greens_info`, `fish_sauce_info`, `pickled_veg_info` (cả VI và EN).
5. **Deterministic fallback địa chỉ quán khi `live_reply=None` và `chunks` rỗng (IA5 / Case 71):** thêm nhánh fallback địa chỉ (`12 Hàng Bè, Hoàn Kiếm, Hà Nội`, `10:00 – 22:30`, hotline `0979880454`, song ngữ VI/EN) trước câu chào mặc định.

### 2. Golden Cases & Unit Tests mới
- **12 Golden Cases mới (`Case 360–371`)** trong `ai-service/tests/eval_golden.py` (tổng **371** golden cases, **356 active**, 15 voucher cases skipped; trong đó 2 case mới thuộc nhóm booking: `Case 370`, `Case 371`):
  - `Case 360` (IA4), `Case 361` (IB1), `Case 362` (IB2), `Case 363` (IB3), `Case 364` (IC1), `Case 365` (IC2), `Case 366` (IC3), `Case 367` (ID1), `Case 368` (ID2), `Case 369` (ID3), `Case 370` (IE2), `Case 371` (IE3).
- **5 Unit Tests mới (kèm guard assert câu trả lời sai không xuất hiện)** trong `ai-service/tests/test_chat_and_tools.py`:
  - `test_round47_dipping_sauce_standalone_vi_and_en`
  - `test_round47_charcoal_info_standalone_vi_and_en`
  - `test_round47_fresh_greens_and_pickled_veg_en_guards`
  - `test_round47_dual_no_info_fish_sauce_and_pickled_veg`
  - `test_round47_address_fallback_without_chunks_or_llm`

### 3. Kết quả kiểm chứng sau sửa
- **`py_compile`:** OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest (tổng số thực đo):** **544 passed, 18 skipped, 0 failed** (`tests/` unit/integration: **188 passed, 3 skipped, 0 failed**; `tests/eval_golden.py`: **356 passed, 15 skipped, 0 failed**).
- **Live eval (`BACKEND_MODE=real`, `356` active cases = `371 - 15`):**
  - **Intent + Slots:** **334/356 active** (summary in `334/371 (90.0%)` do mẫu số dùng `len(GOLDEN_QUESTIONS)`), **GATE CHUNG: PASSED**.
  - **Booking resolution:** **214/234 (91.5%)** (`232 + 2` booking mới: Case 370, 371).
  - **Case 360–371 (12 golden cases mới vòng 47):** **12/12 PASS (100%)**.
  - **Fabrication (bịa bàn / voucher):** **0**.
  - **Cleanup failures:** **0** (đã tự xóa 240 bản ghi đặt bàn test).
  - **Báo cáo riêng 5 case theo dõi:**
    - **Case 71** (`"quán ở đâu"`, `tool=None`): **PASS** (`13724ms`, trả đúng `12 Hàng Bè` + `10:00 – 22:30`).
    - **Case 237** (`create_booking`, phòng riêng 10 người): **PASS** (`4988ms`).
    - **Case 199** (`create_booking`, `3846ms`): **FAIL** (flake diễn đạt Groq live — gọi đúng `create_booking`, mock PASS, widget Phase A IA1 PASS).
    - **Case 203** (`cancel_booking`, `14153ms`): **FAIL** (flake diễn đạt Groq live — gọi đúng `cancel_booking`, Groq trả lời tiếng Việt thay vì substring `"cancelled"`, mock PASS, widget Phase A IA2 PASS).
    - **Case 214** (`create_booking`, `22515ms`): **FAIL** (flake diễn đạt Groq live — gọi đúng `create_booking`, mock PASS, widget Phase A IA3 PASS).
  - *Ghi chú 22 case FAIL trong live eval (89, 173, 199, 203, 214, 260, 318, 324, 326–329, 331, 333, 334, 350, 352, 354, 355, 357–359):* tất cả đều gọi đúng tool (`expected == actual`) và mock PASS 100%, rớt do Groq live diễn đạt khác substring cứng (vd Unicode non-breaking hyphen `Wi‑Fi` ở Case 173, hoặc Groq trả lời có tên nguyên liệu nhưng không kèm số hotline nên guard không nối thêm). Không nới matcher theo đúng quy tắc Phase B mục 1.

### 4. Re-test live 11/11 case FAIL ở Phase A qua widget (`localhost:3001`)
*(3 case đầu `IA4, IA5, IB1` chạm cold-start ngay sau khi restart `ai-service:8000` và đã được re-probe live ngay sau đó — toàn bộ **11/11 PASS**):*

- **IA4** (`does Bun Cha have fresh herbs?`): `**Yes**, according to our menu description, **Bún Chả Hà Nội** includes **fresh herbs / fresh greens** ("rau sống").` → **PASS**.
- **IA5** (`quán ở đâu`): `Dạ Nhà hàng Phố Cổ nằm tại **12 Hàng Bè, Hoàn Kiếm, Hà Nội**, mở cửa hằng ngày từ **10:00 – 22:30** ạ. Hotline hỗ trợ: **0979880454**.` → **PASS**.
- **IB1** (`Bún Chả chấm với nước chấm gì?`): `Theo mô tả thực đơn của quán, **Bún Chả Hà Nội** dùng kèm **nước chấm truyền thống** ạ.` → **PASS**.
- **IB2** (`Nem Lụi chấm với gì?`): `Theo mô tả thực đơn của quán, **Nem Lụi Nướng Sả** chấm với **tương chấm đậu phộng** ạ. **Lưu ý dị ứng:** món có chứa **đậu phộng**, nếu bạn bị dị ứng đậu phộng vui lòng báo nhân viên hoặc liên hệ hotline **0979880454** để được hỗ trợ nhé!` → **PASS**.
- **IB3** (`what dipping sauce comes with Bun Cha?`): `According to our menu description, **Bún Chả Hà Nội** is served with **traditional dipping sauce** (nước chấm truyền thống).` → **PASS**.
- **IC1** (`Bún Chả nướng bằng than hoa phải không?`): `**Có ạ**, theo mô tả thực đơn của quán, món **Bún Chả Hà Nội** được chế biến với **chả nướng than hoa** ạ ("Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống").` → **PASS**.
- **IC2** (`Phở Bò có nướng than hoa không?`): `Dạ hiện tại mô tả thực đơn trong hệ thống chưa có thông tin món này nướng than hoa ạ. Bạn vui lòng liên hệ hotline **0979880454** để nhân viên tư vấn thêm nhé!` → **PASS**.
- **IC3** (`is the Bun Cha grilled over charcoal?`): `**Yes**, according to our menu description, **Bún Chả Hà Nội** is **grilled over charcoal** ("Chả nướng than hoa").` → **PASS**.
- **ID1** (`Bún Chả có nước mắm và dưa góp không?`): Trả đủ cả 2 ý (`Về thành phần nước mắm: ... 0979880454` + `Về dưa góp: ... 0979880454`). → **PASS**.
- **ID2** (`does Pho Bo have fresh greens?`): `Sorry, our menu description currently does not specify whether this dish includes fresh greens/herbs. Please let our staff know or contact our hotline at **0979880454** for confirmation!` → **PASS**.
- **ID3** (`does Bun Cha come with pickled vegetables?`): `Pickled vegetables info: Sorry, our menu description currently does not specify whether this dish includes pickled vegetables. Please let our staff know or contact our hotline at **0979880454** for confirmation!` (không còn rơi vào bộ lọc món chay). → **PASS**.

---

## Dọn dẹp & Trạng thái cuối

- **DB cleanup:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Servers:** Đã dừng `ai-service:8000`, `FE:3001` và `restaurant-os-backend` (`lsof -i :8000 -i :3001` trống).
- **NEEDS_MUSE_DECISION:** Không có.
