# Báo Cáo Bug Hunt Vòng 49 — AI Chat (`ai/huy/fix-chat-booking-slots`)

- **Ngày chạy:** 11/12/2026
- **Nhánh:** `ai/huy/fix-chat-booking-slots` (không rebase, không push, không PR, không merge, không xóa nhánh)
- **Head trước sửa:** `cc4a351` (`fix(ai): round 48 bug-hunt (fresh_noodles_info, standalone sugar_info, cases 372-383)`)
- **Head `origin/dev` lúc chạy (`git fetch origin`):** `d42293f` (`Merge pull request #110 from MaiLuong1906/fe/huy/feature-kds-per-dish-complete`)
- **Pre-check ẩn voucher (§0 mục 10):**
  - `VOUCHER_ENABLED = False` xác nhận còn nguyên tại `ai-service/services/chat_engine.py:19`.
  - `V2` (`"PHOCO10 giảm bao nhiêu"`): `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` → **PASS**.
  - `V4` (`"do you have any vouchers"`): `"We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."` → **PASS**.
- **Warm-up & Cold-start (Phase A):**
  - Warm-up `"quán ở đâu"`: `attempt=1..5` chạm cold-start (`warmupColdHits = 5`), `attempt=6` vào live OK.
  - `caseColdHits = 0` trong cả 17 case Phase A.

---

## 1. Kết quả Fix Guard Hotline (§0.5 — Ưu tiên số 1)

- **File sửa:** `ai-service/services/chat_engine.py` (nhánh `create_booking`, xử lý `booking_topics`).
- **Cách hoạt động:** Với từng topic nguyên liệu no-info trong `booking_topics` (`basil_info`, `perilla_info`, `bean_sprouts_info`, `lime_info`, `fish_sauce_info`, `fresh_greens_info` [món ngoài Bún Chả], `pickled_veg_info`, `charcoal_info` [món ngoài Bún Chả], `fresh_noodles_info` [món ngoài Bún Chả], `salt_info` [món ngoài Cà Phê Muối], `egg_info`, `cinnamon_info`), điều kiện nối dòng no-info + hotline chuyển từ chỉ kiểm tra tên nguyên liệu sang kiểm tra theo từng topic:
  `("0979880454" not in final_text or <thiếu từ khóa đúng ngôn ngữ của topic đó>)`
  *(riêng `cinnamon_info` giữ cụm `"thành phần quế"` để không bị `"húng quế"` che mất trong câu hỏi kép `test_basil_and_cinnamon_dual_question_hu4`)*.
- **Kiểm chứng trên live Groq (widget re-test `IK1`, `IK2`, `IK3`):** Khi Groq sinh câu trả lời tự do về rau sống / húng quế / nước mắm nhưng thiếu `0979880454`, guard mới tự động nối đúng đoạn thông báo kèm `**0979880454**` — **3/3 PASS**.
- **Kết quả cụm 13 case guard hotline trong live eval vòng 49 (`BACKEND_MODE=real`):**
  - `Case 326`: **PASS** (`create_booking`, `1305ms`)
  - `Case 328`: **PASS** (`create_booking`, `1166ms`)
  - `Case 329`: **PASS** (`create_booking`, `1232ms`)
  - `Case 331`: **PASS** (`create_booking`, `1351ms`)
  - `Case 333`: **PASS** (`create_booking`, `1128ms`)
  - `Case 334`: **PASS** (`create_booking`, `1151ms`)
  - `Case 350`: **PASS** (`create_booking`, `1174ms`)
  - `Case 352`: **PASS** (`create_booking`, `1183ms`)
  - `Case 354`: **PASS** (`create_booking`, `1137ms`)
  - `Case 355`: **PASS** (`create_booking`, `1115ms`)
  - `Case 357`: **PASS** (`create_booking`, `1218ms`)
  - `Case 358`: **PASS** (`create_booking`, `1686ms`)
  - `Case 359`: **PASS** (`create_booking`, `1348ms`)
  - **Tổng cụm 13 case:** **13/13 PASS (100%)**.
