# Báo Cáo Kiểm Tra Live End-to-End 1 Ca Đặt Bàn Thật (Widget Live → DB → Hủy)

- **Ngày kiểm tra**: `2026-12-07`
- **Nhánh**: `ai/huy/fix-chat-booking-slots` (local-only, chưa push, chưa mở PR)
- **Head trước báo cáo**: `2d77c14`
- **Session ID**: `439bfbbe-98c6-4831-bec7-6eed2e605eb2`
- **Mã đặt bàn thật (UUID)**: `4269bae3-c1f8-4ad2-b4c2-f67a34e43c72`

---

## §0. Cổng Bắt Đầu & Công Cụ

1. **Git**: Nhánh `ai/huy/fix-chat-booking-slots`, head `2d77c14`, `git status` sạch (chỉ có thư mục/file `doc/` untracked có sẵn).
2. **Servers**:
   - Spring Boot Backend: `http://127.0.0.1:8080` (`HTTP 200` trên `/api/v1/dishes`)
   - AI Service (`BACKEND_MODE=real`): `http://127.0.0.1:8000` (`HTTP 200` trên `/health`)
   - Frontend Dev Live (`NEXT_PUBLIC_AI_CHAT_MODE=live`, `NEXT_PUBLIC_AI_CHAT_URL=http://127.0.0.1:8000/api/v1/chat`): `http://127.0.0.1:3001` (`HTTP 200`)
   - Widget xác nhận ở live mode: không có `"Dữ liệu mẫu demo"`, không có `PC-MOCK-01`.
3. **Công cụ đã cài / sử dụng** (không thêm dependency vào `package.json`/`pom.xml`):
   - **Playwright**: `Version 1.65.2` — cài vào thư mục tạm `/tmp/pw-runner` bằng `npm install --prefix /tmp/pw-runner playwright`.
   - **Trình duyệt**: `Google Chrome` hệ thống (`/Applications/Google Chrome.app/Contents/MacOS/Google Chrome`) — do `playwright install chromium` không hỗ trợ `mac12`.
   - **PostgreSQL client**: `psql (PostgreSQL) 16.16 (Debian 16.16-1.pgdg12+1)` chạy qua `docker exec restaurant-os-pgvector psql`.
   - **Baseline `table_reservations` (`customer_phone = '0901234567'`)**: `0` dòng.

---

## §1. Hành Trình Đặt Bàn Qua Widget (Live Mode)

### Toàn bộ Transcript
- **[AI chào]**: `Xin chào quý khách! Em là Trợ lý ẩm thực Phố Cổ. Em có thể hỗ trợ quý khách đặt bàn, gợi ý món ngon, món chay hoặc các thông tin ưu đãi hấp dẫn hôm nay.`
- **[Khách — lượt 1]**: `21 tháng 12 lúc 7h tối còn bàn cho 2 người lớn 2 trẻ em không?`
- **[AI — lượt 1]** *(tool: `check_table_availability({"date": "2026-12-21", "time": "19:00", "party_size": 4, "area_preference": null})`, `latency_ms: 6164`)*:
  - Báo còn **3 bàn trống** cho ngày `21/12` lúc `19:00`, nhóm 4 người (2 người lớn + 2 trẻ em):
    - `58a0e2a0-6797-4f96-a135-7b619ded6992` — **Bàn 01** (Tầng 1 – Sảnh Chính, 4 chỗ)
    - `cae692e0-cb71-4235-a110-df1b63ecef3e` — **Bàn 04** (Tầng 1 – Sảnh Chính, 4 chỗ)
    - `f5523652-8c57-4b26-9592-e68d49e5fd0b` — **Bàn 03** (Tầng 1 – Sảnh Chính, 6 chỗ)
- **[Khách — lượt 2]**: `tên Khách Test E2E, SĐT 0901234567`
- **[AI — lượt 2]** *(tool: `create_booking(..., table_id="")` → trả `status: "needs_table_selection"`, `latency_ms: 2370`)*:
  - Hỏi lại khách muốn chọn bàn nào trong 3 bàn trống trên.
- **[Khách — lượt 3]**: `Chọn bàn 58a0e2a0-6797-4f96-a135-7b619ded6992`
- **[AI — lượt 3]** *(tool: `create_booking({"date": "2026-12-21", "name": "Khách Test E", "time": "19:00", "phone": "0901234567", "table_id": "58a0e2a0-6797-4f96-a135-7b619ded6992", "party_size": 4})` → `status: "success"`, `latency_ms: 2517`)*:
  - Xác nhận đặt bàn thành công với mã **`4269bae3-c1f8-4ad2-b4c2-f67a34e43c72`**.

### Thẻ Booking Hiển Thị Trên Widget
- **Mã Đặt Bàn**: `4269bae3-c1f8-4ad2-b4c2-f67a34e43c72`
- **Ngày**: `2026-12-21` (trong text: `21/12/2026`)
- **Giờ**: `19:00`
- **Số lượng**: `4 khách`
- **Trạng thái**: `CONFIRMED`
- **Bàn**: `Bàn 01 (Tầng 1 - Sảnh Chính)`
- **Trạng thái §1**: **PASS** (đặt bàn thật thành công, không có dữ liệu mẫu demo).

---

## §2. Xác Minh Trong Postgres

- **Câu query**:
  ```sql
  SELECT id, table_id, customer_name, customer_phone, guest_count,
         reservation_time AT TIME ZONE 'Asia/Ho_Chi_Minh' AS vn_time, status
  FROM table_reservations
  WHERE id = '4269bae3-c1f8-4ad2-b4c2-f67a34e43c72';
  ```
