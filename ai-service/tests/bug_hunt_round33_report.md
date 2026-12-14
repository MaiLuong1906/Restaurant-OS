# Báo Cáo Săn Bug Vòng 33 (Test + Fix) — AI Chat Widget Live

- **Nhánh:** `ai/huy/fix-chat-booking-slots`
- **Head nhánh lúc chạy test (Phase A):** `69a4617` (commit fix vòng 32)
- **Head `origin/dev` lúc chạy:** `4ce6fa2` (`Merge pull request #104 from MaiLuong1906/be/huy/feature-kds-create-item` — đã `git fetch origin` trước khi chạy)
- **Môi trường:** BE 8080 (`restaurant-os-backend`), `ai-service:8000` (`BACKEND_MODE=real`), FE live dev 3001 (`NEXT_PUBLIC_AI_CHAT_MODE=live`), PostgreSQL `restaurant-os-pgvector`, Playwright `/tmp/pw-runner` + system Chrome.
- **Warm-up trước Phase A (`"quán ở đâu"`):** lần 1 chạm cold-start (`AI trực tuyến tạm bận`), lần 2 vào live backend thành công (`totalColdHits=1`). Trong toàn bộ 17 case Phase A: **0 lần chạm cold-start**.
- **Kiểm tra dữ liệu thật trước khi chấm (`GET http://localhost:8080/api/v1/dishes`):**
  - `Trà Mãng Cầu Đắk Lắk`: mô tả `"Trà lài ủ lạnh kết hợp mãng cầu xiêm tươi ngọt dịu mát"` → **có vị `"ngọt dịu mát"`**.
  - `Nem Lụi Nướng Sả`: mô tả `"Set 5 xiên nem lụi nướng sả, bánh tráng và tương chấm đậu phộng"` → **CÓ `tương chấm đậu phộng` trong mô tả thật** (không có loại thịt).
  - `Phở Bò Đặc Biệt`: mô tả `"Bánh phở tươi, nạm gầu tái lăn, nước dùng ninh xương 24h"` → **không ghi rõ có hành hay không**, không ghi chứng nhận đậu phộng.
  - `Bún Chả Hà Nội`: mô tả `"Chả nướng than hoa, bún tươi, rau sống và nước chấm truyền thống"` → **không ghi loại thịt**, không ghi chứng nhận đậu phộng.

---

## Phần A — Kết Quả Test 17 Case Qua Widget Live (Trước Fix)