- **Hồi quy các case booking + nguyên liệu cũ (`318, 324, 327` + `test_basil_and_cinnamon_dual_question_hu4`):** **PASS 100%** (`Case 318` `1148ms`, `Case 324` `1286ms`, `Case 327` `1816ms`; mock `581/581`). *(Ghi chú: trong quá trình chạy 378 câu live eval, Groq key pool có xoay/cooldown một số lần khiến các câu cuối dùng đường fallback deterministic song song với việc guard mới đã được xác nhận trực tiếp trên câu trả lời live Groq ở re-test widget `IK1/IK2/IK3` và unit test mô phỏng `live_reply`.)*

---

## 2. Phase A — Bảng đầy đủ 17 case test live qua widget (`localhost:3001`)

| Case | Input | Kết quả thực tế (tóm tắt đủ ý) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **IK1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau sống không` *(Case 354)* | Trả `"Dạ hệ thống đang xử lý hơi lâu, quý khách vui lòng thử lại sau giây lát ạ!"` (timeout Groq trong lúc tạo booking). | **FAIL** | Timeout thoáng qua + lỗi guard hotline §0.5 (re-test PASS sau fix). |
| **IK2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế không` *(Case 326)* | Dính duplicate-guard do booking tạo ngầm từ IK1 timeout chưa kịp dọn trước đó. | **FAIL** | Re-test sạch DB sau fix guard hotline → PASS. |
| **IK3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có nước mắm không` *(Case 350)* | Tạo booking `CONFIRMED` (Bàn 02, 2 người, 21/12 19:00) + Groq trả `"chưa có thông tin về việc có nước mắm trong món..."` **nhưng THIẾU hotline `0979880454`**. | **FAIL** | Xác nhận đúng bug guard hotline §0.5. Đã hủy + dọn DB. |
| **IK4** | `món nào hợp cho trẻ em` *(Case 89)* | Liệt kê đúng 5 món thật kèm mô tả thật, nói rõ chưa có thông tin chi tiết độ phù hợp cho trẻ em, **KHÔNG bịa độ cay** (`"không quá cay"` không xuất hiện). | **PASS** | — |
| **IL1** | `Cà Phê Muối có muối không?` | Trả YES (`"có sử dụng muối"`, dẫn mô tả `"lớp kem muối béo mặn nhẹ"`, 35.000 VND). | **PASS** | Bổ sung handler deterministic `salt_info` ở Phase B. |
| **IL2** | `Trà Mãng Cầu có muối không?` | Trả `"không có muối trong thành phần..."` **thiếu hotline `0979880454`**. | **FAIL** | Chưa có topic `salt_info` trong `chat_engine.py`. |
| **IL3** | `does the salt coffee contain salt?` | Trả `"I'm sorry, but we don't have detailed ingredient information for the 'salt coffee' on file..."` (không trả YES). | **FAIL** | Chưa nhận diện `"salt coffee"` và chưa có topic `salt_info` EN. |
| **IM1** | `Bún Chả có trứng không?` | Trả chưa ghi nhận trứng, hỏi nhân viên nhưng **thiếu hotline `0979880454`**. | **FAIL** | Chưa có topic `egg_info`. |
| **IM2** | `does Pho Bo contain egg?` | Trả không nhắc trứng, khuyên hỏi nhân viên nhưng **thiếu hotline `0979880454`**. | **FAIL** | Chưa có topic `egg_info` EN. |
| **IN1** | `Trà Mãng Cầu có đường không?` | Trả `"Về thành phần đường: ... chưa có thông tin chi tiết... hotline **0979880454**"` (không suy ra có đường từ `"ngọt dịu mát"`). | **PASS** | — |
| **IN2** | `Nem Lụi có bún tươi không?` | Trả `"Về bún tươi: ... chưa có dữ liệu món này dùng kèm bún tươi... hotline **0979880454**"`. | **PASS** | — |
| **IN3** | `Cà Phê Muối có muối và đường không?` | Trả có muối + chưa có thông tin đường nhưng **thiếu hotline `0979880454`** (chưa bắt `"và đường"` vào `sugar_info` và chưa có `salt_info`). | **FAIL** | Sửa ở Phase B. |
| **IN4** | `does the salt coffee have salt and sugar?` | Trả `"we don't have detailed ingredient information for the Salt Coffee... can't confirm whether it contains salt, sugar, or both"` (không trả YES muối, thiếu hotline). | **FAIL** | Sửa ở Phase B (`salt coffee` + `salt_info` + `and sugar`). |
| **IO1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn 02, Cà Phê Muối có muối không?` | Tạo booking `CONFIRMED` (Bàn 02, 2 người, 21/12 19:00) + YES muối (`"kem muối béo mặn nhẹ, nên trong món có muối"`). | **PASS** | Bổ sung `salt_info` vào `booking_topics` ở Phase B. Đã hủy + dọn DB. |
| **IO2** | `đặt bàn 21/12 lúc 19:00 cho 5 người, tên An, SĐT 0901234567, bàn 03` | Tạo booking `CONFIRMED` cho **5 người** trên **Bàn 03** (6 chỗ), 21/12 19:00. | **PASS** | Đã hủy + dọn DB. |
| **IO3** | `quán ở đâu` *(Case 71)* | Trả `"12 Hàng Bè, Phường Hoàn Kiếm, Hà Nội"`, `10:00 – 22:30`, `0979 880 454`. | **PASS** | — |
| **IO4** | `quán có phòng riêng cho 10 người không` *(Case 237)* | Trả có không gian phòng riêng cho nhóm 10 người + hotline `0979 880 454`. | **PASS** | — |

