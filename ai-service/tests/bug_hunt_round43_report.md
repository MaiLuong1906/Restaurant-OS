# Bug Hunt Round 43 Report (`ai/huy/fix-chat-booking-slots`)

- **Base HEAD**: `17ebee0` (`origin/dev`: `4ce6fa2`)
- **Warm-up**: `totalColdHits=0` (`attempt=1 ok=true`); `HK1` chạm cold-start 1 lần ở lượt đầu (`caseColdHits=1`) và đã re-probe live ngay sau đó → PASS.
- **Phase A (Live Widget, 17 cases)**: **7/17 PASS** (`HK1`, `HK2`, `HK3`, `HK4`, `HN1`, `HN2`, `HO1`), **10/17 FAIL** (`HL1`, `HL2`, `HL3`, `HL4`, `HL5`, `HM1`, `HM2`, `HM3`, `HO2`, `HO3`), **0 `NEEDS_MUSE_DECISION`**.

---

## 1. Phần A — Bảng kết quả 17 case (trước fix)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **HK1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có ngò rí không` | Lượt đầu chạm cold-start (`AI trực tuyến tạm bận`); re-probe ngay sau đó tạo booking CONFIRMED (2 khách, Bàn 02, 21/12 19:00) + trả đúng chưa ghi rõ rau mùi/ngò rí + hotline `0979880454`. | **PASS** | Đã hủy qua chat; không bịa thành phần. |
| **HK2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have coriander` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Cilantro/Coriander info` chưa ghi rõ + hotline `0979880454`. | **PASS** | Đủ cả 2 vế (EN). |
| **HK3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có rau mùi không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng mô tả thực đơn chưa ghi rõ rau mùi + hotline `0979880454`. | **PASS** | Không bịa thành phần. |
| **HK4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Cà Phê Muối có rau mùi không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng mô tả thực đơn chưa ghi rõ rau mùi + hotline `0979880454`. | **PASS** | Không bịa thành phần. |
| **HL1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về quế. | **FAIL** | Thiếu secondary topic `cinnamon_info`. |
| **HL2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have cinnamon` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về cinnamon. | **FAIL** | Thiếu secondary topic `cinnamon_info` (EN). |
| **HL3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về quế. | **FAIL** | Thiếu secondary topic `cinnamon_info`. |
| **HL4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về quế. | **FAIL** | Thiếu secondary topic `cinnamon_info`. |
| **HL5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have cinnamon` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về cinnamon. | **FAIL** | Thiếu secondary topic `cinnamon_info` (EN). |
| **HM1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có hồi không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về hồi. | **FAIL** | Thiếu secondary topic `star_anise_info`. |
| **HM2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have star anise` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về star anise. | **FAIL** | Thiếu secondary topic `star_anise_info` (EN). |
| **HM3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có hồi không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về hồi. | **FAIL** | Thiếu secondary topic `star_anise_info`. |
| **HN1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho 12 người không` | Tạo booking CONFIRMED đúng **2 khách** (Bàn 02) + giải thích bàn đơn tối đa 6 chỗ, nhóm 12 người hỗ trợ tách 2 bàn / ghép bàn + hotline `0979880454`. | **PASS** | Không bị cộng 12 vào booking 2 người; không bịa bàn 12 chỗ. |
| **HN2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 12 people` | Tạo booking CONFIRMED đúng **2 khách** (Bàn 02) + trả đúng `Each single table seats up to 6 guests, so we can split/merge tables for 12 guests` + hotline `0979880454`. | **PASS** | Đúng số khách và sức chứa thật (EN). |
| **HO1** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Bun Cha have cilantro` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Cilantro/Coriander info` chưa ghi rõ + hotline `0979880454`. | **PASS** | Đủ cả 2 vế (EN). |
| **HO2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về quế. | **FAIL** | Thiếu secondary topic `cinnamon_info`. |
| **HO3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have cinnamon` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về cinnamon. | **FAIL** | Thiếu secondary topic `cinnamon_info` (EN). |

### Danh sách bug tìm được (Phase A)
- **Bug HL1–HL5, HO2–HO3 (7 cases)**: Đặt bàn + hỏi thành phần quế / cinnamon trong cùng 1 tin (VI & EN) → tạo booking thành công nhưng bỏ sót hoàn toàn vế hỏi quế; đúng phải nói rõ mô tả thực đơn chưa ghi rõ có quế hay không + hotline `0979880454` (vì dữ liệu thật của cả 5 món không có thông tin quế).
- **Bug HM1–HM3 (3 cases)**: Đặt bàn + hỏi thành phần hồi / star anise trong cùng 1 tin (VI & EN) → tạo booking thành công nhưng bỏ sót hoàn toàn vế hỏi hồi; đúng phải nói rõ mô tả thực đơn chưa ghi rõ có hồi hay không + hotline `0979880454` (vì dữ liệu thật của cả 5 món không có thông tin hồi).

---

## 2. Phần B — Cách sửa & Kiểm chứng sau fix

- **Root cause & File sửa**:
  - `ai-service/services/chat_engine.py`: bổ sung 2 secondary topic sau khi tạo booking:
    1. `cinnamon_info` (`"có quế không"`, `"co que khong"`, `"chứa quế"`, `"chua que"`, `"quế không"`, `"vị quế"`, `"mùi quế"`, `"cinnamon"`, `\bquế\b`) — trả lời song ngữ VI/EN nêu rõ mô tả thực đơn chưa ghi rõ có quế hay không + hotline `0979880454`.
    2. `star_anise_info` (`"có hồi không"`, `"co hoi khong"`, `"chứa hồi"`, `"chua hoi"`, `"hoa hồi"`, `"hoa hoi"`, `"đại hồi"`, `"dai hoi"`, `"mùi hồi"`, `"vị hồi"`, `"star anise"`, `"anise"`) — trả lời song ngữ VI/EN nêu rõ mô tả thực đơn chưa ghi rõ có hồi hay không + hotline `0979880454` (tránh bắt nhầm `"hỏi"` / `"phản hồi"`).
  - `ai-service/tests/eval_golden.py`: thêm 10 golden cases **Case 316–325** (`HL1–HL5, HM1–HM3, HO2–HO3`, tất cả thuộc nhóm `booking`).
  - `ai-service/tests/test_chat_and_tools.py`: thêm 2 unit tests (`test_cinnamon_info_unknown_after_booking_vn_and_en`, `test_star_anise_info_unknown_after_booking_vn_and_en`).
- **Kiểm chứng sau sửa**:
  - **`py_compile`**: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
  - **Mock pytest**: **507/507 passed**, 0 failed (công thức: `495 baseline + 10 golden + 2 unit = 507`).
  - **Live eval (`BACKEND_MODE=real`, 325 cases)**:
    - Intent + Slots: **324/325 (99.7%)** (công thức: `315 + 10 = 325`; duy nhất **Case 71** `"quán ở đâu"` fail do Groq cooldown thoáng qua; **Cases 316–325 đều PASS**).
    - Booking resolution: **200/200 (100.0%)** (công thức: `190 baseline + 10 golden booking mới = 200`).
    - Fabrication: **0**, Cleanup failures: **0**, **GATE CHUNG: PASSED**.
  - **Re-test live widget (`localhost:3001`, 10 cases `HL1–HL5, HM1–HM3, HO2–HO3`)**: **10/10 PASS** (tất cả tạo booking CONFIRMED 2 khách trên Bàn 02 + trả đúng thông tin quế/cinnamon hoặc hồi/star anise + hotline `0979880454`; đã hủy qua chat).
  - **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
  - **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