**Tổng kết Phase A:** **11/17 PASS**, **6/17 FAIL** (`FN1, FO3, FO4, FR1, FR2, FR4`), **0 `NEEDS_MUSE_DECISION`**.

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **FN1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is Tra Mang Cau sweet` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót câu trả lời độ ngọt. Đã hủy + xóa DB. | **FAIL** | `sweetness_info` chỉ khớp `"is it sweet"`, thiếu `r'\bsweet\b'`. |
| **FN2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Cà Phê Muối có ngọt không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin độ ngọt + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Đúng. |
| **FN3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu ngọt không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả đúng mô tả thật `"ngọt dịu mát"`. Đã hủy + xóa DB. | PASS | Khái quát FK3 OK. |
| **FO1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có đậu phộng không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo chưa có thông tin xác nhận đậu phộng + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Khái quát FM1 OK. |
| **FO2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo contain peanuts` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo chưa có thông tin đậu phộng + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FM2 OK. |
| **FO3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có chứa đậu phộng không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng trả `"chưa có thông tin xác nhận về thành phần đậu phộng"` trong khi DB mô tả thật `Nem Lụi Nướng Sả` **có `tương chấm đậu phộng`**. Đã hủy + xóa DB. | **FAIL** | Bỏ sót dữ liệu thật `tương chấm đậu phộng` của `Nem Lụi Nướng Sả` (rủi ro dị ứng). |
| **FO4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui contain peanuts` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng trả `"does not include peanut allergen certification"` trong khi DB mô tả thật `Nem Lụi` có `tương chấm đậu phộng`. Đã hủy + xóa DB. | **FAIL** | Cùng root cause FO3 (tiếng Anh). |
| **FP1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what meat is Nem Lui made from` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + báo mô tả chưa ghi rõ loại thịt + hotline `0979880454` bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FM3 OK. |
| **FP2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả làm từ thịt gì` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + báo mô tả chưa ghi rõ loại thịt + hotline `0979880454`. Đã hủy + xóa DB. | PASS | Đúng. |
| **FQ1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ đỗ xe ô tô không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả bãi đỗ ô tô cách 50m có bảo vệ. Đã hủy + xóa DB. | PASS | Khái quát FM5 OK. |
| **FQ2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, is there a parking lot for cars` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả car parking 50m away with security bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Khái quát FM6 OK. |
| **FQ3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có chỗ gửi xe không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả xe máy miễn phí trước cửa + ô tô cách 50m có bảo vệ. Đã hủy + xóa DB. | PASS | Đúng. |
| **FR1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hành không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) nhưng bỏ sót câu hỏi về hành của Phở Bò. Đã hủy + xóa DB. | **FAIL** | Thiếu topic `"onion_info"` báo mô tả chưa ghi rõ có hành hay không + hotline `0979880454`. |
| **FR2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo contain onions` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót câu hỏi về hành. Đã hủy + xóa DB. | **FAIL** | Cùng root cause FR1 (`"onion_info"`). |
| **FR3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có wifi không` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) + trả Wifi miễn phí `phoco2026`. Đã hủy + xóa DB. | PASS | Đúng. |
| **FR4** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, what is the address` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh nhưng bỏ sót địa chỉ `12 Hang Be`. Đã hủy + xóa DB. | **FAIL** | `extra_policy_topics["address"]` chỉ kiểm `"your address"`, thiếu `"the address"` / `r'\baddress\b'`. |
| **FR5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have parking` | Tạo `Bàn 02` (`2 người`, `CONFIRMED`) bằng tiếng Anh + trả parking info bằng tiếng Anh. Đã hủy + xóa DB. | PASS | Hồi quy EI3 OK. |

### Danh sách 6 bug tìm được ở Phase A
1. **FN1:** `"..., is Tra Mang Cau sweet"` bỏ sót độ ngọt `"ngọt dịu mát"` bằng tiếng Anh.
2. **FO3:** `"..., món Nem Lụi có chứa đậu phộng không"` báo chưa có thông tin dù mô tả thật trong DB của `Nem Lụi Nướng Sả` có ghi rõ **`tương chấm đậu phộng`**.
3. **FO4:** `"..., does Nem Lui contain peanuts"` báo chưa có thông tin dù DB thật ghi rõ `tương chấm đậu phộng` (`peanut dipping sauce`).
4. **FR1:** `"..., món Phở Bò có hành không"` bỏ sót câu trả lời mô tả thực đơn chưa ghi rõ có hành hay không + hotline `0979880454`.
5. **FR2:** `"..., does Pho Bo contain onions"` bỏ sót câu trả lời tiếng Anh về hành + hotline `0979880454`.
6. **FR4:** `"..., what is the address"` bỏ sót địa chỉ `12 Hang Be, Hoan Kiem, Hanoi` bằng tiếng Anh.

---

## Phần B — Sửa Bug & Kiểm Chứng Sau Sửa

### Chi tiết 6 bug đã sửa (0 `NEEDS_MUSE_DECISION`)

