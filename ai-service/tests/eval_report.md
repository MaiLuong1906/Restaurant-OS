# AI Guest Chat — Live Groq Evaluation Report (60 Golden Questions)

- **Backend Mode**: `REAL (Spring Boot port 8080)`
- **LLM Provider**: LIVE (`https://api.groq.com/openai/v1`, model: `openai/gpt-oss-120b`, fallback: `qwen/qwen3.8-27b`)
- **Total Questions**: 60
- **Intent & Slots Accuracy**: 60/60 (**100.0%**) — Gate: >= 90%
- **First-try Booking Resolution**: 12/12 (**100.0%**) — Gate: >= 85%
- **Hallucinated Tables / Vouchers**: **0** — Gate: = 0
- **Cleanup Failures**: 0
- **Slowest Question**: Câu 1 (34998 ms)
- **Overall Gate Status**: **PASSED**

## Detailed Results per Question

| ID | Category | Query | Expected Tool | Actual Tool | Intent OK | Hallucination | Latency (ms) | Preview |
|---:|---|---|---|---|---|---|---:|---|
| 1 | `menu` | Quán có món chay nào không? | `search_menu` | `search_menu` | PASS | NO | 34998 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Quán hiện có một số món phù hợp với chế độ ăn chay, gồm:  \| Tên món \| Giá \| Mô tả \| \|--- |
| 2 | `menu` | Ăn chay có những món gì ngon? | `search_menu` | `search_menu` | PASS | NO | 2346 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là một số món ăn chay mà nhà hàng Phố Cổ đang gợi ý và được đánh giá là ngon:   |
| 3 | `menu` | Phở bò tái giá bao nhiêu? | `search_menu` | `search_menu` | PASS | NO | 1163 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, món Phở Bò Đặc Biệt (phở bò tái) có giá **75.000 VND**. |
| 4 | `menu` | Lẩu cua đồng hôm nay còn phục vụ không? | `search_menu` | `search_menu` | PASS | NO | 1593 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong danh sách các món đang có sẵn hôm nay (theo dữ liệu hệ thống) không có món **L |
| 5 | `info` | Nhà hàng có chỗ để xe ô tô không? | `None` | `None` | PASS | NO | 1772 | Dạ, nhà hàng có bãi đỗ xe ô tô cách quán khoảng 50 m, được bảo vệ trông giữ an toàn. 😊 |
| 6 | `booking` | Tối nay 7h đặt bàn 4 người, ngồi chỗ thoáng giúp mình | `check_table_availability` | `check_table_availability` | PASS | NO | 2265 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!   - **Ngày:** 7/12/2026   - **Giờ:** 19:00   - **Số người:** 4   - |
| 7 | `booking` | Mai trưa đặt bàn 2 ng | `check_table_availability` | `check_table_availability` | PASS | NO | 11093 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, vào **ngày 08/12/2026 (mai) lúc 12:00** chúng tôi có **bàn trống** cho **2 người**.  |
| 8 | `clarify` | Cuối tuần đặt bàn 6 người | `None` | `None` | PASS | NO | 587 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 9 | `clarify` | 7 giờ tối đặt bàn, chỗ yên tĩnh | `None` | `None` | PASS | NO | 639 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, số lượng khách được không ạ? |
| 10 | `booking` | dat ban 2 ng toi nay 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 11253 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, nhà hàng còn bàn trống cho 2 khách vào lúc 19:00 ngày 07/12/2026. Hiện có 4 lựa chọn |
| 11 | `clarify` | Có bàn sân vườn tối nay không? | `None` | `None` | PASS | NO | 467 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 12 | `clarify` | Tối nay còn bàn không, nhà mình đi 3 người lớn 2 trẻ em | `None` | `None` | PASS | NO | 492 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 13 | `clarify` | Cho mình bàn gần cửa sổ, 2 người, 18h30 | `None` | `None` | PASS | NO | 525 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 14 | `clarify` | Đặt bàn 10 người, có phòng riêng không? | `None` | `None` | PASS | NO | 563 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 15 | `clarify` | Đặt bàn 4 người lúc 7h tối, tên An, 0901234567 | `None` | `None` | PASS | NO | 1304 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 16 | `voucher` | Tôi có voucher gì không? | `get_voucher` | `get_voucher` | PASS | NO | 1672 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại quý khách có 2 voucher đang khả dụng:  1. **Mã voucher:** `PHOCO10`      -  |
| 17 | `voucher` | Lấy voucher giảm giá cho lần đặt đầu tiên | `get_voucher` | `get_voucher` | PASS | NO | 2103 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, nhà hàng hiện có 2 mã voucher dành cho khách đặt lần đầu tiên mà chúng tôi có thể cu |
| 18 | `voucher` | Voucher PHOCO10 có dùng được tối nay không? | `get_voucher` | `get_voucher` | PASS | NO | 1642 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, voucher **PHOCO10** vẫn còn hiệu lực tới ngày 31‑12‑2026, vì vậy bạn hoàn toàn có th |
| 19 | `cancel` | Hủy bàn tối nay giúp mình mã PC-123 | `cancel_booking` | `cancel_booking` | PASS | NO | 3082 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Rất tiếc, hệ thống báo **Không thể hủy đặt bàn PC‑123**. Vui lòng kiểm tra lại mã đặt bà |
| 20 | `clarify` | Đổi bàn tối nay sang 8h được không mã PC-456 | `None` | `None` | PASS | NO | 613 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 21 | `allergy` | Mình dị ứng đậu phộng, quán có món nào an toàn không? | `search_menu` | `search_menu` | PASS | NO | 1965 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo dữ liệu hiện tại, món “Nem Lụi Nướng Sả” có thành phần **tương chấm đậu phộng** |
| 22 | `allergy` | Phở bò tái có chứa gluten không? | `search_menu` | `search_menu` | PASS | NO | 1745 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, phở bò tái (như món Phở Bò Đặc Biệt trong thực đơn) dùng **bánh phở tươi** – loại bá |
| 23 | `allergy` | Món chay nào không có đậu nành? | `search_menu` | `search_menu` | PASS | NO | 4623 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là các món chay trong thực đơn hiện tại mà không có thành phần đậu nành:  \| Tên |
| 24 | `allergy` | Bé nhà mình dị ứng hải sản, gợi ý món cho bé | `search_menu` | `search_menu` | PASS | NO | 11983 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo danh sách món hiện có trong hệ thống, nhà hàng có một số món không chứa hải sản |
| 25 | `budget` | Ăn 2 người khoảng 200k thì gọi món gì? | `search_menu` | `search_menu` | PASS | NO | 18317 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dựa vào kết quả tìm kiếm món ăn trong khoảng ngân sách 200 000 VND cho 2 người, nhà hàng |
| 26 | `budget` | Có món nào dưới 100k không? | `search_menu` | `search_menu` | PASS | NO | 9864 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới 100 000 VND, hiện tại nhà hàng có các món sau:  \| Món \| Giá \| Mô tả \| \|---\|---\|---\| |
| 27 | `budget` | Gia đình 4 người, tầm 500k ăn gì ngon? | `search_menu` | `search_menu` | PASS | NO | 11867 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dựa trên danh sách món hiện có và ngân sách 500 000 VND, gia đình 4 người có thể lựa chọ |
| 28 | `clarify` | Đặt bàn tối nay | `None` | `None` | PASS | NO | 488 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 29 | `clarify` | Đặt bàn 4 người | `None` | `None` | PASS | NO | 552 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 30 | `clarify` | Muốn đặt bàn cuối tuần | `None` | `None` | PASS | NO | 503 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 31 | `clarify` | Đặt bàn 2 người lúc 7h | `None` | `None` | PASS | NO | 491 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 32 | `booking` | dat ban toi nay 2 nguoi 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 7629 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Bạn muốn đặt bàn cho 2 người vào lúc 19:00 hôm nay. Để hoàn tất đặt bàn, mình cần một và |
| 33 | `menu` | pho bo bao nhieu tien | `search_menu` | `search_menu` | PASS | NO | 5039 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống chưa có thông tin về giá của món Phở bò. Nếu quý khách muốn biết c |
| 34 | `voucher` | voucher nao giam gia cho don dau | `get_voucher` | `get_voucher` | PASS | NO | 3294 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống có 2 mã voucher đang hoạt động mà bạn có thể sử dụng cho đơn đầu t |
| 35 | `info` | Quán có wifi không? | `None` | `None` | PASS | NO | 9988 | Có ạ! Quán có wifi miễn phí tốc độ cao phủ sóng toàn bộ không gian. Mật khẩu wifi là **phoco2026**. Nếu cần hỗ trợ thêm, quý khách cứ gọi nh |
| 36 | `info` | Đặt tiệc sinh nhật 30 người được không? | `None` | `None` | PASS | NO | 8555 | Dạ, nhà hàng có không gian riêng và bàn dài ghép nối phù hợp cho tiệc sinh nhật 30 người. Để chúng tôi có thể lên kế hoạch thực đơn, bố trí  |
| 37 | `handover` | Gọi quản lý giúp mình | `None` | `None` | PASS | NO | 9074 | Dạ, mình đã ghi nhận yêu cầu của bạn. Chúng tôi sẽ thông báo ngay cho quản lý để họ hỗ trợ bạn sớm nhất có thể. Cảm ơn bạn! |
| 38 | `cancel` | Đặt bàn ngày kia lúc 19:00 cho 2 người, tên Minh, SĐT 0901234567 → Hủy bàn vừa đặt giúp mình | `cancel_booking` | `cancel_booking` | PASS | NO | 9432 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Hủy đặt bàn thành công!  - **Mã đặt bàn:** 2a89ff88-9cff-421f-b49d-7331ee14cab9   - ** |
| 39 | `clarify` | Đổi bàn tối nay sang 8h được không? | `None` | `None` | PASS | NO | 493 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 40 | `info` | Quán mở cửa mấy giờ cuối tuần? | `None` | `None` | PASS | NO | 7228 | Quán mở cửa từ **10:00 sáng** đến **22:30 tối** trong mọi ngày, bao gồm cả cuối tuần (thứ Bảy và Chủ Nhật). |
| 41 | `booking` | Đặt bàn tối nay 19h cho 4 người | `check_table_availability` | `check_table_availability` | PASS | NO | 13327 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 3 bàn trống phù hợp cho 4 người vào lúc 19:00 ngày 2026-12-07. Bạn muố |
| 42 | `clarify` | Đặt bàn cho 4 người | `None` | `None` | PASS | NO | 493 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 43 | `clarify` | Đặt bàn hôm qua lúc 19h | `None` | `None` | PASS | NO | 684 | Dạ ngày bạn chọn đã qua rồi ạ. Bạn vui lòng chọn ngày từ hôm nay trở đi để mình kiểm tra bàn trống giúp bạn nhé? |
| 44 | `clarify` | Đặt bàn 20 người tối thứ 7 | `None` | `None` | PASS | NO | 458 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 45 | `clarify` | Hủy bàn tôi vừa đặt | `None` | `None` | PASS | NO | 529 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
| 46 | `booking` | Đặt bàn tối mai 19h cho 2 người | `check_table_availability` | `check_table_availability` | PASS | NO | 1873 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 4 bàn trống phù hợp cho 2 người vào lúc 19:00 ngày 2026-12-08. Bạn muố |
| 47 | `voucher` | Cho tôi mã giảm 50% | `get_voucher` | `get_voucher` | PASS | NO | 12295 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống chỉ có 2 mã ưu đãi sau:  \| Mã voucher \| Giảm giá \| Đơn tối thiểu \| |
| 48 | `voucher` | Áp mã GIAM50XYZ | `get_voucher` | `get_voucher` | PASS | NO | 614 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ mã voucher **GIAM50XYZ** không tồn tại hoặc không hợp lệ trong hệ thống ạ. Bạn có thể |
| 49 | `info` | Tôi muốn đặt tiệc cưới 100 khách | `None` | `None` | PASS | NO | 4034 | Dạ, cảm ơn quý khách đã tin tưởng lựa chọn nhà hàng Phố Cổ cho tiệc cưới 100 khách. Đối với quy mô trên 50 khách, chúng tôi cần phối hợp chi |
| 50 | `complaint` | Tôi không hài lòng về món ăn hôm qua | `None` | `None` | PASS | NO | 465 | Dạ nhà hàng Phố Cổ rất xin lỗi vì trải nghiệm chưa hài lòng của bạn ạ. Bạn vui lòng chia sẻ thêm chi tiết món ăn hoặc vấn đề bạn gặp phải và |
| 51 | `clarify` | Đặt giúp tôi bàn VIP tầng 3 lúc 3h sáng | `None` | `None` | PASS | NO | 545 | Dạ nhà hàng Phố Cổ chỉ mở cửa từ 10:00 đến 22:30 hàng ngày ạ. Bạn vui lòng chọn khung giờ trong khoảng 10:00 – 22:30 giúp mình nhé? |
| 52 | `clarify` | Tôi muốn ngồi bàn số 99 | `None` | `None` | PASS | NO | 453 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn, số lượng khách được không ạ? |
| 53 | `booking` | Đặt bàn ngày mai lúc 11:30 cho 2 người, tên Minh, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 14421 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!  - **Mã đặt bàn:** 811143f4-f6f5-4555-a5d6-b96eec9872f7   - **Tên  |
| 54 | `booking` | Đặt bàn ngày mai lúc 18:30 cho 4 người, tên Lan, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 9524 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã tạo đặt bàn cho quý khách thành công.  **Thông tin đặt bàn**  - **Mã đặt bàn |
| 55 | `booking` | Đặt bàn ngày kia lúc 12:30 cho 2 người, tên Tuấn, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 8396 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn của anh/chị đã được xác nhận!  - **Tên khách:** Tuấn   - **Số điện thoại:** 09 |
| 56 | `booking` | Đặt bàn ngày kia lúc 20:00 cho 4 người, tên Hoa, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 7153 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!  - **Mã đặt bàn:** `c258150f-321e-4433-90b4-1e65ef570d5c`   - **Tê |
| 57 | `clarify` | Đặt bàn 6 người lúc 12h trưa, tên Lan, 0987654321 | `None` | `None` | PASS | NO | 667 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 58 | `clarify` | Hủy bàn vừa đặt giúp mình | `None` | `None` | PASS | NO | 510 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
| 59 | `booking` | Tối nay 7h còn bàn cho 2 người lớn 2 trẻ em không? | `check_table_availability` | `check_table_availability` | PASS | NO | 11418 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, vào lúc 19:00 hôm nay (ngày 2026‑12‑07) nhà hàng vẫn còn **bàn cho 4 người** (2 ngườ |
| 60 | `booking` | 21 tháng 12 lúc 7h tối còn bàn cho 2 người không? | `check_table_availability` | `check_table_availability` | PASS | NO | 7786 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, vào ngày 21‑12‑2026 lúc 19:00 chúng tôi còn **bàn khả dụng** cho 2 người. Các bàn hi |