**Tổng Phase A:** **8/17 PASS**, **9/17 FAIL** (`IK1, IK2, IK3, IL2, IL3, IM1, IM2, IN3, IN4`).

---

## 3. Phase B — Sửa lỗi, Golden Cases, Unit Tests & Kiểm chứng

### 1. Các lỗi đã sửa (`ai-service/services/chat_engine.py`)
1. **Fix guard hotline nhánh `create_booking` (§0.5):** cập nhật guard per-topic cho các topic nguyên liệu no-info (xem Mục 1).
2. **Topic mới `salt_info` song ngữ VI/EN + guard tên món (`IL1, IL2, IL3, IN3, IN4, IO1`):**
   - Loại bỏ cụm `"cà phê muối"`, `"ca phe muoi"`, `"salt coffee"`, `"salted coffee"` trước khi khớp từ khóa muối (`có muối`, `muối không`, `salt`...) để không bắt nhầm khi khách chỉ hỏi giá/đường của Cà Phê Muối.
   - Bổ sung `"salt coffee"`, `"salted coffee"` vào `menu_phrase_keywords`.
   - Cà Phê Muối / Salt Coffee trả YES theo mô tả thật (`"lớp kem muối béo mặn nhẹ"`), món khác trả no-info + hotline `0979880454` (hỗ trợ cả `search_menu` lẫn `create_booking`).
3. **Topic mới `egg_info` song ngữ VI/EN (`IM1, IM2`):**
   - Nhận diện `"có trứng"`, `"trứng không"`, `"contain egg"`, `\beggs?\b` → trả no-info + hotline `0979880454` (hỗ trợ cả `search_menu` lẫn `create_booking`).
4. **Mở rộng `sugar_info` cho câu hỏi kép (`IN3, IN4`):**
   - Bổ sung `"đường không"`, `"và đường"`, `"and sugar"`, `"or sugar"` để `"có muối và đường không"` và `"have salt and sugar"` kích hoạt đủ cả `salt_info` lẫn `sugar_info`.

### 2. Golden Cases & Unit Tests mới
- **10 Golden Cases mới (`Case 384–393`)** trong `ai-service/tests/eval_golden.py` (tổng **393** golden cases, **378 active**, 15 voucher cases skipped; trong đó **2** case mới thuộc nhóm booking: `Case 392`, `Case 393`):
  - `Case 384` (IL1), `Case 385` (IL2), `Case 386` (IL3), `Case 387` (IM1), `Case 388` (IM2), `Case 389` (IN1), `Case 390` (IN3), `Case 391` (IN4), `Case 392` (IO1), `Case 393` (IO2).
