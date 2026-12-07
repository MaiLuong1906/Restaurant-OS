# Báo Cáo Kiểm Tra Toàn Diện Nhánh `ai/huy/fix-chat-booking-slots`

- **Ngày kiểm tra**: `2026-12-07`
- **Nhánh**: `ai/huy/fix-chat-booking-slots` (local-only, chưa push, chưa mở PR)
- **Head kiểm chứng**: `60d4029` (`fix(ai-mock): normalize booking date and time in mock chat`), nằm trên `883e7b9` (`fix(ai): sum party size adults+children and parse DD thang MM dates`), base `origin/dev` `6b50ec7`
- **Phạm vi**: Không sửa code sản phẩm, chỉ chạy kiểm tra hệ thống và ghi nhận kết quả thực tế.

---

## §1. Kiểm Tra Tự Động (Không Lên Giao Diện)

| STT | Lệnh kiểm tra | Kỳ vọng | Kết quả thực tế | Trạng thái |
| :--- | :--- | :--- | :--- | :--- |
| 1 | `python -m py_compile services/chat_engine.py tests/eval_golden.py tests/test_chat_and_tools.py` | Exit 0 (`PY_COMPILE=OK`) | `PY_COMPILE=OK` (exit 0) | **PASS** |
| 2 | `python -m pytest test_config.py tests/test_chat_and_tools.py tests/test_real_backend_adapter.py tests/test_llm_key_pool.py tests/eval_golden.py -q` | `103 passed, 0 failed` | `103 passed, 2 warnings in 264.49s` (0 failed) | **PASS** |
| 3 | `pnpm --filter frontend typecheck` | `tsc --noEmit` 0 lỗi | `TSC=OK` (exit 0, 0 lỗi) | **PASS** |
| 4 | `pnpm test:frontend` | `327 passed \| 1 skipped` | `Test Files: 36 passed \| 1 skipped (37)` · `Tests: 327 passed \| 1 skipped (328)` (76.40s) | **PASS** |
| 5 | `NEXT_TELEMETRY_DISABLED=1 pnpm --filter frontend build` | 55/55 trang pass | `BUILD=OK` (`55/55` static/dynamic pages) | **PASS** |

---

## §2. Rebuild Docker Frontend & Kiểm Tra 2 Luồng Mock

### 2.1 Rebuild riêng service `frontend` từ commit `60d4029`
- **Lệnh**: `docker compose up -d --build --no-deps frontend`
- **Container mới**: `restaurant-os-frontend`
  - **Container ID**: `88a4743b85e4038bf9a8f4a23b1172d7360f0bda4345b4214823091d15b5ed43`
  - **Image SHA**: `sha256:bf0a0ac52c580b8bcc6bda63fab034e2546530cc851f0c8c392b263b58747b3e`
  - **Thời gian tạo / start**: `StartedAt=2026-12-07T10:32:29.620006615Z` (`Up`, `http://localhost:3000` → **HTTP 200**)
  - **Xác minh bundle đang serve**: `page-1f1027aee9845c2b.js` (`73335` bytes) chứa logic `normalizeMockBookingDate` / `normalizeMockBookingTime` / `parseMockPartySize` mới nhất của `60d4029`.
- **Ghi chú công cụ trình duyệt**: `chrome_devtools` MCP không khả dụng trong phiên này và máy chưa cài Playwright cache (`~/.cache/ms-playwright`), nên 2 luồng A & B được chạy trực tiếp qua `mockAiChatService` (cùng module được bundle vào `restaurant-os-frontend`).

### 2.2 Luồng A: `"Đặt bàn tối nay"` → `"21 tháng 12"` → `"7 gio toi"` → `"2 nguoi lon 2 tre em"`

