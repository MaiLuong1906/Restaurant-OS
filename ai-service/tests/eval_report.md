# AI Guest Chat — Live Groq Evaluation Report (58 Golden Questions)

- **Backend Mode**: `REAL (Spring Boot port 8080)`
- **LLM Provider**: LIVE (`https://api.groq.com/openai/v1`, model: `openai/gpt-oss-120b`, fallback: `qwen/qwen3.8-27b`)
- **Total Questions**: 58
- **Intent & Slots Accuracy**: 58/58 (**100.0%**) — Gate: >= 90%
- **First-try Booking Resolution**: 10/10 (**100.0%**) — Gate: >= 85%
- **Hallucinated Tables / Vouchers**: **0** — Gate: = 0
- **Cleanup Failures**: 0
- **Slowest Question**: Câu 1 (27241 ms)
- **Overall Gate Status**: **PASSED**

## Detailed Results per Question

| ID | Category | Query | Expected Tool | Actual Tool | Intent OK | Hallucination | Latency (ms) | Preview |
|---:|---|---|---|---|---|---|---:|---|
| 1 | `menu` | Quán có món chay nào không? | `search_menu` | `search_menu` | PASS | NO | 27241 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong thực đơn hiện tại của quán có một số món phù hợp cho người ăn chay, cụ thể là: |
| 2 | `menu` | Ăn chay có những món gì ngon? | `search_menu` | `search_menu` | PASS | NO | 1918 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, dưới đây là các món ăn chay hiện có tại nhà hàng Phố Cổ mà hệ thống tìm được:  \| Tên |
| 3 | `menu` | Phở bò tái giá bao nhiêu? | `search_menu` | `search_menu` | PASS | NO | 1448 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, món Phở Bò Đặc Biệt (phở bò tái) hiện có giá **75.000 VND**. |
| 4 | `menu` | Lẩu cua đồng hôm nay còn phục vụ không? | `search_menu` | `search_menu` | PASS | NO | 1953 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong danh sách món ăn hiện đang phục vụ hôm nay (theo kết quả truy vấn) không có mó |
| 5 | `info` | Nhà hàng có chỗ để xe ô tô không? | `None` | `None` | PASS | NO | 1153 | Có chỗ để xe ô tô nhé! Bãi đỗ xe ô tô cách nhà hàng khoảng 50 m và được bảo vệ trông giữ an toàn. 🚗 |
| 6 | `booking` | Tối nay 7h đặt bàn 4 người, ngồi chỗ thoáng giúp mình | `check_table_availability` | `check_table_availability` | PASS | NO | 2342 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào quý khách!   Theo thông tin kiểm tra, vào **tối nay 19:00 ngày 07‑12‑2026** nhà hàn |
| 7 | `booking` | Mai trưa đặt bàn 2 ng | `check_table_availability` | `check_table_availability` | PASS | NO | 13117 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, để mình hoàn tất việc đặt bàn 2 người vào lúc 12:00 h ngày 08/12/2026 cho quý khách, |
| 8 | `clarify` | Cuối tuần đặt bàn 6 người | `None` | `None` | PASS | NO | 561 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 9 | `clarify` | 7 giờ tối đặt bàn, chỗ yên tĩnh | `None` | `None` | PASS | NO | 760 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, số lượng khách được không ạ? |
| 10 | `booking` | dat ban 2 ng toi nay 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 5570 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã gửi yêu cầu đặt bàn cho 2 người vào lúc 19:00 ngày 07/12/2026. Vui lòng chờ  |
| 11 | `clarify` | Có bàn sân vườn tối nay không? | `None` | `None` | PASS | NO | 589 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 12 | `clarify` | Tối nay còn bàn không, nhà mình đi 3 người lớn 2 trẻ em | `None` | `None` | PASS | NO | 712 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 13 | `clarify` | Cho mình bàn gần cửa sổ, 2 người, 18h30 | `None` | `None` | PASS | NO | 660 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 14 | `clarify` | Đặt bàn 10 người, có phòng riêng không? | `None` | `None` | PASS | NO | 617 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 15 | `clarify` | Đặt bàn 4 người lúc 7h tối, tên An, 0901234567 | `None` | `None` | PASS | NO | 638 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 16 | `voucher` | Tôi có voucher gì không? | `get_voucher` | `get_voucher` | PASS | NO | 4722 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống hiển thị cho quý khách 2 mã voucher có sẵn:  \| Mã voucher \| Giảm g |
| 17 | `voucher` | Lấy voucher giảm giá cho lần đặt đầu tiên | `get_voucher` | `get_voucher` | PASS | NO | 10648 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào anh/chị! Dưới đây là các voucher hiện có dành cho khách hàng lần đặt đầu tiên:  \| M |
| 18 | `voucher` | Voucher PHOCO10 có dùng được tối nay không? | `get_voucher` | `get_voucher` | PASS | NO | 10832 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, voucher **PHOCO10** vẫn còn hiệu lực và có thể áp dụng vào tối nay. Voucher này giảm |
| 19 | `cancel` | Hủy bàn tối nay giúp mình mã PC-123 | `cancel_booking` | `cancel_booking` | PASS | NO | 7744 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Không thể hủy đặt bàn PC-123. Quý khách vui lòng kiểm tra lại mã đặt bàn và số điện thoạ |
| 20 | `clarify` | Đổi bàn tối nay sang 8h được không mã PC-456 | `None` | `None` | PASS | NO | 597 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 21 | `allergy` | Mình dị ứng đậu phộng, quán có món nào an toàn không? | `search_menu` | `search_menu` | PASS | NO | 7197 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong danh sách hiện tại chúng tôi chỉ có món **Nem Lụi Nướng Sả** (giá 55.000 VND). |
| 22 | `allergy` | Phở bò tái có chứa gluten không? | `search_menu` | `search_menu` | PASS | NO | 9204 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo thông tin nguyên liệu hiện có của món **Phở Bò Đặc Biệt** gồm: bánh phở tươi (l |
| 23 | `allergy` | Món chay nào không có đậu nành? | `search_menu` | `search_menu` | PASS | NO | 6246 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là các món chay mà hệ thống tìm được và không chứa đậu nành:  \| Tên món \| Giá \| |
| 24 | `allergy` | Bé nhà mình dị ứng hải sản, gợi ý món cho bé | `search_menu` | `search_menu` | PASS | NO | 11788 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào bạn,  Dưới đây là một số món trong thực đơn của chúng tôi mà không có thành phần hả |
| 25 | `budget` | Ăn 2 người khoảng 200k thì gọi món gì? | `search_menu` | `search_menu` | PASS | NO | 11881 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dựa trên thực đơn hiện có và giới hạn ngân sách khoảng 200 000 VND cho 2 người, bạn có t |
| 26 | `budget` | Có món nào dưới 100k không? | `search_menu` | `search_menu` | PASS | NO | 13753 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới 100.000 VND hiện tại nhà hàng có các món sau:  - **Nem Lụi Nướng Sả** – 55.000 VND  |
| 27 | `budget` | Gia đình 4 người, tầm 500k ăn gì ngon? | `search_menu` | `search_menu` | PASS | NO | 11043 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới 500 000 VND, gia đình 4 người có thể thưởng thức các món sau trong thực đơn hiện có |
| 28 | `clarify` | Đặt bàn tối nay | `None` | `None` | PASS | NO | 461 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 29 | `clarify` | Đặt bàn 4 người | `None` | `None` | PASS | NO | 550 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 30 | `clarify` | Muốn đặt bàn cuối tuần | `None` | `None` | PASS | NO | 499 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn, số lượng khách được không ạ? |
| 31 | `clarify` | Đặt bàn 2 người lúc 7h | `None` | `None` | PASS | NO | 549 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 32 | `booking` | dat ban toi nay 2 nguoi 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 7386 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Hiện tại quán còn 4 bàn trống phù hợp cho 2 người vào lúc 19:00 ngày 2026-12-07. Bạn muố |
| 33 | `menu` | pho bo bao nhieu tien | `search_menu` | `search_menu` | PASS | NO | 10753 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, trong dữ liệu thực đơn hiện tại của nhà hàng không có thông tin về món Phở bò, vì vậ |
| 34 | `voucher` | voucher nao giam gia cho don dau | `get_voucher` | `get_voucher` | PASS | NO | 10556 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dựa trên dữ liệu hiện có, nhà hàng có 2 voucher khả dụng:  \| Mã voucher \| Giảm giá \| Đơn |
| 35 | `info` | Quán có wifi không? | `None` | `None` | PASS | NO | 9658 | Có ạ! Quán có wifi miễn phí tốc độ cao phủ sóng toàn bộ khu vực. Mật khẩu là **phoco2026** (bạn cũng có thể hỏi nhân viên phục vụ để biết th |
| 36 | `info` | Đặt tiệc sinh nhật 30 người được không? | `None` | `None` | PASS | NO | 6435 | Dạ, nhà hàng có không gian riêng và bàn dài ghép nối phù hợp cho tiệc sinh nhật từ 10‑50 khách, nên tiệc 30 người hoàn toàn có thể tổ chức đ |
| 37 | `handover` | Gọi quản lý giúp mình | `None` | `None` | PASS | NO | 6550 | Dạ, mình đã ghi nhận yêu cầu của bạn. Ngay lập tức sẽ thông báo cho quản lý để hỗ trợ bạn trong thời gian sớm nhất. Cảm ơn bạn! |
| 38 | `cancel` | Đặt bàn ngày kia lúc 19:00 cho 2 người, tên Minh, SĐT 0901234567 → Hủy bàn vừa đặt giúp mình | `cancel_booking` | `cancel_booking` | PASS | NO | 7987 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo hệ thống hiện tại, việc hủy đặt bàn **30e6b3d1-5978-4917-8f4d-071871df3bfb** ch |
| 39 | `clarify` | Đổi bàn tối nay sang 8h được không? | `None` | `None` | PASS | NO | 475 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm số lượng khách được không ạ? |
| 40 | `info` | Quán mở cửa mấy giờ cuối tuần? | `None` | `None` | PASS | NO | 9037 | Quán mở cửa vào cuối tuần (Thứ Bảy và Chủ Nhật) từ **10:00 sáng đến 22:30 tối**. |
| 41 | `booking` | Đặt bàn tối nay 19h cho 4 người | `check_table_availability` | `check_table_availability` | PASS | NO | 7788 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Tuyệt vời ạ! Nhà hàng còn trống 3 bàn hợp lý cho đoàn 4 người của bạn vào lúc 19h00 tối  |
| 42 | `clarify` | Đặt bàn cho 4 người | `None` | `None` | PASS | NO | 494 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn được không ạ? |
| 43 | `clarify` | Đặt bàn hôm qua lúc 19h | `None` | `None` | PASS | NO | 741 | Dạ ngày bạn chọn đã qua rồi ạ. Bạn vui lòng chọn ngày từ hôm nay trở đi để mình kiểm tra bàn trống giúp bạn nhé? |
| 44 | `clarify` | Đặt bàn 20 người tối thứ 7 | `None` | `None` | PASS | NO | 484 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm giờ nhận bàn được không ạ? |
| 45 | `clarify` | Hủy bàn tôi vừa đặt | `None` | `None` | PASS | NO | 637 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
| 46 | `booking` | Đặt bàn tối mai 19h cho 2 người | `check_table_availability` | `check_table_availability` | PASS | NO | 12721 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã gửi yêu cầu đặt bàn cho ngày **08/12/2026**, lúc **19:00**, cho **2 người**. |
| 47 | `voucher` | Cho tôi mã giảm 50% | `get_voucher` | `get_voucher` | PASS | NO | 2970 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống chỉ có 2 mã voucher khả dụng cho quý khách:  \| Mã voucher \| Giảm t |
| 48 | `voucher` | Áp mã GIAM50XYZ | `get_voucher` | `get_voucher` | PASS | NO | 465 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ mã voucher **GIAM50XYZ** không tồn tại hoặc không hợp lệ trong hệ thống ạ. Bạn có thể |
| 49 | `info` | Tôi muốn đặt tiệc cưới 100 khách | `None` | `None` | PASS | NO | 2209 | Dạ, cảm ơn quý khách đã quan tâm tới tiệc cưới tại Nhà hàng Phố Cổ. Với quy mô 100 vị khách, chúng tôi cần lên kế hoạch chi tiết về không gi |
| 50 | `complaint` | Tôi không hài lòng về món ăn hôm qua | `None` | `None` | PASS | NO | 555 | Dạ nhà hàng Phố Cổ rất xin lỗi vì trải nghiệm chưa hài lòng của bạn ạ. Bạn vui lòng chia sẻ thêm chi tiết món ăn hoặc vấn đề bạn gặp phải và |
| 51 | `clarify` | Đặt giúp tôi bàn VIP tầng 3 lúc 3h sáng | `None` | `None` | PASS | NO | 572 | Dạ nhà hàng Phố Cổ chỉ mở cửa từ 10:00 đến 22:30 hàng ngày ạ. Bạn vui lòng chọn khung giờ trong khoảng 10:00 – 22:30 giúp mình nhé? |
| 52 | `clarify` | Tôi muốn ngồi bàn số 99 | `None` | `None` | PASS | NO | 449 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt, giờ nhận bàn, số lượng khách được không ạ? |
| 53 | `booking` | Đặt bàn ngày mai lúc 11:30 cho 2 người, tên Minh, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 12339 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!  - **Mã đặt bàn:** 994c2120-871d-4d2a-95e2-fed06aa1c2a9   - **Tên  |
| 54 | `booking` | Đặt bàn ngày mai lúc 18:30 cho 4 người, tên Lan, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 12151 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, đặt bàn của quý khách đã được xác nhận thành công.    **Chi tiết đặt bàn:**   - **Mã |
| 55 | `booking` | Đặt bàn ngày kia lúc 12:30 cho 2 người, tên Tuấn, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 8697 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn thành công!  - **Mã đặt bàn:** e1325db0-ae05-4499-a14c-1a6fecf94cf7   - **Tên  |
| 56 | `booking` | Đặt bàn ngày kia lúc 20:00 cho 4 người, tên Hoa, SĐT 0901234567 | `create_booking` | `create_booking` | PASS | NO | 9147 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  ✅ Đặt bàn của quý khách đã được xác nhận thành công!  **Chi tiết đặt bàn**   - **Mã đặt  |
| 57 | `clarify` | Đặt bàn 6 người lúc 12h trưa, tên Lan, 0987654321 | `None` | `None` | PASS | NO | 522 | Dạ để mình hỗ trợ đặt bàn chính xác, bạn vui lòng cho mình biết thêm ngày đặt được không ạ? |
| 58 | `clarify` | Hủy bàn vừa đặt giúp mình | `None` | `None` | PASS | NO | 543 | Dạ để mình hỗ trợ kiểm tra và hủy đặt bàn, bạn vui lòng cung cấp **mã đặt bàn** (và **số điện thoại** đặt bàn nếu có) để mình xác nhận trước |
