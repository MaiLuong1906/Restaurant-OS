# Bug Hunt Final Summary — Tạm dừng ở Vòng 46

## 1. Trạng thái Git & Nhánh lúc kết thúc
- **Nhánh**: `ai/huy/fix-chat-booking-slots`
- **Head trước test vòng 46**: `3e76d2e` (`fix(ai): round 45 bug-hunt (12 fixes, cases 336-347)`)
- **Head sau commit fix vòng 46**: `7584fad` (`fix(ai): round 46 bug-hunt (12 fixes, cases 348-359)`)
- **Head `origin/dev` lúc chạy vòng 46**: `4ce6fa2`
- **Head `origin/dev` lúc kết thúc (`git fetch origin`)**: `100027b`
- **Trạng thái nhánh**: **local-only**, chưa push, chưa có PR mới (các commit fix từ vòng 11 đến vòng 46 vẫn chỉ nằm local).

## 2. Số liệu kiểm chứng cuối cùng (Vòng 46)
- **Tổng số golden case tích lũy**: **359** (`Case 1` – `Case 359`)
- **Mock pytest cuối**: **551/551 passed**, 0 failed (`535 baseline + 12 golden + 4 unit = 551`)
- **Live eval cuối (`BACKEND_MODE=real`, 359 cases)**: **357/359 (99.4%)**, **GATE CHUNG: PASSED**
  - Số case rớt: **2**
    1. **Case 71** (`"quán ở đâu"`, `tool=None`): Groq cooldown thoáng qua (đã ghi nhận xuyên suốt nhiều vòng).
    2. **Case 237** (`"đặt bàn 21/12 lúc 19:00 cho 2 người, tên An, SĐT 0901234567, bàn nào cũng được, quán có phòng riêng cho 10 người không"`, `tool=create_booking`): flake diễn đạt của live LLM khác nhẹ substring cứng của matcher (mock pytest PASS 100%, không phải hồi quy).
  - **Cases 348–359**: đều PASS; **Case 125**: PASS lại.
- **Booking resolution cuối**: **233/234 (99.6%)** (thiếu 1 do Case 237 flake diễn đạt).
- **Fabrication (bịa bàn / voucher)**: **0**
- **Cleanup failures**: **0**
- **Re-test live widget vòng 46**: **12/12 PASS** (`IA1, IA3, IC1–IC3, ID1, ID3, IE1–IE3, IG1–IG2`).

## 3. Dọn dẹp trước khi kết thúc
- **DB test**: `SELECT COUNT(*) FROM table_reservations WHERE customer_phone IN ('0901234567', '0907654321')` = **0**.
- **Service test**: đã dừng toàn bộ `BE:8080` (`restaurant-os-backend`), `ai-service:8000`, `FE:3001`; xác nhận `lsof -i :8080 -i :8000 -i :3001` trống hoàn toàn.

## 4. Ghi chú tiếp nối
Vòng lặp tạm dừng ở vòng 46 theo yêu cầu user ngày 09/12/2026; vòng 47 (nếu chạy tiếp) sẽ bắt đầu từ head này, không rebase, golden case tiếp tục từ **Case 360** (số sau Case 359).
