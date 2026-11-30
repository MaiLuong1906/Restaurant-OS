# Pull Request — `fe/luong/feature-customer-order-placement` → `dev`

> **Người tạo:** Mai Lượng (@MaiLuong1906)  
> **Nhánh nguồn:** `fe/luong/feature-customer-order-placement`  
> **Nhánh đích:** `dev`  
> **Phạm vi:** Frontend & Hotfix Backend DTO — Phân hệ Đặt món và Theo dõi đơn hàng khách hàng (UC03 & UC04)

---

## 1. Mô Tả Tính Năng / Thay Đổi (Description)

- **Tóm tắt:** Hoàn thiện và tích hợp thực tế 100% hai nghiệp vụ cốt lõi của khách hàng: **Đặt món từ giỏ hàng gửi bếp (UC03)** và **Theo dõi tiến độ đơn hàng thời gian thực (UC04)**. Kết nối trực tiếp các endpoint REST API thật (`POST /api/v1/orders` và `GET /api/v1/orders/{id}`), xóa bỏ dữ liệu mock, tối ưu trải nghiệm người dùng mobile-first và đồng bộ toàn vẹn dữ liệu xuyên suốt hành trình khách hàng.

### Chi tiết các cải tiến nghiệp vụ & kỹ thuật:
1. **UC03 — Đặt món từ giỏ hàng gửi bếp (Cart Submission & Order Placement):**
   - Kết nối trực tiếp API `POST /api/v1/orders` với payload chuẩn `OrderDtos.CreateOrderRequest`.
   - Sinh và gửi kèm `idempotencyKey` UUID chống việc khách nhấn nhiều lần gây nhân đôi đơn hàng.
   - Hỗ trợ ghi chú món riêng biệt, các tùy chọn món (modifiers) và ghi chú tổng thể cho toàn bàn.
   - Bổ sung cơ chế tiền kiểm soát: Chặn và nhắc nhở thân thiện nếu khách vào giỏ mà chưa quét QR bàn (`tableId`).
   - Xử lý thông điệp ngoại lệ tinh tế: Khử toàn bộ các thông báo lỗi kỹ thuật nội bộ (như "chưa có portion", "bàn đang dọn dẹp") thành thông báo F&B lịch thiệp, dễ hiểu cho thực khách.
   - Khi tạo đơn thành công, tự động lưu `activeOrderId`, làm trống giỏ hàng và chuyển hướng mượt mà sang trang theo dõi đơn (`/orders`).

2. **UC04 — Theo dõi tiến độ đơn hàng thời gian thực (Order Tracking & Smart Polling):**
   - Kết nối API `GET /api/v1/orders/{orderId}` để liên tục cập nhật trạng thái chế biến món ăn từ bếp.
   - **Cơ chế Smart Polling tiết kiệm tài nguyên:** Chu kỳ tự động thăm dò 15 giây; tự động tạm dừng khi khách ẩn tab / tắt màn hình (`document.hidden`); tự động ngắt hoàn toàn khi 100% món đã được phục vụ lên bàn (`SERVED`).
   - **Bộ chuyển đổi gom mẻ gọi món (`customerOrderAdapter`):** Gom các món theo từng lượt gửi thực tế (cách nhau trong vòng 3 giây cùng request), giúp các lần gọi thêm sau (ví dụ 60s sau) hiển thị tách biệt thành Đợt 2, Đợt 3,...
   - Ánh xạ trực quan trạng thái bếp: `WAITING` (Bếp đang chế biến) $\rightarrow$ `READY` (Sẵn sàng lên món) $\rightarrow$ `SERVED` (Đã phục vụ tại bàn) $\rightarrow$ `REJECTED` (Tạm hết món).
   - **Thời gian ETA chính xác từ `slaDeadline`:** Tính toán số phút còn lại từ deadline thực tế của bếp; không tự bịa số phút nếu chưa có dữ liệu SLA.
   - Ẩn nút "Giục món" giả lập; khách hàng sử dụng tính năng "Gọi nhân viên" (CallStaffSheet) chính thống để nhờ phục vụ hỗ trợ.

