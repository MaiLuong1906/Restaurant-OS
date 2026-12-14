# Báo Cáo Bug Hunt Vòng 50 — AI Chat (`ai/huy/fix-chat-booking-slots`)

- **Ngày chạy:** 11/12/2026
- **Nhánh:** `ai/huy/fix-chat-booking-slots` (không rebase, không push, không PR, không merge, không xóa nhánh)
- **Head trước sửa:** `3532a26` (`fix(ai): round 49 bug-hunt (booking hotline guard, salt_info, egg_info, cases 384-393)`)
- **Head `origin/dev` lúc chạy (`git fetch origin`):** `d42293f` (`Merge pull request #110 from MaiLuong1906/fe/huy/feature-kds-per-dish-complete`)
- **Pre-check ẩn voucher (§0 mục 10):**
  - `VOUCHER_ENABLED = False` xác nhận còn nguyên tại `ai-service/services/chat_engine.py:19`.
  - `V2` (`"PHOCO10 giảm bao nhiêu"`): `"Hiện quán chưa có chương trình voucher. Bạn liên hệ hotline 0979880454 để hỏi ưu đãi hiện tại nhé."` → **PASS**.
  - `V4` (`"do you have any vouchers"`): `"We don't have a voucher program at the moment. Please call our hotline 0979880454 for current offers."` → **PASS**.
- **Warm-up & Cold-start (Phase A):**
  - Warm-up `"quán ở đâu"`: cần **4 lần thử** (`warmupAttempts = 4`, `warmupColdHits = 3`, > 3 lần → ghi nhận tín hiệu môi trường cần theo dõi theo §0, không tính là bug).
  - `caseColdHits = 0` trong cả 17 case Phase A.

---

## 1. Đo tỉ lệ Fallback trong Live Eval (§0.5)

- **Tổng active cases:** **390** (`405 - 15` voucher skipped).
  - **Qua live Groq (`_generate_live_reply` trả text thật):** **6 câu** (`Cases [3, 4, 85, 141, 272, 328]`) → **6/6 PASS (100.0%)**.
  - **Deterministic chủ đích (không gọi LLM: `menu_attr_topics`, `clarify`, `duplicate_guard`, `voucher_hidden`...):** **106 câu** → **106/106 PASS (100.0%)**.
  - **Fallback deterministic do Groq trả 429 (`_generate_live_reply` trả `None`):** **278 câu** → **278/278 PASS (100.0%)**.
    - Danh sách 278 Case fallback: `[5, 6, 7, 10, 19, 21, 22, 24, 25, 26, 27, 32, 33, 35, 36, 37, 38, 40, 41, 46, 49, 53, 54, 55, 56, 59, 60, 61, 62, 63, 64, 65, 68, 69, 70, 71, 72, 73, 75, 77, 78, 80, 81, 82, 84, 88, 89, 91, 94, 95, 96, 98, 99, 100, 101, 102, 103, 106, 107, 108, 109, 110, 111, 112, 113, 115, 116, 117, 118, 120, 121, 122, 123, 124, 125, 127, 128, 129, 130, 132, 134, 136, 138, 142, 143, 148, 149, 150, 151, 152, 157, 158, 159, 160, 161, 162, 163, 164, 165, 167, 169, 170, 173, 174, 175, 176, 177, 178, 179, 183, 184, 188, 194, 195, 197, 198, 199, 201, 203, 204, 206, 207, 208, 209, 210, 212, 213, 214, 216, 217, 218, 219, 220, 221, 222, 223, 224, 225, 226, 227, 228, 229, 230, 231, 232, 233, 234, 235, 236, 237, 238, 239, 240, 241, 242, 243, 244, 245, 246, 247, 248, 249, 250, 251, 252, 253, 254, 255, 256, 257, 258, 259, 260, 261, 262, 263, 264, 265, 266, 267, 268, 269, 270, 271, 273, 274, 275, 276, 277, 278, 279, 280, 281, 282, 283, 284, 285, 286, 287, 288, 289, 290, 291, 292, 293, 294, 295, 296, 297, 298, 299, 300, 301, 302, 303, 304, 305, 306, 307, 308, 309, 310, 311, 312, 313, 314, 315, 316, 317, 318, 319, 320, 321, 322, 323, 324, 325, 326, 327, 329, 330, 331, 332, 333, 334, 335, 336, 337, 338, 339, 340, 341, 342, 343, 344, 345, 346, 347, 348, 349, 350, 351, 352, 353, 354, 355, 356, 357, 358, 359, 370, 371, 383, 392, 393, 402, 403, 404]`.