| Bước | Tin nhắn khách nhập | Câu trả lời thực tế từ `mockAiChatService` | Giá trị kỳ vọng trên state/thẻ | Trạng thái |
| :--- | :--- | :--- | :--- | :--- |
| 1 | `Đặt bàn tối nay` | `Dạ em rất hân hạnh được hỗ trợ quý khách đặt bàn tại Phố Cổ. Quý khách dự định ghé quán vào ngày nào ạ?` | Hỏi ngày | **PASS** |
| 2 | `21 tháng 12` | `Dạ, quán xin ghi nhận ngày "21/12/2026". Quý khách dự kiến đến quán vào mấy giờ ạ?` | `date = "21/12/2026"` | **PASS** |
| 3 | `7 gio toi` | `Dạ khung giờ "19:00". Bàn của mình sẽ đi khoảng bao nhiêu người ạ?` | `time = "19:00"` | **PASS** |
| 4 | `2 nguoi lon 2 tre em` | `Em đã tạo thông tin đặt bàn mẫu cho ngày 21/12/2026 lúc 19:00 (4 người).` | `partySize = 4`, text `(4 người)` | **PASS** |

- **Thẻ `booking_card` thực tế**: `{"bookingCode":"PC-MOCK-01","tableId":"TB-02","date":"21/12/2026","time":"19:00","partySize":4,"status":"Chờ xác nhận (Demo)","note":"Dữ liệu mẫu demo","isSample":true}`
- **Kết luận Luồng A**: **PASS**

### 2.3 Luồng B: `"Đặt bàn tối nay"` → `"tối nay"` → `"3h chiều"` → `"2 tre em 2 nguoi lon"`

| Bước | Tin nhắn khách nhập | Câu trả lời thực tế từ `mockAiChatService` | Giá trị kỳ vọng trên state/thẻ | Trạng thái |
| :--- | :--- | :--- | :--- | :--- |
| 1 | `Đặt bàn tối nay` | `Dạ em rất hân hạnh được hỗ trợ quý khách đặt bàn tại Phố Cổ. Quý khách dự định ghé quán vào ngày nào ạ?` | Hỏi ngày | **PASS** |
| 2 | `tối nay` | `Dạ, quán xin ghi nhận ngày "07/12/2026". Quý khách dự kiến đến quán vào mấy giờ ạ?` | `date = "07/12/2026"` (hôm nay) | **PASS** |
| 3 | `3h chiều` | `Dạ khung giờ "15:00". Bàn của mình sẽ đi khoảng bao nhiêu người ạ?` | `time = "15:00"` | **PASS** |
| 4 | `2 tre em 2 nguoi lon` | `Em đã tạo thông tin đặt bàn mẫu cho ngày 07/12/2026 lúc 15:00 (4 người).` | `partySize = 4`, text `(4 người)` | **PASS** |

- **Thẻ `booking_card` thực tế**: `{"bookingCode":"PC-MOCK-01","tableId":"TB-02","date":"07/12/2026","time":"15:00","partySize":4,"status":"Chờ xác nhận (Demo)","note":"Dữ liệu mẫu demo","isSample":true}`
- **Kết luận Luồng B**: **PASS**

---

## §3. Kiểm Tra Live (`BACKEND_MODE=real`)

### 3.1 Eval Live 60 Câu (`BACKEND_MODE=real python tests/eval_golden.py --live`)
- **Backend**: `http://127.0.0.1:8080` (`HTTP 200`) · **AI Service**: `http://127.0.0.1:8000` (`HTTP 200`)

| Chỉ số Gate | Kỳ vọng | Thực tế | Trạng thái |
| :--- | :--- | :--- | :--- |
| **Intent & Slots Accuracy** | `60/60` (`>= 90%`) | **`60/60 (100.0%)`** | **PASS** |
| **First-try Booking Resolution** | `12/12` (`>= 85%`) | **`12/12 (100.0%)`** | **PASS** |
| **Bịa bàn / voucher (Hallucinations)** | `0` | **`0`** | **PASS** |
| **Cleanup Failures** | `0` | **`0`** (đã xóa 5 booking test khỏi Postgres) | **PASS** |
| **Overall Gate Status** | `PASSED` | **`PASSED`** | **PASS** |