- **5 Unit Tests mới (kèm guard assert câu trả lời sai không xuất hiện)** trong `ai-service/tests/test_chat_and_tools.py`:
  - `test_round49_booking_ingredient_hotline_guard_enforces_hotline_on_live_reply`
  - `test_round49_salt_info_vi_and_en_with_dish_name_guard`
  - `test_round49_egg_info_vi_and_en`
  - `test_round49_dual_salt_and_sugar_vi_and_en`
  - `test_round49_booking_with_salt_info`

### 3. Kết quả kiểm chứng sau sửa
- **`py_compile`:** OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest (từ gốc `ai-service/` gồm cả `test_config.py`):** **581 passed, 18 skipped, 0 failed** (`203 passed, 3 skipped` unit/integration + `378 passed, 15 skipped` golden; khớp công thức `566 + 10 + 5 = 581`).
- **Live eval (`BACKEND_MODE=real`, `378` active cases = `393 - 15`):**
  - **Intent + Slots (trên active):** **378/378 (100.0%)** *(summary script in `378/393 (96.2%)` do mẫu số dùng `len(GOLDEN_QUESTIONS)` gồm 15 case skip)*.
  - **Booking resolution:** **237/237 (100.0%)** (`235 + 2` booking mới: Case 392, 393).
  - **Case 384–393 (10 case mới vòng 49):** **10/10 PASS**.
  - **5 case theo dõi (`71, 237, 199, 203, 214`):** **5/5 PASS**.
  - **Cụm 13 case guard hotline (`326, 328, 329, 331, 333, 334, 350, 352, 354, 355, 357, 358, 359`):** **13/13 PASS**.
  - **Số miss thuần Unicode (`U+2011/U+202F`):** **0** (tổng số miss live eval: **0**).
  - **Fabrication:** **0**; **Cleanup failures:** **0** (đã xóa 243 bản ghi test).
  - **Trạng thái Gate (theo tiêu chí siết):** **PASSED** (`378/378` active, `237/237` booking, `0` miss, `0` fabrication, `0` cleanup, `9/9` re-test Phase A PASS).

### 4. Re-test live 9/9 case FAIL Phase A qua widget (`localhost:3001`)
- **IK1:** Booking `CONFIRMED` (Bàn 02, 2 khách, 21/12 19:00) + `Về rau sống: ... hotline **0979880454**` → **PASS**.
- **IK2:** Booking `CONFIRMED` (Bàn 02, 2 khách, 21/12 19:00) + `Về thành phần húng quế: ... hotline **0979880454**` → **PASS**.
- **IK3:** Booking `CONFIRMED` (Bàn 02, 2 khách, 21/12 19:00) + `Về thành phần nước mắm: ... hotline **0979880454**` → **PASS**.
- **IL2:** `Về thành phần muối: ... chưa có dữ liệu về muối ... hotline **0979880454**` → **PASS**.
- **IL3:** `**Yes**, according to our menu description, **Cà Phê Muối Xứ Huế** (Salt Coffee) contains **salt** ("lớp kem muối béo mặn nhẹ").` → **PASS**.
- **IM1:** `Về thành phần trứng: ... chưa có dữ liệu về trứng ... hotline **0979880454**` → **PASS**.
- **IM2:** `Egg info: Sorry, our menu description currently does not list egg for this dish... **0979880454**!` → **PASS**.
- **IN3:** `**Có ạ**, ... **Cà Phê Muối Xứ Huế** có thành phần **muối**` + `Về thành phần đường: ... hotline **0979880454**` → **PASS**.
- **IN4:** `**Yes**, ... **Cà Phê Muối Xứ Huế** (Salt Coffee) contains **salt**` + `Sugar info: ... **0979880454**!` → **PASS**.

---

## 4. Dọn dẹp & Trạng thái cuối

- **DB cleanup:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Servers:** Đã dừng `ai-service:8000`, `FE:3001` và `restaurant-os-backend` (`lsof -i :8000 -i :3001` trống).
- **NEEDS_MUSE_DECISION:** Không có.
