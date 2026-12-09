# Bug Hunt Round 44 Report (`ai/huy/fix-chat-booking-slots`)

- **Base HEAD**: `4ffbcca` (`origin/dev`: `4ce6fa2`)
- **Warm-up**: `totalColdHits=0` (`attempt=1 ok=true`); `HP1` chạm cold-start ở lượt đầu (`caseColdHits=1`) và đã re-probe live ngay sau đó → PASS.
- **Phase A (Live Widget, 17 cases)**: **7/17 PASS** (`HP1`, `HP2`, `HP3`, `HP4`, `HP5`, `HS1`, `HS2`), **10/17 FAIL** (`HQ1`, `HQ2`, `HQ3`, `HQ4`, `HQ5`, `HR1`, `HR2`, `HT1`, `HT2`, `HT3`), **0 `NEEDS_MUSE_DECISION`**.

---

## 1. Phần A — Bảng kết quả 17 case (trước fix)

| Case | Input | Kết quả thực tế (trước fix) | PASS/FAIL | Ghi chú |
| :--- | :--- | :--- | :---: | :--- |
| **HP1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có vị quế không` | Chạm cold-start lượt đầu; re-probe ngay sau đó tạo booking CONFIRMED (2 khách, Bàn 02, 21/12 19:00) + trả đúng `Về thành phần quế` chưa ghi rõ + hotline `0979880454`. | **PASS** | Đã hủy qua chat; không bịa thành phần. |
| **HP2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have anise` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Star anise info` chưa ghi rõ + hotline `0979880454` (đã xác nhận full streamed text qua probe). | **PASS** | Đủ cả 2 vế (EN). |
| **HP3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có hoa hồi không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Về thành phần hồi` chưa ghi rõ + hotline `0979880454`. | **PASS** | Không bịa thành phần. |
| **HP4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Cà Phê Muối có quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Về thành phần quế` chưa ghi rõ + hotline `0979880454`. | **PASS** | Không bịa thành phần. |
| **HP5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Ca Phe Muoi have star anise` | Tạo booking CONFIRMED (2 khách, Bàn 02) + trả đúng `Star anise info` chưa ghi rõ + hotline `0979880454`. | **PASS** | Đủ cả 2 vế (EN). |
| **HQ1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có húng quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bắt nhầm sang `cinnamon_info`** (`"Về thành phần quế: ... có quế hay không"`) thay vì trả lời về **húng quế**. | **FAIL** | Regex `\bquế\b` / `"quế không"` trong `cinnamon_info` bắt nhầm `"húng quế"`. |
| **HQ2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have basil` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về basil. | **FAIL** | Thiếu secondary topic `basil_info` (EN). |
| **HQ3** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có húng quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bắt nhầm sang `cinnamon_info`** (`"Về thành phần quế"`) thay vì **húng quế**. | **FAIL** | Cùng nguyên nhân HQ1 (`cinnamon_info` bắt nhầm `"húng quế"`). |
| **HQ4** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Nem Lụi có húng quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bắt nhầm sang `cinnamon_info`** (`"Về thành phần quế"`) thay vì **húng quế**. | **FAIL** | Cùng nguyên nhân HQ1 (`cinnamon_info` bắt nhầm `"húng quế"`). |
| **HQ5** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Nem Lui have basil` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về basil. | **FAIL** | Thiếu secondary topic `basil_info` (EN). |
| **HR1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Phở Bò có tía tô không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về tía tô. | **FAIL** | Thiếu secondary topic `perilla_info`. |
| **HR2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Pho Bo have perilla` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về perilla. | **FAIL** | Thiếu secondary topic `perilla_info` (EN). |
| **HS1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có bàn cho 20 người không` | Tạo booking CONFIRMED đúng **2 khách** (Bàn 02) + trả đúng bàn đơn tối đa 6 chỗ, nhóm 20 người hỗ trợ tách/ghép bàn + hotline `0979880454`. | **PASS** | Không cộng 20 vào booking 2 người; không bịa bàn 20 chỗ. |
| **HS2** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, do you have a table for 20 people` | Tạo booking CONFIRMED đúng **2 khách** (Bàn 02) + trả đúng `Each single table seats up to 6 guests, so we can split/merge tables for 20 guests` + hotline `0979880454`. | **PASS** | Đúng số khách và sức chứa thật (EN). |
| **HT1** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Bún Chả có tía tô không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về tía tô. | **FAIL** | Thiếu secondary topic `perilla_info`. |
| **HT2** | `đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, món Trà Mãng Cầu có húng quế không` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bắt nhầm sang `cinnamon_info`** (`"Về thành phần quế"`) thay vì **húng quế**. | **FAIL** | Cùng nguyên nhân HQ1 (`cinnamon_info` bắt nhầm `"húng quế"`). |
| **HT3** | `book a table for 2 on Dec 21 at 7pm, my name is An, phone 0901234567, any table is fine, does Tra Mang Cau have basil` | Tạo booking CONFIRMED (2 khách, Bàn 02) nhưng **bỏ sót hoàn toàn** câu hỏi về basil. | **FAIL** | Thiếu secondary topic `basil_info` (EN). |

### Danh sách bug tìm được (Phase A)
- **Bug HQ1, HQ3, HQ4, HT2 (4 cases VI)**: Đặt bàn + hỏi `"húng quế"` → bị `cinnamon_info` (`"quế không"` / `\bquế\b`) bắt nhầm và trả `"Về thành phần quế"` thay vì `"Về thành phần húng quế"`.
- **Bug HQ2, HQ5, HT3 (3 cases EN)**: Đặt bàn + hỏi `"basil"` → tạo booking thành công nhưng bỏ sót hoàn toàn câu hỏi về basil; đúng phải nói rõ mô tả thực đơn chưa ghi rõ có basil hay không + hotline `0979880454`.
- **Bug HR1, HR2, HT1 (3 cases VI/EN)**: Đặt bàn + hỏi `"tía tô"` / `"perilla"` → tạo booking thành công nhưng bỏ sót hoàn toàn câu hỏi về tía tô/perilla; đúng phải nói rõ mô tả thực đơn chưa ghi rõ + hotline `0979880454`.

---

## 2. Phần B — Cách sửa & Kiểm chứng sau fix

- **Root cause & File sửa**:
  - `ai-service/services/chat_engine.py`:
    1. Thêm `basil_info` (`"húng quế"`, `"hung que"`, `"rau húng"`, `"rau hung"`, `"thai basil"`, `"sweet basil"`, `\bbasil\b`) trả lời song ngữ VI/EN về **húng quế / basil** + hotline `0979880454`.
    2. Chặn false-positive trong `cinnamon_info` bằng điều kiện `("húng quế" not in msg and "hung que" not in msg)` để `"húng quế"` không bao giờ bị nhận nhầm thành `"quế"`.
    3. Thêm `perilla_info` (`"tía tô"`, `"tia to"`, `"lá tía tô"`, `"la tia to"`, `"perilla"`, `"shiso"`) trả lời song ngữ VI/EN về **tía tô / perilla** + hotline `0979880454`.
  - `ai-service/tests/eval_golden.py`: thêm 10 golden cases **Case 326–335** (`HQ1–HQ5, HR1–HR2, HT1–HT3`, tất cả thuộc nhóm `booking`).
  - `ai-service/tests/test_chat_and_tools.py`: thêm 2 unit tests (`test_basil_info_unknown_after_booking_vn_and_en` có assert `"thành phần quế" not in txt1`, và `test_perilla_info_unknown_after_booking_vn_and_en`).
- **Kiểm chứng sau sửa**:
  - **`py_compile`**: OK (`services/chat_engine.py`, `tests/eval_golden.py`, `tests/test_chat_and_tools.py`).
  - **Mock pytest**: **519/519 passed**, 0 failed (công thức: `507 baseline + 10 golden + 2 unit = 519`).
  - **Live eval (`BACKEND_MODE=real`, 335 cases)**:
    - Intent + Slots: **334/335 (99.7%)** (công thức: `325 + 10 = 335`; duy nhất **Case 71** `"quán ở đâu"` fail do Groq cooldown thoáng qua; **Cases 326–335 đều PASS**).
    - Booking resolution: **210/210 (100.0%)** (công thức: `200 baseline + 10 golden booking mới = 210`).
    - Fabrication: **0**, Cleanup failures: **0**, **GATE CHUNG: PASSED**.
  - **Re-test live widget (`localhost:3001`, 10 cases `HQ1–HQ5, HR1–HR2, HT1–HT3`)**: **10/10 PASS** (tất cả tạo booking CONFIRMED 2 khách trên Bàn 02 + trả đúng thông tin húng quế/basil hoặc tía tô/perilla + hotline `0979880454`, KHÔNG bị nhầm sang `"thành phần quế"`; đã hủy qua chat).
  - **Dọn dẹp DB**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567'` = **0**.
  - **Dừng server**: đã dừng `ai-service:8000` và `FE:3001`, xác nhận `lsof -i :8000 -i :3001` trống.