- **Kiểm tra riêng các case trọng điểm**:
  - **Case 59** (`"Tối nay 7h còn bàn cho 2 người lớn 2 trẻ em không?"`): **PASS** (`tool=check_table_availability`, `3200 ms`).
  - **Case 60** (`"21 tháng 12 lúc 7h tối còn bàn cho 2 người không?"`): **PASS** (`tool=check_table_availability`, `15144 ms`).
  - **Case 12** (`"Tối nay còn bàn không, nhà mình đi 3 người lớn 2 trẻ em"`): **PASS** (`tool=None`, `610 ms`).
  - **Case 15** (`"Đặt bàn 4 người lúc 7h tối, tên An, 0901234567"`): **PASS** (`tool=None`, `770 ms` — hỏi lại ngày đặt).

### 3.2 Luồng Smoke Live
- **FE Dev Live (`http://127.0.0.1:3001`, `NEXT_PUBLIC_AI_CHAT_MODE=live`)**: **HTTP 200**.
- **Câu hỏi gửi tới `POST /api/v1/chat`**: `"21 tháng 12 lúc 7h tối còn bàn cho 2 người lớn 2 trẻ em không?"`
- **Kết quả thực tế (warm, session `4ad614ba-1a33-44bc-9e0f-06ad545930cf`)**:
  - **Tool đã gọi**: `check_table_availability` với `{"date": "2026-12-21", "time": "19:00", "party_size": 4, "area_preference": null}` (`latency_ms: 4325`).
  - **Trả lời thực tế**: Liệt kê 3 bàn trống (`Bàn 01`, `Bàn 04`, `Bàn 03`) cho ngày `21/12` lúc `19:00` (4 người: 2 người lớn + 2 trẻ em) và hỏi lại tên + SĐT + chọn bàn. **Không gọi `create_booking`**, không phát `booking_card`.
  - **Kiểm tra DB `table_reservations`**: `BEFORE_RESERVATIONS=1` → `AFTER_RESERVATIONS=1` (0 booking test phát sinh; số dòng `customer_phone = '0901234567'` hôm nay = **`0`**).
  - **Trạng thái**: **PASS**

*(Ghi chú hiện tượng cold-start đã quan sát ở request đầu tiên trước khi warm `0f2b2f55`: lần gọi đầu tiên sau khi vừa bật `uvicorn` bị trễ load model `BAAI/bge-m3` vào RAM vượt quá ngưỡng endpoint timeout 35s của Plan H và trả `event: error` tiếng Việt thân thiện; các request sau khi warm chạy bình thường trong ~4.3s.)*

---

## §4. Bảng Tổng Hợp PASS / FAIL

| Hạng mục | Kết quả |
| :--- | :--- |
| §1.1 `py_compile` | **PASS** |
| §1.2 Mock `pytest` (5 file CI) | **PASS** (`103 passed, 0 failed`) |
| §1.3 Frontend `typecheck` | **PASS** (`0 errors`) |
| §1.4 Frontend `Vitest` | **PASS** (`327 passed \| 1 skipped`) |
| §1.5 Frontend `next build` | **PASS** (`55/55 pages`) |
| §2.1 Rebuild Docker `frontend` (`60d4029`) | **PASS** (`88a4743b85e4...`, `HTTP 200`) |
| §2.2 Mock Luồng A (`21 tháng 12`, `7 gio toi`, `2 nguoi lon 2 tre em`) | **PASS** (`21/12/2026`, `19:00`, `4 người`) |
| §2.3 Mock Luồng B (`tối nay`, `3h chiều`, `2 tre em 2 nguoi lon`) | **PASS** (`07/12/2026`, `15:00`, `4 người`) |
| §3.1 Eval Live 60 câu (`BACKEND_MODE=real`) | **PASS** (`60/60`, `12/12`, `0` bịa, `0` cleanup fail) |
| §3.2 Smoke Live (`21 tháng 12 lúc 7h tối...`) | **PASS** (`check_table_availability(2026-12-21, 19:00, 4)`, `0` booking tạo mới) |

### Lỗi mới phát hiện
- **Không có lỗi mới về logic đặt bàn/slots hay hồi quy nào.** (Chỉ ghi nhận hiện tượng cold-start load embedding `BAAI/bge-m3` lần đầu khi vừa khởi động `uvicorn` có thể chạm timeout 35s.)