- **Kết quả trả về**:
  - `id`: `4269bae3-c1f8-4ad2-b4c2-f67a34e43c72`
  - `table_id`: `58a0e2a0-6797-4f96-a135-7b619ded6992` (Bàn 01)
  - `customer_name`: `Khách Test E` *(bị cắt ở ký tự số `2` của `E2E` — xem mục Lỗi mới phát hiện)*
  - `customer_phone`: `0901234567`
  - `guest_count`: `4`
  - `vn_time`: `2026-12-21 19:00:00`
  - `status`: `CONFIRMED`
- **Trạng thái §2**: **PASS**

---

## §3. Xác Minh Trên Màn Nhân Viên (`/pos/reservation`)

- **Thực hiện**: Điều hướng trong cùng context tới `http://localhost:3001/pos/reservation` và kiểm tra BE endpoint `GET http://127.0.0.1:8080/api/v1/reservations`.
- **Thực tế**:
  - Trên trang `/pos/reservation`: `STAFF_PAGE_HAS_BOOKING = false`.
  - Backend API `GET /api/v1/reservations` trả **HTTP 401 (`UNAUTHORIZED`)**: `{"success":false,"message":"Vui lòng đăng nhập để truy cập tài nguyên này.","error":{"code":"UNAUTHORIZED"}}`.
- **Kết luận §3**: **Không kiểm chứng được màn nhân viên** vì endpoint quản lý đặt bàn yêu cầu đăng nhập tài khoản nhân viên (`401 UNAUTHORIZED`) và trong phiên test không có sẵn phiên đăng nhập nhân viên (không tự tạo tài khoản). Đã đối chiếu thay thế trực tiếp bằng dữ liệu trong bảng `table_reservations` của Postgres ở §2 và §4.

---

## §4. Hủy & Xác Minh Dọn Sạch

1. **Hủy trong cùng đoạn chat**:
   - Khách nhập: `hủy đặt bàn 4269bae3-c1f8-4ad2-b4c2-f67a34e43c72`
   - AI gọi `cancel_booking({"phone": "0901234567", "booking_code": "4269bae3-c1f8-4ad2-b4c2-f67a34e43c72"})` (`latency_ms: 3193`) → `status: "success"`: `"Hủy đặt bàn 4269bae3-c1f8-4ad2-b4c2-f67a34e43c72 thành công"`.
2. **Tra lại Postgres theo mã**:
   - `SELECT id, status FROM table_reservations WHERE id = '4269bae3-c1f8-4ad2-b4c2-f67a34e43c72';` → `status = CANCELLED`.
3. **Kiểm tra bàn trống trả lại**:
   - `GET http://127.0.0.1:8080/api/v1/reservations/available-tables?time=2026-12-21T12:00:00Z&guestCount=4` → trả lại đầy đủ 3 bàn `VACANT`, bao gồm **Bàn 01** (`58a0e2a0-6797-4f96-a135-7b619ded6992`).
4. **Dọn sạch bản ghi test**:
   - `DELETE FROM table_reservations WHERE id = '4269bae3-c1f8-4ad2-b4c2-f67a34e43c72';` → `DELETE 1`.
   - Kiểm tra lại `SELECT COUNT(*) FROM table_reservations WHERE customer_phone = '0901234567';` → **`0`** dòng (khớp baseline ban đầu).
- **Trạng thái §4**: **PASS**

---

## Bảng Tổng Hợp & Kết Luận

| Bước | Kết quả | Ghi chú |
| :--- | :--- | :--- |
| **§0 Cổng bắt đầu + Công cụ** | **PASS** | `2d77c14`, BE 8080 + AI 8000 + FE 3001 live, Playwright `1.65.2` + Chrome + `psql 16.16` |
| **§1 Đặt bàn qua widget live** | **PASS** | Mã thật `4269bae3-c1f8-4ad2-b4c2-f67a34e43c72`, `2026-12-21`, `19:00`, `4 khách`, Bàn 01 |
| **§2 Xác minh trong Postgres** | **PASS** | `CONFIRMED`, `guest_count=4`, `2026-12-21 19:00:00`, `0901234567` |
| **§3 Xác minh màn nhân viên** | **BLOCKED (401)** | `GET /api/v1/reservations` yêu cầu đăng nhập nhân viên (`UNAUTHORIZED`); đã đối chiếu qua Postgres |
| **§4 Hủy + dọn sạch DB** | **PASS** | Widget hủy `CANCELLED`, hoàn lại Bàn 01 `VACANT`, `0` dòng test còn lại |

### Lỗi mới phát hiện (không sửa code trong ca test này)
- **Regex tách tên cắt mất số trong tên khách** (`ai-service/services/chat_engine.py:202`): khi khách nhập `tên Khách Test E2E, SĐT 0901234567`, tên bị lưu thành `Khách Test E` do lookahead `\d` dừng ngay trước chữ số `2`.

### Kết luận
Hành trình đặt bàn thật từ **widget live → Backend → Postgres → hủy trong widget → hoàn bàn** đã hoạt động đúng với ngày `21/12/2026`, giờ `19:00`, số người `4` (2 người lớn + 2 trẻ em) và mã đặt bàn thật `4269bae3-c1f8-4ad2-b4c2-f67a34e43c72` (chỉ riêng bước màn nhân viên cần phiên đăng nhập nhân viên nên chưa xác minh trực tiếp trên UI).
