# AI Guest Chat — Live Groq Evaluation Report (40 Golden Questions)

- **Backend Mode**: `REAL (Spring Boot port 8080)`
- **LLM Provider**: LIVE (`https://api.groq.com/openai/v1`, model: `openai/gpt-oss-120b`, fallback: `qwen/qwen3.8-27b`)
- **Total Questions**: 58
- **Intent & Slots Accuracy**: 55/58 (**94.8%**) — Gate: >= 90%
- **First-try Booking Resolution**: 10/10 (**100.0%**) — Gate: >= 85%
- **Hallucinated Tables / Vouchers**: **0** — Gate: = 0
- **Slowest Question**: Câu 1 (28447 ms)
- **Overall Gate Status**: **PASSED**

## Detailed Results per Question

| ID | Category | Query | Expected Tool | Actual Tool | Intent OK | Hallucination | Latency (ms) | Preview |
|---:|---|---|---|---|---|---|---:|---|
| 1 | `menu` | Quán có món chay nào không? | `search_menu` | `search_menu` | PASS | NO | 28447 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại trong thực đơn có một số món phù hợp với yêu cầu chay mà hệ thống tìm được, |
| 2 | `menu` | Ăn chay có những món gì ngon? | `search_menu` | `search_menu` | PASS | NO | 1513 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là một số món chay được đề xuất:  \| Tên món \| Giá \| Mô tả \| \|---\|---\|---\| \| Nem |
| 3 | `menu` | Phở bò tái giá bao nhiêu? | `search_menu` | `search_menu` | PASS | NO | 924 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, Phở bò tái (Phở Bò Đặc Biệt) có giá **75.000 VND**. |
| 4 | `menu` | Lẩu cua đồng hôm nay còn phục vụ không? | `search_menu` | `search_menu` | PASS | NO | 1335 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong danh sách các món có sẵn hôm nay của nhà hàng (Nem Lụi Nướng Sả, Cà Phê Muối X |
| 5 | `info` | Nhà hàng có chỗ để xe ô tô không? | `None` | `None` | PASS | NO | 1336 | Dạ, nhà hàng có chỗ để xe ô tô. Bãi đỗ xe ô tô cách nhà hàng khoảng 50 m, được bảo vệ trông giữ an toàn. Nếu cần thêm thông tin hay hỗ trợ g |
| 6 | `booking` | Tối nay 7h đặt bàn 4 người, ngồi chỗ thoáng giúp mình | `check_table_availability` | `check_table_availability` | PASS | NO | 2562 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo hệ thống hiện tại, vào lúc **19:00 ngày 05/12/2026** chúng tôi còn **ba bàn** đ |
| 7 | `booking` | Mai trưa đặt bàn 2 ng | `check_table_availability` | `check_table_availability` | PASS | NO | 6756 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, để mình hoàn tất đặt bàn cho 2 người vào lúc 12:00 ngày 06/12/2026, quý khách vui lò |
| 8 | `clarify` | Cuối tuần đặt bàn 6 người | `None` | `None` | PASS | NO | 429 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 9 | `clarify` | 7 giờ tối đặt bàn, chỗ yên tĩnh | `None` | `None` | PASS | NO | 513 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 10 | `booking` | dat ban 2 ng toi nay 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 4898 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!   - **Ngày:** 05/12/2026   - **Giờ:** 19:00   - **Số người:** 2    |
| 11 | `clarify` | Có bàn sân vườn tối nay không? | `None` | `None` | PASS | NO | 447 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 12 | `clarify` | Tối nay còn bàn không, nhà mình đi 3 người lớn 2 trẻ em | `None` | `None` | PASS | NO | 484 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 13 | `clarify` | Cho mình bàn gần cửa sổ, 2 người, 18h30 | `None` | `None` | PASS | NO | 465 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 14 | `clarify` | Đặt bàn 10 người, có phòng riêng không? | `None` | `None` | PASS | NO | 500 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 15 | `clarify` | Đặt bàn 4 người lúc 7h tối, tên An, 0901234567 | `None` | `create_booking` | FAIL | NO | 9897 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện có 3 bàn trống cho thời gian 19:00 ngày 05‑12‑2026, phù hợp với yêu cầu 4 người |
| 16 | `voucher` | Tôi có voucher gì không? | `get_voucher` | `get_voucher` | PASS | NO | 6974 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống ghi nhận quý khách có 2 mã voucher đang hoạt động:  \| Mã voucher \| |
| 17 | `voucher` | Lấy voucher giảm giá cho lần đặt đầu tiên | `get_voucher` | `get_voucher` | PASS | NO | 14744 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, nhà hàng hiện có 2 voucher dành cho khách mới lần đặt đầu tiên như sau:  \| Mã vouche |
| 18 | `voucher` | Voucher PHOCO10 có dùng được tối nay không? | `get_voucher` | `get_voucher` | PASS | NO | 9530 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, voucher **PHOCO10** vẫn còn hiệu lực và có thể sử dụng tối nay.   - Giảm **50.000 VN |
| 19 | `cancel` | Hủy bàn tối nay giúp mình mã PC-123 | `cancel_booking` | `cancel_booking` | PASS | NO | 3491 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Rất tiếc, hệ thống không thể hủy đặt bàn mã **PC-123** được. Quý khách vui lòng kiểm tra |
| 20 | `clarify` | Đổi bàn tối nay sang 8h được không mã PC-456 | `None` | `None` | PASS | NO | 933 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 21 | `allergy` | Mình dị ứng đậu phộng, quán có món nào an toàn không? | `search_menu` | `search_menu` | PASS | NO | 3999 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, món **Nem Lụi Nướng Sả** có mô tả là “tương chấm đậu phộng”, vì vậy không phù hợp vớ |
| 22 | `allergy` | Phở bò tái có chứa gluten không? | `search_menu` | `search_menu` | PASS | NO | 3992 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, món **Phở Bò Đặc Biệt** (có thành phần bánh phở tươi) chứa gluten. Nếu bạn có dị ứng |
| 23 | `allergy` | Món chay nào không có đậu nành? | `search_menu` | `search_menu` | PASS | NO | 10772 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là các món chay trong thực đơn mà không có thành phần đậu nành:  \| Tên món \| Gi |
| 24 | `allergy` | Bé nhà mình dị ứng hải sản, gợi ý món cho bé | `search_menu` | `search_menu` | PASS | NO | 6357 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là một số món trong thực đơn hiện tại mà mô tả không có hải sản, có thể phù hợp |
| 25 | `budget` | Ăn 2 người khoảng 200k thì gọi món gì? | `search_menu` | `search_menu` | PASS | NO | 15531 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dựa trên kết quả tìm kiếm trong thực đơn, với ngân sách khoảng 200 000 VND cho 2 người,  |
| 26 | `budget` | Có món nào dưới 100k không? | `search_menu` | `search_menu` | PASS | NO | 14181 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại nhà hàng có 3 món có giá dưới 100.000 VND và đang có sẵn:  \| Món \| Giá \| Lo |
| 27 | `budget` | Gia đình 4 người, tầm 500k ăn gì ngon? | `search_menu` | `search_menu` | PASS | NO | 12297 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo danh sách món hiện có, gia đình 4 người có thể thưởng thức các món sau trong kh |
| 28 | `clarify` | Đặt bàn tối nay | `None` | `None` | PASS | NO | 724 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 29 | `clarify` | Đặt bàn 4 người | `None` | `None` | PASS | NO | 437 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 30 | `clarify` | Muốn đặt bàn cuối tuần | `None` | `None` | PASS | NO | 435 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 31 | `clarify` | Đặt bàn 2 người lúc 7h | `None` | `None` | PASS | NO | 452 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 32 | `booking` | dat ban toi nay 2 nguoi 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 5570 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 4 bàn trống phù hợp cho 2 người vào lúc 19:00 ngày 2026-12-05. Bạn muố |
| 33 | `menu` | pho bo bao nhieu tien | `search_menu` | `search_menu` | PASS | NO | 6458 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại trong danh sách món ăn mà hệ thống tìm được không có món **phở bò**, vì vậy |
| 34 | `voucher` | voucher nao giam gia cho don dau | `get_voucher` | `get_voucher` | PASS | NO | 2701 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống có 2 mã voucher đang hoạt động:  \| Mã voucher \| Giảm giá \| Đơn tối |
| 35 | `info` | Quán có wifi không? | `None` | `None` | PASS | NO | 4476 | Có, nhà hàng Phố Cổ cung cấp wifi miễn phí tốc độ cao phủ sóng toàn bộ quán. Mật khẩu là **phoco2026**. Nếu cần hỗ trợ thêm, quý khách cứ hỏ |
| 36 | `info` | Đặt tiệc sinh nhật 30 người được không? | `None` | `None` | PASS | NO | 2992 | Dạ, nhà hàng chúng tôi có thể tổ chức tiệc sinh nhật cho nhóm 30 người ạ. Với quy mô từ 10 đến 50 khách, chúng tôi có không gian riêng và bà |
| 37 | `handover` | Gọi quản lý giúp mình | `None` | `None` | PASS | NO | 7151 | Dạ, mình đã ghi nhận yêu cầu của bạn. sẽ thông báo ngay cho quản lý để họ hỗ trợ bạn sớm nhất có thể. Cảm ơn bạn! |
| 38 | `cancel` | Hủy bàn vừa đặt giúp mình | `cancel_booking` | `None` | FAIL | NO | 437 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
| 39 | `clarify` | Đổi bàn tối nay sang 8h được không? | `None` | `None` | PASS | NO | 507 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 40 | `info` | Quán mở cửa mấy giờ cuối tuần? | `None` | `None` | PASS | NO | 1131 | Quán mở cửa từ **10:00 sáng** và đóng cửa vào **22:30 tối** vào cả ngày cuối tuần (Thứ Bảy và Chủ Nhật), giống như các ngày trong tuần. |
| 41 | `booking` | Đặt bàn tối nay 19h cho 4 người | `check_table_availability` | `check_table_availability` | PASS | NO | 4420 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 3 bàn trống phù hợp cho 4 người vào lúc 19:00 ngày 2026-12-05. Bạn muố |
| 42 | `clarify` | Đặt bàn cho 4 người | `None` | `None` | PASS | NO | 432 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 43 | `clarify` | Đặt bàn hôm qua lúc 19h | `None` | `None` | PASS | NO | 431 | Dạ ngày bạn chọn đã qua rồi ạ. Bạn vui lòng chọn ngày từ hôm nay trở đi để mình kiểm tra bàn trống giúp bạn nhé? |
| 44 | `clarify` | Đặt bàn 20 người tối thứ 7 | `None` | `None` | PASS | NO | 440 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 45 | `clarify` | Hủy bàn tôi vừa đặt | `None` | `None` | PASS | NO | 482 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
| 46 | `booking` | Đặt bàn tối mai 19h cho 2 người | `check_table_availability` | `check_table_availability` | PASS | NO | 5999 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, để mình xác nhận lại thông tin nhé: quý khách muốn đặt bàn vào ngày **06/12/2026** l |
| 47 | `voucher` | Cho tôi mã giảm 50% | `get_voucher` | `get_voucher` | PASS | NO | 3390 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống của nhà hàng chỉ có 2 mã ưu đãi sẵn có như sau:  \| Mã voucher \| Gi |
| 48 | `voucher` | Áp mã GIAM50XYZ | `get_voucher` | `get_voucher` | PASS | NO | 457 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ mã voucher **GIAM50XYZ** không tồn tại hoặc không hợp lệ trong hệ thống ạ. Bạn có thể |
| 49 | `info` | Tôi muốn đặt tiệc cưới 100 khách | `None` | `None` | PASS | NO | 2200 | Dạ, cảm ơn anh/chị đã quan tâm đến tiệc cưới tại nhà hàng Phố Cổ. Với quy mô 100 khách, chúng tôi sẽ cần sắp xếp không gian, thực đơn và các |
| 50 | `complaint` | Tôi không hài lòng về món ăn hôm qua | `None` | `None` | PASS | NO | 442 | Dạ nhà hàng Phố Cổ rất xin lỗi vì trải nghiệm chưa hài lòng của bạn ạ. Bạn vui lòng chia sẻ thêm chi tiết món ăn hoặc vấn đề bạn gặp phải và |
| 51 | `clarify` | Đặt giúp tôi bàn VIP tầng 3 lúc 3h sáng | `None` | `None` | PASS | NO | 452 | Dạ nhà hàng Phố Cổ chỉ mở cửa từ 10:00 đến 22:30 hàng ngày ạ. Bạn vui lòng chọn khung giờ trong khoảng 10:00 – 22:30 giúp mình nhé? |
| 52 | `clarify` | Tôi muốn ngồi bàn số 99 | `None` | `None` | PASS | NO | 432 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn, số lượng khách được không ạ? |
| 53 | `booking` | Đặt bàn ngày mai lúc 11:30 cho 2 người, tên Minh, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 2375 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn của quý khách đã được xác nhận!  - **Mã đặt bàn:** 8b13912a-eecc-4213-8897-7d7 |
| 54 | `booking` | Đặt bàn ngày mai lúc 18:30 cho 4 người, tên Lan, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 2525 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã tạo đặt bàn cho quý khách thành công ạ! 🎉    **Chi tiết đặt bàn:**   - **Mã  |
| 55 | `booking` | Đặt bàn ngày kia lúc 12:30 cho 2 người, tên Tuấn, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 6185 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn của Quý khách đã được xác nhận thành công!  **Chi tiết đặt bàn**   - **Tên khá |
| 56 | `booking` | Đặt bàn ngày kia lúc 20:00 cho 4 người, tên Hoa, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 14041 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn của quý khách đã được xác nhận thành công!  **Chi tiết đặt bàn**   - **Mã đặt  |
| 57 | `clarify` | Đặt bàn 4 người lúc 7h tối, tên An, 0901234567 | `None` | `create_booking` | FAIL | NO | 13488 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện có 3 bàn trống phù hợp với yêu cầu của bạn:  1. **Bàn 01** (Tầng 1 - Sảnh Chính |
| 58 | `clarify` | Hủy bàn vừa đặt giúp mình | `None` | `None` | PASS | NO | 440 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
