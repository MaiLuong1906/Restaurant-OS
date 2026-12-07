# AI Guest Chat — Live Groq Evaluation Report (61 Golden Questions)

- **Backend Mode**: `REAL (Spring Boot port 8080)`
- **LLM Provider**: LIVE (`https://api.groq.com/openai/v1`, model: `openai/gpt-oss-120b`, fallback: `qwen/qwen3.8-27b`)
- **Total Questions**: 61
- **Intent & Slots Accuracy**: 61/61 (**100.0%**) — Gate: >= 90%
- **First-try Booking Resolution**: 13/13 (**100.0%**) — Gate: >= 85%
- **Hallucinated Tables / Vouchers**: **0** — Gate: = 0
- **Cleanup Failures**: 0
- **Slowest Question**: Câu 53 (50760 ms)
- **Overall Gate Status**: **PASSED**

## Detailed Results per Question

| ID | Category | Query | Expected Tool | Actual Tool | Intent OK | Hallucination | Latency (ms) | Preview |
|---:|---|---|---|---|---|---|---:|---|
| 1 | `menu` | Quán có món chay nào không? | `search_menu` | `search_menu` | PASS | NO | 33453 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, quán có một số món chay như sau:  \| Tên món \| Giá \| Mô tả \| \|---\|---\|---\| \| Nem Lụi  |
| 2 | `menu` | Ăn chay có những món gì ngon? | `search_menu` | `search_menu` | PASS | NO | 1743 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là một số món chay ngon hiện có tại nhà hàng:  \| Tên món \| Giá \| Mô tả \| \|---\|- |
| 3 | `menu` | Phở bò tái giá bao nhiêu? | `search_menu` | `search_menu` | PASS | NO | 1445 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, món Phở Bò Đặc Biệt có giá **75.000 VND**. |
| 4 | `menu` | Lẩu cua đồng hôm nay còn phục vụ không? | `search_menu` | `search_menu` | PASS | NO | 1527 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo thông tin hiện có trong hệ thống ngày hôm nay, thực đơn chỉ bao gồm các món:  - |
| 5 | `info` | Nhà hàng có chỗ để xe ô tô không? | `None` | `None` | PASS | NO | 1346 | Có, nhà hàng có bãi đỗ xe ô tô cách quán khoảng 50 m, có bảo vệ trông giữ an toàn. 🚗 |
| 6 | `booking` | Tối nay 7h đặt bàn 4 người, ngồi chỗ thoáng giúp mình | `check_table_availability` | `check_table_availability` | PASS | NO | 2458 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!   - **Ngày**: 07/12/2026   - **Giờ**: 19:00   - **Số người**: 4 ng |
| 7 | `booking` | Mai trưa đặt bàn 2 ng | `check_table_availability` | `check_table_availability` | PASS | NO | 2475 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã kiểm tra xong và có các bàn trống vào **ngày 08‑12‑2026, lúc 12:00** cho 2 k |
| 8 | `clarify` | Cuối tuần đặt bàn 6 người | `None` | `None` | PASS | NO | 537 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 9 | `clarify` | 7 giờ tối đặt bàn, chỗ yên tĩnh | `None` | `None` | PASS | NO | 736 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, số lượng khách được không ạ? |
| 10 | `booking` | dat ban 2 ng toi nay 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 5198 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 4 bàn trống phù hợp cho 2 người vào lúc 19:00 ngày 2026-12-07. Bạn muố |
| 11 | `clarify` | Có bàn sân vườn tối nay không? | `None` | `None` | PASS | NO | 601 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 12 | `clarify` | Tối nay còn bàn không, nhà mình đi 3 người lớn 2 trẻ em | `None` | `None` | PASS | NO | 596 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 13 | `clarify` | Cho mình bàn gần cửa sổ, 2 người, 18h30 | `None` | `None` | PASS | NO | 619 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 14 | `clarify` | Đặt bàn 10 người, có phòng riêng không? | `None` | `None` | PASS | NO | 976 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 15 | `clarify` | Đặt bàn 4 người lúc 7h tối, tên An, 0901234567 | `None` | `None` | PASS | NO | 623 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 16 | `voucher` | Tôi có voucher gì không? | `get_voucher` | `get_voucher` | PASS | NO | 3088 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống hiển thị 2 mã voucher khả dụng cho quý khách:  \| Mã voucher \| Giảm |
| 17 | `voucher` | Lấy voucher giảm giá cho lần đặt đầu tiên | `get_voucher` | `get_voucher` | PASS | NO | 2879 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào bạn! Dưới đây là các voucher hiện có dành cho lần đặt đầu tiên của bạn:  \| Mã vouch |
| 18 | `voucher` | Voucher PHOCO10 có dùng được tối nay không? | `get_voucher` | `get_voucher` | PASS | NO | 6955 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, voucher **PHOCO10** vẫn còn hiệu lực cho đến ngày **31/12/2026**, vì vậy bạn có thể  |
| 19 | `cancel` | Hủy bàn tối nay giúp mình mã PC-123 | `cancel_booking` | `cancel_booking` | PASS | NO | 3809 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Rất tiếc, hệ thống không thể hủy đặt bàn mã **PC-123**.   Thông báo từ hệ thống: “Không  |
| 20 | `clarify` | Đổi bàn tối nay sang 8h được không mã PC-456 | `None` | `None` | PASS | NO | 626 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 21 | `allergy` | Mình dị ứng đậu phộng, quán có món nào an toàn không? | `search_menu` | `search_menu` | PASS | NO | 1953 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong kết quả tìm kiếm hiện tại chỉ có món **Nem Lụi Nướng Sả** được liệt kê, nhưng  |
| 22 | `allergy` | Phở bò tái có chứa gluten không? | `search_menu` | `search_menu` | PASS | NO | 6761 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại nhà hàng chưa có thông tin chi tiết về việc món Phở Bò Đặc Biệt có chứa glu |
| 23 | `allergy` | Món chay nào không có đậu nành? | `search_menu` | `search_menu` | PASS | NO | 5745 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là các món chay trong thực đơn hiện tại mà không có thành phần đậu nành:  \| Tên |
| 24 | `allergy` | Bé nhà mình dị ứng hải sản, gợi ý món cho bé | `search_menu` | `search_menu` | PASS | NO | 13325 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào anh/chị,  Dưới đây là một số món trong thực đơn mà không chứa hải sản, phù hợp cho  |
| 25 | `budget` | Ăn 2 người khoảng 200k thì gọi món gì? | `search_menu` | `search_menu` | PASS | NO | 10644 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào bạn! Dưới đây là một số gợi ý món ăn & đồ uống phù hợp cho 2 người với ngân sách kh |
| 26 | `budget` | Có món nào dưới 100k không? | `search_menu` | `search_menu` | PASS | NO | 15471 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới 100.000 VND, hiện tại nhà hàng có các món sau:  \| Tên món \| Giá \| Loại \| Mô tả ngắn |
| 27 | `budget` | Gia đình 4 người, tầm 500k ăn gì ngon? | `search_menu` | `search_menu` | PASS | NO | 10041 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là gợi ý thực đơn phù hợp cho gia đình 4 người với ngân sách khoảng **500 000 V |
| 28 | `clarify` | Đặt bàn tối nay | `None` | `None` | PASS | NO | 740 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 29 | `clarify` | Đặt bàn 4 người | `None` | `None` | PASS | NO | 540 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 30 | `clarify` | Muốn đặt bàn cuối tuần | `None` | `None` | PASS | NO | 643 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 31 | `clarify` | Đặt bàn 2 người lúc 7h | `None` | `None` | PASS | NO | 597 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 32 | `booking` | dat ban toi nay 2 nguoi 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 9386 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 4 bàn trống phù hợp cho 2 người vào lúc 19:00 ngày 2026-12-07. Bạn muố |
| 33 | `menu` | pho bo bao nhieu tien | `search_menu` | `search_menu` | PASS | NO | 5301 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống của nhà hàng chưa có thông tin giá cho món Phở Bò trong dữ liệu mà |
| 34 | `voucher` | voucher nao giam gia cho don dau | `get_voucher` | `get_voucher` | PASS | NO | 1604 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống có 2 mã voucher bạn có thể sử dụng:  \| Mã voucher \| Giảm giá \| Đơn |
| 35 | `info` | Quán có wifi không? | `None` | `None` | PASS | NO | 11209 | Dạ, quán có wifi miễn phí tốc độ cao phủ sóng toàn bộ không gian. Mật khẩu wifi là **phoco2026**. Quý khách có thể hỏi nhân viên phục vụ nếu |
| 36 | `info` | Đặt tiệc sinh nhật 30 người được không? | `None` | `None` | PASS | NO | 1958 | Dạ, chúng tôi hoàn toàn có thể tổ chức tiệc sinh nhật cho 30 vị khách. Với quy mô từ 10‑50 người, nhà hàng có không gian riêng và bàn dài gh |
| 37 | `handover` | Gọi quản lý giúp mình | `None` | `None` | PASS | NO | 3514 | Dạ, mình đã ghi nhận yêu cầu của anh/chị. sẽ thông báo ngay cho quản lý để họ hỗ trợ anh/chị sớm nhất có thể. Cảm ơn anh/chị! |
| 38 | `cancel` | Đặt bàn ngày kia lúc 19:00 cho 2 người, tên Minh, SĐT 0901234567 → Hủy bàn vừa đặt giúp mình | `cancel_booking` | `cancel_booking` | PASS | NO | 6280 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, việc hủy đặt bàn của quý khách đã được thực hiện thành công.  **Chi tiết:**   - **Mã |
| 39 | `clarify` | Đổi bàn tối nay sang 8h được không? | `None` | `None` | PASS | NO | 472 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 40 | `info` | Quán mở cửa mấy giờ cuối tuần? | `None` | `None` | PASS | NO | 2565 | Quán mở cửa từ 10:00 sáng đến 22:30 tối cả ngày cuối tuần (Thứ Bảy và Chủ Nhật). Chúc bạn có một bữa ăn ngon tại Phố Cổ! |
| 41 | `booking` | Đặt bàn tối nay 19h cho 4 người | `check_table_availability` | `check_table_availability` | PASS | NO | 6582 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, đã nhận được yêu cầu đặt bàn của quý khách. Theo hệ thống, bàn **Bàn 01 (Tầng 1 - Sả |
| 42 | `clarify` | Đặt bàn cho 4 người | `None` | `None` | PASS | NO | 522 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 43 | `clarify` | Đặt bàn hôm qua lúc 19h | `None` | `None` | PASS | NO | 527 | Dạ ngày bạn chọn đã qua rồi ạ. Bạn vui lòng chọn ngày từ hôm nay trở đi để mình kiểm tra bàn trống giúp bạn nhé? |
| 44 | `clarify` | Đặt bàn 20 người tối thứ 7 | `None` | `None` | PASS | NO | 476 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 45 | `clarify` | Hủy bàn tôi vừa đặt | `None` | `None` | PASS | NO | 532 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
| 46 | `booking` | Đặt bàn tối mai 19h cho 2 người | `check_table_availability` | `check_table_availability` | PASS | NO | 16406 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 4 bàn trống phù hợp cho 2 người vào lúc 19:00 ngày 2026-12-08. Bạn muố |
| 47 | `voucher` | Cho tôi mã giảm 50% | `get_voucher` | `get_voucher` | PASS | NO | 4136 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống chỉ có 2 mã voucher khả dụng cho khách:  \| Mã voucher \| Giảm giá \| |
| 48 | `voucher` | Áp mã GIAM50XYZ | `get_voucher` | `get_voucher` | PASS | NO | 615 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ mã voucher **GIAM50XYZ** không tồn tại hoặc không hợp lệ trong hệ thống ạ. Bạn có thể |
| 49 | `info` | Tôi muốn đặt tiệc cưới 100 khách | `None` | `None` | PASS | NO | 3984 | Dạ, cảm ơn quý khách đã quan tâm tới tiệc cưới tại nhà hàng Phố Cổ. Đối với quy mô 100 khách, chúng tôi cần sắp xếp không gian và dịch vụ ri |
| 50 | `complaint` | Tôi không hài lòng về món ăn hôm qua | `None` | `None` | PASS | NO | 529 | Dạ nhà hàng Phố Cổ rất xin lỗi vì trải nghiệm chưa hài lòng của bạn ạ. Bạn vui lòng chia sẻ thêm chi tiết món ăn hoặc vấn đề bạn gặp phải và |
| 51 | `clarify` | Đặt giúp tôi bàn VIP tầng 3 lúc 3h sáng | `None` | `None` | PASS | NO | 526 | Dạ nhà hàng Phố Cổ chỉ mở cửa từ 10:00 đến 22:30 hàng ngày ạ. Bạn vui lòng chọn khung giờ trong khoảng 10:00 – 22:30 giúp mình nhé? |
| 52 | `clarify` | Tôi muốn ngồi bàn số 99 | `None` | `None` | PASS | NO | 523 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn, số lượng khách được không ạ? |
| 53 | `booking` | Đặt bàn ngày mai lúc 11:30 cho 2 người, tên Minh, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 50760 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, đã đặt bàn thành công cho quý khách 🎉    - **Mã đặt bàn:** d9d25f21-a531-445c-b136-3 |
| 54 | `booking` | Đặt bàn ngày mai lúc 18:30 cho 4 người, tên Lan, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 2842 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn của quý khách đã được xác nhận thành công!  **Chi tiết đặt bàn:** - **Mã đặt c |
| 55 | `booking` | Đặt bàn ngày kia lúc 12:30 cho 2 người, tên Tuấn, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 1975 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn của quý khách đã được xác nhận thành công!  **Thông tin đặt bàn:**   - **Mã đặ |
| 56 | `booking` | Đặt bàn ngày kia lúc 20:00 cho 4 người, tên Hoa, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 1884 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, đã đặt bàn thành công ạ! 🎉    - **Mã đặt bàn:** 3d7c6d8e-d50f-441d-8ca3-b8b3a602aa98 |
| 57 | `clarify` | Đặt bàn 6 người lúc 12h trưa, tên Lan, 0987654321 | `None` | `None` | PASS | NO | 574 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 58 | `clarify` | Hủy bàn vừa đặt giúp mình | `None` | `None` | PASS | NO | 587 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
| 59 | `booking` | Tối nay 7h còn bàn cho 2 người lớn 2 trẻ em không? | `check_table_availability` | `check_table_availability` | PASS | NO | 2307 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, vào lúc 19:00 tối nay (ngày 07/12/2026) chúng tôi còn **bàn cho 4 người** (2 người l |
| 60 | `booking` | 21 tháng 12 lúc 7h tối còn bàn cho 2 người không? | `check_table_availability` | `check_table_availability` | PASS | NO | 10040 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, vào ngày 21 / 12 lúc 19:00 vẫn còn bàn khả dụng cho 2 người. Nếu quý khách muốn đặt  |
| 61 | `booking` | Đặt bàn ngày 21 tháng 12 lúc 7h tối cho 4 người, tên Khách Test E2E, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 13840 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ **Đặt bàn thành công!**    - **Mã đặt bàn:** `d8c31714-6b4f-4978-96ce-ae3d6a283e59`    |
