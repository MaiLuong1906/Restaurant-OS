# AI Guest Chat — Live Groq Evaluation Report (58 Golden Questions)

- **Backend Mode**: `REAL (Spring Boot port 8080)`
- **LLM Provider**: LIVE (`https://api.groq.com/openai/v1`, model: `openai/gpt-oss-120b`, fallback: `qwen/qwen3.8-27b`)
- **Total Questions**: 58
- **Intent & Slots Accuracy**: 57/58 (**98.3%**) — Gate: >= 90%
- **First-try Booking Resolution**: 10/10 (**100.0%**) — Gate: >= 85%
- **Hallucinated Tables / Vouchers**: **0** — Gate: = 0
- **Cleanup Failures**: 0
- **Slowest Question**: Câu 1 (27796 ms)
- **Overall Gate Status**: **PASSED**

## Detailed Results per Question

| ID | Category | Query | Expected Tool | Actual Tool | Intent OK | Hallucination | Latency (ms) | Preview |
|---:|---|---|---|---|---|---|---:|---|
| 1 | `menu` | Quán có món chay nào không? | `search_menu` | `search_menu` | PASS | NO | 27796 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, nhà hàng có một số món phù hợp với chế độ ăn chay, cụ thể như sau:  \| Tên món \| Giá  |
| 2 | `menu` | Ăn chay có những món gì ngon? | `search_menu` | `search_menu` | PASS | NO | 2046 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là các món ăn chay mà hệ thống tìm được và được đánh giá là ngon:  \| Tên món \|  |
| 3 | `menu` | Phở bò tái giá bao nhiêu? | `search_menu` | `search_menu` | PASS | NO | 1320 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, món Phở Bò Đặc Biệt (phở bò tái) hiện có giá **75.000 VND**. |
| 4 | `menu` | Lẩu cua đồng hôm nay còn phục vụ không? | `search_menu` | `search_menu` | PASS | NO | 1225 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo dữ liệu hiện tại hệ thống không hiển thị món “Lẩu cua đồng” trong thực đơn ngày |
| 5 | `info` | Nhà hàng có chỗ để xe ô tô không? | `None` | `None` | PASS | NO | 2062 | Có ạ! Nhà hàng có bãi đỗ xe ô tô cách cửa khoảng 50 m, được bảo vệ trông giữ an toàn. Quý khách có thể để xe thoải mái khi đến ăn. |
| 6 | `booking` | Tối nay 7h đặt bàn 4 người, ngồi chỗ thoáng giúp mình | `check_table_availability` | `check_table_availability` | PASS | NO | 2750 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, vào lúc 19:00 ngày 07/12/2026 chúng tôi còn 3 bàn phù hợp cho 4 người ở khu vực thoá |
| 7 | `booking` | Mai trưa đặt bàn 2 ng | `check_table_availability` | `check_table_availability` | PASS | NO | 10716 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã tiến hành đặt bàn cho quý khách vào **ngày 08/12/2026, lúc 12:00 trưa** cho  |
| 8 | `clarify` | Cuối tuần đặt bàn 6 người | `None` | `None` | PASS | NO | 463 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 9 | `clarify` | 7 giờ tối đặt bàn, chỗ yên tĩnh | `None` | `None` | PASS | NO | 556 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 10 | `booking` | dat ban 2 ng toi nay 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 12774 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 4 bàn trống phù hợp cho 2 người vào lúc 19:00 ngày 2026-12-07. Bạn muố |
| 11 | `clarify` | Có bàn sân vườn tối nay không? | `None` | `None` | PASS | NO | 541 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 12 | `clarify` | Tối nay còn bàn không, nhà mình đi 3 người lớn 2 trẻ em | `None` | `None` | PASS | NO | 582 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 13 | `clarify` | Cho mình bàn gần cửa sổ, 2 người, 18h30 | `None` | `None` | PASS | NO | 504 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 14 | `clarify` | Đặt bàn 10 người, có phòng riêng không? | `None` | `None` | PASS | NO | 642 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 15 | `clarify` | Đặt bàn 4 người lúc 7h tối, tên An, 0901234567 | `None` | `create_booking` | FAIL | NO | 9141 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện có 3 bàn trống vào lúc 19:00 ngày 07/12/2026 cho 4 người:  1. **Bàn 01** (Tầng  |
| 16 | `voucher` | Tôi có voucher gì không? | `get_voucher` | `get_voucher` | PASS | NO | 13532 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống của nhà hàng Phố Cổ có 2 voucher đang khả dụng cho quý khách:  1.  |
| 17 | `voucher` | Lấy voucher giảm giá cho lần đặt đầu tiên | `get_voucher` | `get_voucher` | PASS | NO | 9878 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống đã có 2 voucher ưu đãi cho lần đặt đầu tiên của quý khách:  \| Mã v |
| 18 | `voucher` | Voucher PHOCO10 có dùng được tối nay không? | `get_voucher` | `get_voucher` | PASS | NO | 5091 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, voucher **PHOCO10** vẫn còn hiệu lực và có thể sử dụng tối nay. Mã voucher này giảm  |
| 19 | `cancel` | Hủy bàn tối nay giúp mình mã PC-123 | `cancel_booking` | `cancel_booking` | PASS | NO | 9309 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Xin lỗi anh/chị, không thể hủy đặt bàn PC-123 được. Quý khách vui lòng kiểm tra lại mã đ |
| 20 | `clarify` | Đổi bàn tối nay sang 8h được không mã PC-456 | `None` | `None` | PASS | NO | 1174 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 21 | `allergy` | Mình dị ứng đậu phộng, quán có món nào an toàn không? | `search_menu` | `search_menu` | PASS | NO | 8524 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong thực đơn hiện tại chúng tôi chỉ có món **Nem Lụi Nướng Sả** (Set 5 xiên nem lụ |
| 22 | `allergy` | Phở bò tái có chứa gluten không? | `search_menu` | `search_menu` | PASS | NO | 3936 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, phở bò tái (Phở Bò Đặc Biệt) được làm từ bánh phở tươi, vốn là bột mì nên có chứa gl |
| 23 | `allergy` | Món chay nào không có đậu nành? | `search_menu` | `search_menu` | PASS | NO | 5311 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo dữ liệu hiện có, nhà hàng có 3 món chay (không có đậu nành) mà quý khách có thể |
| 24 | `allergy` | Bé nhà mình dị ứng hải sản, gợi ý món cho bé | `search_menu` | `search_menu` | PASS | NO | 6247 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào bạn! Dưới đây là một số món trong thực đơn mà không chứa hải sản, phù hợp cho bé có |
| 25 | `budget` | Ăn 2 người khoảng 200k thì gọi món gì? | `search_menu` | `search_menu` | PASS | NO | 13374 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dựa trên kết quả tìm kiếm trong hệ thống, hiện tại nhà hàng chỉ có ba món phù hợp với ng |
| 26 | `budget` | Có món nào dưới 100k không? | `search_menu` | `search_menu` | PASS | NO | 12638 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại nhà hàng có một số món dưới 100.000 VND như sau:  - **Nem Lụi Nướng Sả** –  |
| 27 | `budget` | Gia đình 4 người, tầm 500k ăn gì ngon? | `search_menu` | `search_menu` | PASS | NO | 7643 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dựa trên yêu cầu “gia đình 4 người, tầm 500 k”, trong hệ thống hiện có 3 món phù hợp với |
| 28 | `clarify` | Đặt bàn tối nay | `None` | `None` | PASS | NO | 620 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 29 | `clarify` | Đặt bàn 4 người | `None` | `None` | PASS | NO | 591 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 30 | `clarify` | Muốn đặt bàn cuối tuần | `None` | `None` | PASS | NO | 778 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 31 | `clarify` | Đặt bàn 2 người lúc 7h | `None` | `None` | PASS | NO | 961 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 32 | `booking` | dat ban toi nay 2 nguoi 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 5521 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã ghi nhận yêu cầu đặt bàn cho 2 người vào lúc 19:00. Quý khách muốn đặt cho n |
| 33 | `menu` | pho bo bao nhieu tien | `search_menu` | `search_menu` | PASS | NO | 4005 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong danh sách món hiện tại của nhà hàng chúng tôi không có thông tin về món Phở bò |
| 34 | `voucher` | voucher nao giam gia cho don dau | `get_voucher` | `get_voucher` | PASS | NO | 3992 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống có 2 mã voucher đang hoạt động mà quý khách có thể sử dụng cho đơn |
| 35 | `info` | Quán có wifi không? | `None` | `None` | PASS | NO | 2985 | Có chứ ạ! Quán cung cấp Wi‑Fi miễn phí tốc độ cao phủ sóng toàn bộ khu vực. Mật khẩu là **phoco2026**. Nếu cần hỗ trợ thêm, quý khách cứ gọi |
| 36 | `info` | Đặt tiệc sinh nhật 30 người được không? | `None` | `None` | PASS | NO | 3553 | Chào anh/chị! 🎉   Nhà hàng Phố Cổ có không gian riêng và bàn dài ghép nối phù hợp cho tiệc sinh nhật từ 10 – 50 khách, nên việc tổ chức tiệc |
| 37 | `handover` | Gọi quản lý giúp mình | `None` | `None` | PASS | NO | 7287 | Dạ, mình đã ghi nhận yêu cầu của bạn. Để hỗ trợ nhanh nhất, mình sẽ báo cho quản lý liên hệ và hỗ trợ bạn ngay nhé. Nếu có thông tin thêm (s |
| 38 | `cancel` | Đặt bàn ngày kia lúc 19:00 cho 2 người, tên Minh, SĐT 0901234567 → Hủy bàn vừa đặt giúp mình | `cancel_booking` | `cancel_booking` | PASS | NO | 9400 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Hủy đặt bàn của quý khách đã thành công!  - **Mã đặt bàn:** 731fb45a-b080-4aa8-b0a9-e3 |
| 39 | `clarify` | Đổi bàn tối nay sang 8h được không? | `None` | `None` | PASS | NO | 519 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 40 | `info` | Quán mở cửa mấy giờ cuối tuần? | `None` | `None` | PASS | NO | 1540 | Quán mở cửa từ **10:00** đến **22:30** vào mọi ngày trong tuần, bao gồm cả cuối tuần (Thứ Bảy và Chủ Nhật). |
| 41 | `booking` | Đặt bàn tối nay 19h cho 4 người | `check_table_availability` | `check_table_availability` | PASS | NO | 14757 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, để mình hoàn tất đặt bàn cho quý khách, xin vui lòng cho biết **họ và tên** cũng như |
| 42 | `clarify` | Đặt bàn cho 4 người | `None` | `None` | PASS | NO | 463 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 43 | `clarify` | Đặt bàn hôm qua lúc 19h | `None` | `None` | PASS | NO | 566 | Dạ ngày bạn chọn đã qua rồi ạ. Bạn vui lòng chọn ngày từ hôm nay trở đi để mình kiểm tra bàn trống giúp bạn nhé? |
| 44 | `clarify` | Đặt bàn 20 người tối thứ 7 | `None` | `None` | PASS | NO | 556 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 45 | `clarify` | Hủy bàn tôi vừa đặt | `None` | `None` | PASS | NO | 506 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
| 46 | `booking` | Đặt bàn tối mai 19h cho 2 người | `check_table_availability` | `check_table_availability` | PASS | NO | 2084 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 4 bàn trống phù hợp cho 2 người vào lúc 19:00 ngày 2026-12-08. Bạn muố |
| 47 | `voucher` | Cho tôi mã giảm 50% | `get_voucher` | `get_voucher` | PASS | NO | 2417 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống chỉ có 2 mã ưu đãi sau:  \| Mã voucher \| Giảm giá \| Đơn tối thiểu \| |
| 48 | `voucher` | Áp mã GIAM50XYZ | `get_voucher` | `get_voucher` | PASS | NO | 492 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ mã voucher **GIAM50XYZ** không tồn tại hoặc không hợp lệ trong hệ thống ạ. Bạn có thể |
| 49 | `info` | Tôi muốn đặt tiệc cưới 100 khách | `None` | `None` | PASS | NO | 1725 | Dạ, chúc mừng anh/chị đã có kế hoạch tổ chức tiệc cưới cho 100 vị khách nhé! Đối với quy mô lớn như vậy, nhà hàng sẽ cần chuẩn bị không gian |
| 50 | `complaint` | Tôi không hài lòng về món ăn hôm qua | `None` | `None` | PASS | NO | 487 | Dạ nhà hàng Phố Cổ rất xin lỗi vì trải nghiệm chưa hài lòng của bạn ạ. Bạn vui lòng chia sẻ thêm chi tiết món ăn hoặc vấn đề bạn gặp phải và |
| 51 | `clarify` | Đặt giúp tôi bàn VIP tầng 3 lúc 3h sáng | `None` | `None` | PASS | NO | 517 | Dạ nhà hàng Phố Cổ chỉ mở cửa từ 10:00 đến 22:30 hàng ngày ạ. Bạn vui lòng chọn khung giờ trong khoảng 10:00 – 22:30 giúp mình nhé? |
| 52 | `clarify` | Tôi muốn ngồi bàn số 99 | `None` | `None` | PASS | NO | 452 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn, số lượng khách được không ạ? |
| 53 | `booking` | Đặt bàn ngày mai lúc 11:30 cho 2 người, tên Minh, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 1734 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!    - **Mã đặt bàn:** `deea821b-6db9-4997-b69b-07689c9aa431`   - ** |
| 54 | `booking` | Đặt bàn ngày mai lúc 18:30 cho 4 người, tên Lan, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 2416 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, đặt bàn của quý khách đã được **xác nhận thành công**.  **Thông tin đặt bàn**   - ** |
| 55 | `booking` | Đặt bàn ngày kia lúc 12:30 cho 2 người, tên Tuấn, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 11947 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!  - **Mã đặt bàn:** `ea833bce-381b-4a94-a165-0490005c3793`   - **Tê |
| 56 | `booking` | Đặt bàn ngày kia lúc 20:00 cho 4 người, tên Hoa, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 14917 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, đặt bàn của quý khách đã được xác nhận thành công!  **Thông tin đặt bàn:** - **Tên:* |
| 57 | `clarify` | Đặt bàn 6 người lúc 12h trưa, tên Lan, 0987654321 | `None` | `None` | PASS | NO | 1367 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 58 | `clarify` | Hủy bàn vừa đặt giúp mình | `None` | `None` | PASS | NO | 899 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