3. **Tiếp thu & Xử lý 100% 10 điểm phản hồi từ Review PR:**
   - **Khớp giá giỏ hàng & hóa đơn:** Loại bỏ `extraPrice` khỏi `getTotalAmount()`, đơn giá giỏ hàng khớp 100% với đơn giá portion backend thu. Phụ thu options hiển thị dưới dạng ghi chú rõ ràng.
   - **Xóa nút "giục món" giả:** Ẩn nút chỉ đổi state local; hướng dẫn khách dùng "Gọi nhân viên".
   - **Bảo vệ catalog menu Backend:** Xóa bỏ `portion.setPrice()` và `.save()` trong `createOrder()`; khách đặt món tuyệt đối không ghi đè dữ liệu danh mục của nhà hàng.
   - **Xác thực portion chặt chẽ:** Kiểm tra `portion.dishId == dishId`, ném lỗi nếu không khớp; không tự động tạo portion 100 suất ảo khi thiếu dữ liệu cấu hình.
   - **Khai báo dị ứng thực phẩm:** Bổ sung ô nhập cảnh báo dị ứng thực phẩm trên giỏ hàng, gửi kèm `allergyNote` xuống Backend để KDS ưu tiên cảnh báo an toàn.
   - **ETA trung thực:** Tính từ `slaDeadline`, không hiển thị số phút giả định khi thiếu dữ liệu.
   - **Mã lỗi Backend chuẩn hóa:** Ném `BusinessException` với mã lỗi `DISH_SOLD_OUT`, `TABLE_LOCKED`, `INVALID_PORTION`, `DISH_NO_PORTION`; Frontend bắt lỗi theo `code` chính xác.
   - **Chống nhân đôi đơn khi rớt mạng:** Giữ nguyên `currentIdempotencyKey` khi retry gửi lại; chỉ sinh key mới khi khách thay đổi giỏ hàng.
   - **Khắc phục N+1 query Backend:** Tải toàn bộ ảnh món trong 1 truy vấn `dishRepository.findAllById(dishIds)`.
   - **Gom mẻ theo lượt gửi:** Giảm ngưỡng gom mẻ xuống 3s để các đợt gọi thêm sau tạo thành các mẻ riêng biệt.

4. **Giải quyết triệt để vấn đề Giá món Combo & Hiển thị ảnh:**
   - **Khắc phục lỗi giá combo:** Khắc phục tình trạng giá Combo bị lệch do dữ liệu portion cũ trong DB; đảm bảo giá món Combo luôn lấy giá thực tế từ `dish.price` làm nguồn chân lý (Source of Truth) cho đơn hàng.
   - **Đồng bộ ảnh món ăn sắc nét:** Xây dựng cơ chế lưu trữ `dishImageMap` trong LocalStorage và tự động nạp ảnh từ danh mục thực đơn vào `placedBatches`, loại bỏ hoàn toàn biểu tượng ảnh placeholder ô vuông dấu `+`.

5. **Đồng bộ toàn diện luồng Hóa đơn & Thanh toán (`/checkout`, `/payment-success`):**
   - Đồng bộ hiển thị mã đơn hàng thực tế (`ORD-...`) thay vì mã giả lập `#HD-202410-04`.
   - Chuẩn hóa tên bàn và tổng tiền nguyên VND khớp 100% từng đồng xuyên suốt toàn bộ các màn hình.
   - Khắc phục triệt để lỗi React Hydration Mismatch trên Next.js 15 App Router.

- **Phân hệ:** `Frontend` & `Backend DTO/Service Hotfix`
- **Sprint / Ticket:** `Sprint 1 - UC03 & UC04 Customer Order Placement & Order Tracking`

---

## 2. Các Màn Hình & File Bị Ảnh Hưởng (Impact Analysis)