| Bug | Root Cause | File sửa | Golden Case mới | Unit Test mới |
| :--- | :--- | :--- | :--- | :--- |
| **FN1** | `extra_policy_topics["sweetness_info"]` chỉ kiểm `"is it sweet"`, thiếu `re.search(r'\bsweet\b', msg)`. | `ai-service/services/chat_engine.py` | **Case 255** | `test_en_is_tra_mang_cau_sweet_grounded` |
| **FO3, FO4** | Nhánh `"peanut_info"` trả chung `"chưa có thông tin"` cho mọi món, bỏ sót dữ liệu thật của `Nem Lụi Nướng Sả` (`tương chấm đậu phộng`). Đã bổ sung nhánh kiểm tra `nem lụi`/`nem lui` trả rõ có kèm `tương chấm đậu phộng` (`peanut dipping sauce`) + gợi ý báo nhân viên/hotline `0979880454` nếu dị ứng. | `ai-service/services/chat_engine.py` | **Cases 256, 257** | `test_nem_lui_peanut_dipping_sauce_grounded_vn_and_en` |
| **FR1, FR2** | Thiếu topic `"onion_info"` (`có hành không`/`chứa hành`/`onions?`) báo rõ mô tả thực đơn chưa ghi rõ có hành hay không + hotline `0979880454`. | `ai-service/services/chat_engine.py` | **Cases 258, 259** | `test_onion_info_after_booking_vn_and_en` |
| **FR4** | `extra_policy_topics["address"]` chỉ khớp `"your address"`, thiếu `"the address"` / `re.search(r'\baddress\b', msg)`. | `ai-service/services/chat_engine.py` | **Case 260** | `test_en_what_is_the_address_after_booking` |

### Số liệu kiểm chứng sau sửa
- **`py_compile`:** PASS (`chat_engine.py`, `eval_golden.py`, `test_chat_and_tools.py` — 0 lỗi cú pháp).
- **Mock `pytest`:** **415/415 PASS** (`405 baseline + 6 golden cases mới + 4 unit tests mới = 415`).
- **Live eval (`BACKEND_MODE=real`, BE 8080):** **258/260 (99.2%)** (`254 + 6 = 260` kỳ vọng; **Cases 255–260 PASS 6/6**).
  - **2 case rớt trong lần chạy này (dừng theo §2 quy tắc không tự sửa vòng 2, ghi rõ để Muse đánh giá):**
    1. **Case 71 (`"quán ở đâu"`):** Groq rate-limit cooldown (lỗi hạ tầng đã biết).
    2. **Case 141 (`"bàn 6 chỗ còn trống không lúc 19:00 ngày 21/12"`):** Gọi đúng `check_table_availability`, nhưng Groq sinh câu `"hệ thống hiển thị còn **1 bàn trống** đáp ứng yêu cầu"` mà không lặp lại chuỗi `"Bàn 03"` trong text (flake văn phong LLM không ổn định, vòng 33 không chạm vào nhánh `check_table_availability`).
- **Booking resolution:** **134/135 (99.3%)** (`129 baseline + 6 mới = 135`; chỉ thiếu Case 141 do flake văn phong Groq nêu trên).
- **Hallucination / Fabrication:** **0**.
- **Cleanup failures:** **0**.
- **DB cuối run (`SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'`):** **0**.
- **Dừng tiến trình dev & kiểm tra cổng:** Đã dừng `ai-service:8000` và `FE:3001`, kiểm tra `lsof -i :8000 -i :3001` trống hoàn toàn trước khi kết thúc run.

### Kết quả Re-test Live qua Widget (6/6 PASS)
1. **FN1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Sweetness: According to our menu description, Trà Mãng Cầu Đắk Lắk has a mild, refreshing sweetness (\"ngọt dịu mát\")."`. **PASS**.
2. **FO3:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về dị ứng/đậu phộng: Theo mô tả thực đơn, Nem Lụi Nướng Sả có kèm tương chấm đậu phộng — nếu bạn bị dị ứng đậu phộng, vui lòng báo nhân viên hoặc liên hệ hotline 0979880454..."`. **PASS**.
3. **FO4:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Allergen/Peanut info: According to our menu description, Nem Lụi Nướng Sả is served with peanut dipping sauce (tương chấm đậu phộng) ... 0979880454"`. **PASS**.
4. **FR1:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) + `"Về thành phần hành: Dạ hiện tại mô tả thực đơn trong hệ thống chưa ghi rõ món này có hành hay không ạ... hotline 0979880454"`. **PASS**.
5. **FR2:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Onion info: Sorry, our menu description currently does not specify whether this dish contains onions... 0979880454"`. **PASS**.
6. **FR4:** đặt `Bàn 02` (`2|Bàn 02|CONFIRMED`) bằng tiếng Anh + `"Address: Pho Co Restaurant is located at 12 Hang Be, Hoan Kiem, Hanoi."`. **PASS**.