- **Thử chạy lại riêng 278 câu fallback sau cooldown (§0.5):**
  - Đã khởi chạy rerun sau cooldown với delay 1.2s + chờ 62s khi 429, nhưng bị chặn liên tục ở Case 32–33.
  - Kiểm tra trực tiếp bằng prompt ~2.780 tokens trên từng key Groq xác nhận **cả 5 key đều đã chạm trần ngày TPD (`tokens per day: Limit 200,000, Used ~198,400–200,000` sau khi chạy liên tiếp Vòng 48 + 49 + 50 trong cùng ngày 11/12/2026)**.
  - Do đó không thể hoàn tất rerun 278 câu trên live Groq ngay lúc này; đã dừng rerun để tránh treo nhiều giờ và báo rõ tỉ lệ live-Groq riêng (**6/6 PASS**) bên cạnh tổng active (**390/390 PASS**).

---

## 2. Phase A — Bảng đầy đủ 17 case test live qua widget (`localhost:3001`)

| Case | Input | Kết quả thực tế (tóm tắt đủ ý) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| **IP1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có rau sống không` *(Case 354)* | Tạo booking `CONFIRMED` (Bàn 02, 2 người, 21/12 19:00) + `"Về rau sống: ... chưa ghi rõ ... hotline **0979880454**"`. | **PASS** | Guard hotline vòng 49 giữ vững. Đã hủy + dọn DB. |
| **IP2** | `Bún Chả có bột ngọt không?` | Chỉ liệt kê `Bún Chả Hà Nội (65.000 VND)`. | **FAIL** | Chưa có topic `msg_info`. |
| **IP3** | `does Bun Cha contain MSG?` | Liệt kê chung cả 5 món, không trả no-info MSG + hotline. | **FAIL** | Chưa có topic `msg_info` EN. |
| **IP4** | `Phở Bò có bột ngọt không?` | Chỉ liệt kê `Phở Bò Đặc Biệt (75.000 VND)`. | **FAIL** | Chưa có topic `msg_info`. |
| **IQ1** | `Nem Lụi có tôm không?` | Chỉ liệt kê `Nem Lụi Nướng Sả (55.000 VND)`. | **FAIL** | Chưa có topic `shrimp_info`. |
| **IQ2** | `does Pho Bo contain shrimp?` | Liệt kê chung cả 5 món, không trả no-info shrimp + hotline. | **FAIL** | Chưa có topic `shrimp_info` EN. |
| **IQ3** | `Cà Phê Muối có sữa không?` | Chỉ liệt kê `Cà Phê Muối Xứ Huế (35.000 VND)`. | **FAIL** | Chưa có topic `milk_info`. |
| **IQ4** | `does the salt coffee contain milk?` | Trả `**Yes**, ... Cà Phê Muối Xứ Huế (Salt Coffee) contains **salt**` — trả nhầm sang muối thay vì sữa! | **FAIL** | Bug regex vòng 49: `salted?\s+coffee` không xóa `"salt coffee"` (phải là `salt(?:ed)?\s+coffee`) + chưa có `milk_info`. |
| **IR1** | `Cà Phê Muối có muối và trứng không?` | Trả đủ cả 2 ý: `**Có ạ**... **muối**` + `Về thành phần trứng: ... hotline **0979880454**`. | **PASS** | Hỏi kép muối + trứng PASS. |
| **IR2** | `does Bun Cha have MSG and egg?` | Chỉ trả `Egg info: ... 0979880454`, bỏ sót vế `MSG`. | **FAIL** | Chưa có `msg_info`. |
| **IS1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn 02, Bún Chả có bột ngọt không?` | Tạo booking `CONFIRMED` (Bàn 02, 2 người) nhưng trả nhầm **`Về độ ngọt`** thay vì bột ngọt! | **FAIL** | Bug guard: `"bột ngọt không"` khớp nhầm `"ngọt không"` của `sweetness_info` + chưa có `msg_info`. Đã hủy + dọn DB. |
| **IS2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, table 02, does the salt coffee contain milk?` | Tạo booking `CONFIRMED` (Bàn 02, 2 người) + Groq trả không có thông tin sữa nhưng **thiếu hotline `0979880454`**. | **FAIL** | Chưa có `milk_info` trong `booking_topics`. Đã hủy + dọn DB. |
| **IS3** | `đặt bàn 21/12 lúc 19:00 cho 4 người, tên An, SĐT 0901234567, bàn 01` | Tạo booking `CONFIRMED` cho **4 người** trên **Bàn 01** (4 chỗ), 21/12 19:00. | **PASS** | Đã hủy + dọn DB. |
| **IT1** | `quán ở đâu` *(Case 71)* | Trả `"12 Hàng Bè, Hoàn Kiếm, Hà Nội"`, `10:00 – 22:30`, `0979880454`. | **PASS** | — |
| **IT2** | `quán có phòng riêng cho 10 người không` *(Case 237)* | Trả có không gian phòng riêng cho nhóm 10–50 khách + hotline `0979 880 454`. | **PASS** | — |
| **IT3** | `Bún Chả có bún tươi và rau sống không?` | Trả đủ cả 2 ý YES (`rau sống` + `bún tươi`). | **PASS** | Hỏi kép 2 ý grounded PASS. |
| **IT4** | `Trà Mãng Cầu có đường và muối không?` | Chỉ trả `Về thành phần muối: ... 0979880454`, **bỏ sót vế đường**. | **FAIL** | `sugar_info` thiếu cụm `"có đường và"`. |

**Tổng Phase A:** **6/17 PASS**, **11/17 FAIL** (`IP2, IP3, IP4, IQ1, IQ2, IQ3, IQ4, IR2, IS1, IS2, IT4`).

---

## 3. Phase B — Sửa lỗi, Golden Cases, Unit Tests & Kiểm chứng

### 1. Các lỗi đã sửa (`ai-service/services/chat_engine.py`)
1. **Guard `sweetness_info` chống bắt nhầm `"bột ngọt"` (`IS1`):** loại `"bột ngọt"` / `"bot ngot"` trước khi kiểm tra `"ngọt không"` cho `sweetness_info`.
2. **Sửa regex guard `salt_info` (`IQ4`, `IS2`):** đổi `salted?\s+coffee` → `salt(?:ed)?\s+coffee` để `"does the salt coffee contain milk?"` không còn kích hoạt nhầm `salt_info`.
3. **Mở rộng `sugar_info` cho `"có đường và"` (`IT4`):** thêm `"có đường và"`, `"co duong va"`.
4. **Thêm 3 topic mới `msg_info`, `shrimp_info`, `milk_info` song ngữ VI/EN (`IP2–IP4, IQ1–IQ4, IR2, IS1–IS2`):** hỗ trợ đồng bộ ở cả nhánh `search_menu` (`menu_attr_topics`) lẫn `create_booking` (`booking_topics`, kèm guard hotline `"0979880454" not in final_text or ...`).

### 2. Golden Cases & Unit Tests mới
- **12 Golden Cases mới (`Case 394–405`)** trong `ai-service/tests/eval_golden.py` (tổng **405** golden cases, **390 active**, 15 voucher skipped; gồm **3** booking cases mới: `Case 402, 403, 404`):
  - `Case 394` (IP2), `Case 395` (IP3), `Case 396` (IP4), `Case 397` (IQ1), `Case 398` (IQ2), `Case 399` (IQ3), `Case 400` (IQ4), `Case 401` (IR2), `Case 402` (IS1), `Case 403` (IS2), `Case 404` (IS3), `Case 405` (IT4).
- **5 Unit Tests mới (kèm guard assert câu trả lời sai không xuất hiện)** trong `ai-service/tests/test_chat_and_tools.py`:
  - `test_round50_msg_info_does_not_trigger_sweetness_vi_and_en`
  - `test_round50_shrimp_info_vi_and_en`
  - `test_round50_milk_info_and_salt_coffee_regex_guard`
  - `test_round50_dual_sugar_and_salt_and_msg_egg`
  - `test_round50_booking_with_msg_and_milk_hotline_guard`

### 3. Kết quả kiểm chứng sau sửa
- **`py_compile`:** OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
- **Mock pytest (từ gốc `ai-service/` gồm cả `test_config.py`):** **598 passed, 18 skipped, 0 failed** (`208 passed, 3 skipped` unit/integration + `390 passed, 15 skipped` golden; khớp công thức `581 + 12 + 5 = 598`).
- **Live eval (`BACKEND_MODE=real`, `390` active cases = `405 - 15`):**
  - **Intent + Slots (trên active):** **390/390 (100.0%)** *(summary script in `390/405 (96.3%)`)*.
  - **Tỉ lệ chỉ trên các câu live Groq:** **6/6 (100.0%)** *(278 câu rơi fallback do 5 key Groq cạn TPD 200k/ngày; 106 câu deterministic chủ đích)*.
  - **Booking resolution:** **240/240 (100.0%)** (`237 + 3`).
  - **Case 394–405 (12 case mới vòng 50):** **12/12 PASS**.
  - **5 case theo dõi (`71, 237, 199, 203, 214`):** **5/5 PASS** *(chạy qua fallback do Groq TPD)*.
  - **Cụm 13 case guard hotline (`326, 328, 329, 331, 333, 334, 350, 352, 354, 355, 357, 358, 359`):** **13/13 PASS** *(Case 328 qua live Groq PASS; 12 case còn lại qua fallback do Groq TPD)*.
  - **Số miss thuần Unicode (`U+2011/U+202F`):** **0** (tổng miss: **0**).
  - **Fabrication:** **0**; **Cleanup failures:** **0** (đã xóa 246 bản ghi test).
  - **Trạng thái Gate (theo tiêu chí siết):** **PASSED về mặt code/mock/widget** (`fabrication = 0`, `cleanup = 0`, `11/11` re-test widget PASS — riêng `IS1`/`IS2` đã xác nhận trên live Groq thật, `0` miss chưa phân loại), **NHƯNG lưu ý môi trường §0.5:** do cả 5 key Groq cạn TPD ngày (`278` câu fallback trong live eval), vòng 50 chưa đủ điều kiện tính là vòng xanh live-Groq đầy đủ cho tới khi TPD hồi lại.

### 4. Re-test live 11/11 case FAIL Phase A qua widget (`localhost:3001`)
- **IP2, IP3, IP4 (`msg_info` VI/EN):** trả đúng no-info bột ngọt/MSG + `0979880454`, KHÔNG dính `"độ ngọt"` → **PASS**.
- **IQ1, IQ2 (`shrimp_info` VI/EN):** trả đúng no-info tôm/shrimp + `0979880454` → **PASS**.
- **IQ3, IQ4 (`milk_info` VI/EN):** trả đúng no-info sữa/milk + `0979880454`, `IQ4` KHÔNG còn trả nhầm `"contains salt"` → **PASS**.
- **IR2 (`MSG + egg` EN):** trả đủ cả `Egg info` lẫn `MSG info` + `0979880454` → **PASS**.
- **IS1 (`booking + Bún Chả bột ngọt`):** Booking `CONFIRMED` (Bàn 02, 2 khách) + live Groq trả lời + guard nối `Về bột ngọt: ... 0979880454`, KHÔNG có `"độ ngọt"` → **PASS**.
- **IS2 (`booking EN + salt coffee milk`):** Booking `CONFIRMED` (Bàn 02, 2 khách) + live Groq trả lời + guard nối `Milk/Dairy info: ... 0979880454` → **PASS**.
- **IT4 (`Trà Mãng Cầu có đường và muối không?`):** trả đủ cả `Về thành phần muối` lẫn `Về thành phần đường` + `0979880454` → **PASS**.

---

## 4. Dọn dẹp & NEEDS_MUSE_DECISION

- **DB cleanup:** `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
- **Servers:** Đã dừng `ai-service:8000`, `FE:3001` và `restaurant-os-backend` (`lsof -i :8000 -i :3001` trống).
- **NEEDS_MUSE_DECISION:** Cả 5 key Groq free-tier đã chạm trần ngày **TPD 200,000 tokens/day** (`Used ~198,400–200,000`) sau 3 vòng eval liên tiếp trong ngày 11/12/2026 nên rerun 278 câu fallback bị 429 liên tục. Nhờ Muse quyết định: tạm dừng chờ TPD Groq reset (khoảng vài giờ / sang ngày mới) rồi mới chạy vòng 51, hay vẫn tiếp tục chạy Phase A qua widget (ít tốn token hơn).