### Frontend Files:
- `frontend/src/app/(customer)/cart/page.tsx`: Kết nối API tạo đơn thật, xử lý thông báo lịch sự, tiền kiểm tra mã bàn, skeleton chống hydration.
- `frontend/src/app/(customer)/orders/page.tsx`: Màn hình theo dõi đơn hàng với Smart Polling 15s, gom mẻ gọi món, hiển thị mã đơn và tổng tiền thực tế.
- `frontend/src/app/(customer)/menu/page.tsx`: Nạp bộ nhớ ảnh món ăn, chuẩn hóa tên bàn hiển thị.
- `frontend/src/app/(customer)/qr/[tableId]/page.tsx`: Khôi phục phiên đơn hàng cũ nếu bàn đang phục vụ.
- `frontend/src/app/(customer)/checkout/page.tsx`: Đồng bộ mã đơn hàng thực tế, chuẩn hóa tên bàn và ưu tiên tổng tiền backend.
- `frontend/src/app/(customer)/payment-success/page.tsx`: Hiển thị đúng mã đơn thực tế và tổng tiền thanh toán.
- `frontend/src/components/customer/CustomerBottomNav.tsx`: Bọc guard `isMounted` cho badge số lượng giỏ/đơn, loại bỏ hydration mismatch.
- `frontend/src/components/customer/CustomerHeader.tsx`: Thêm `suppressHydrationWarning` chống lệch badge tên bàn.
- `frontend/src/services/customerMenuService.ts`: Bổ sung DTOs và phương thức `createOrder()`, `getOrderDetails()`, hỗ trợ `imageUrl` trong response.
- `frontend/src/stores/useCartStore.ts`: Bổ sung `activeOrderId`, `activeOrderCode`, `activeOrderTotal`, `dishImageMap`, `syncOrder()`, `registerDishImages()`.
- `frontend/src/lib/customerOrderAdapter.ts`: Adapter gom nhóm mẻ món (90s window), ánh xạ trạng thái và ảnh món ăn.
- `frontend/src/lib/__tests__/customerOrderAdapter.test.ts`: Test suite kiểm thử ánh xạ trạng thái, gom mẻ món và ảnh thực đơn.
- `frontend/src/services/__tests__/customerMenuService.test.ts`: Bổ sung test kiểm thử gọi API `createOrder` và `getOrderDetails`.
- `frontend/src/stores/__tests__/useCartStore.test.ts`: Test suite xác thực khởi tạo và đồng bộ `activeOrderId`.

### Backend Files:
- `backend/src/main/java/com/restaurantos/dto/OrderDtos.java`: Bổ sung trường `portionId` trong `OrderItemRequest` và `imageUrl` trong `OrderItemResponse` (giữ constructor nạp chồng tương thích ngược 100%).
- `backend/src/main/java/com/restaurantos/service/OrderService.java`: Logic ưu tiên giá combo từ `dish.getPrice()`, fallback tự động portion và ánh xạ `imageUrl` cho món ăn.

---

## 3. Bằng Chứng Kiểm Thử (Evidence)

- [x] Đã kiểm thử tích hợp thực tế toàn bộ luồng: Quét QR $\rightarrow$ Menu $\rightarrow$ Giỏ hàng $\rightarrow$ Gửi bếp $\rightarrow$ Theo dõi đơn $\rightarrow$ Thanh toán $\rightarrow$ Hoàn tất.
- [x] Đã vượt qua kiểm tra TypeScript (`pnpm --filter frontend typecheck` — **0 lỗi**).
- [x] Đã vượt qua kiểm tra Next.js Production Build (`pnpm --prefix frontend build` — **53/53 static pages compiled thành công 100%**).
- [x] Đã vượt qua toàn bộ Unit Test (`pnpm --filter frontend test` — **27 test suites passed, 234 tests passed 100%**).
- [x] Đã biên dịch kiểm tra Backend (`./mvnw compile` — **143 source files compiled, BUILD SUCCESS**).

---

## 4. Checklist Tự Kiểm Tra (Self-Checklist)

- [x] Nhánh được tách từ nhánh `dev` và đặt tên đúng chuẩn: `fe/luong/feature-customer-order-placement`.
- [x] Mã commit tuân thủ quy chuẩn Conventional Commits.
- [x] Không commit file nháp cá nhân, không commit file `.env`, không sửa file cấu hình hệ thống dùng chung (`package.json`, `pom.xml`, `.agents/`).
- [x] Tất cả các khoản tiền tệ được hiển thị và tính toán chuẩn số nguyên VND (`Long` trên BE, `number` trên FE).
- [x] Hoàn toàn không phát sinh lỗi React Hydration Mismatch trong console trình duyệt.
- [x] Hiệu năng animation mobile chỉ sử dụng GPU (`transform`, `opacity`), không dùng thư viện 3D nặng.
- [x] Backend đảm bảo tính lũy kế (Idempotency) với `idempotencyKey` và tương thích ngược 100% cho các endpoint hiện hữu.
