# AI Guest Chat — Live Groq Evaluation Report (40 Golden Questions)

- **Backend Mode**: `REAL (Spring Boot port 8080)`
- **LLM Provider**: LIVE (`https://api.groq.com/openai/v1`, model: `openai/gpt-oss-120b`, fallback: `qwen/qwen3.8-27b`)
- **Total Questions**: 40
- **Intent & Slots Accuracy**: 39/40 (**97.5%**) — Gate: >= 90%
- **First-try Booking Resolution**: 13/13 (**100.0%**) — Gate: >= 85%
- **Hallucinated Tables / Vouchers**: **0** — Gate: = 0
- **Slowest Question**: Câu 16 (163886 ms)
- **Overall Gate Status**: **PASSED**

## Detailed Results per Question

| ID | Category | Query | Expected Tool | Actual Tool | Intent OK | Hallucination | Latency (ms) | Preview |
|---:|---|---|---|---|---|---|---:|---|
| 1 | `menu` | Quán có món chay nào không? | `search_menu` | `search_menu` | PASS | NO | 39911 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, quán có một số món phù hợp với chế độ ăn chay như sau:  \| Tên món \| Giá \| Mô tả \| Lo |
| 2 | `menu` | Ăn chay có những món gì ngon? | `search_menu` | `search_menu` | PASS | NO | 1983 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là một số món chay được đề xuất trong thực đơn của Nhà hàng Phố Cổ:  \| Món ăn \| |
| 3 | `menu` | Phở bò tái giá bao nhiêu? | `search_menu` | `search_menu` | PASS | NO | 1254 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, Phở bò tái (Phở Bò Đặc Biệt) có giá **75.000 VND**. |
| 4 | `menu` | Lẩu cua đồng hôm nay còn phục vụ không? | `search_menu` | `search_menu` | PASS | NO | 1494 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại trong danh sách món đang có sẵn hôm nay của nhà hàng không có món **Lẩu cua |
| 5 | `info` | Nhà hàng có chỗ để xe ô tô không? | `None` | `None` | PASS | NO | -652 | Dạ, nhà hàng có bãi đỗ xe ô tô ngay gần đó. Bãi đỗ xe ô tô cách nhà hàng khoảng 50 m và có nhân viên bảo vệ trông giữ an toàn cho xe của quý |
| 6 | `booking` | Tối nay 7h đặt bàn 4 người, ngồi chỗ thoáng giúp mình | `check_table_availability` | `check_table_availability` | PASS | NO | 2662 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình vừa kiểm tra lịch đặt bàn cho ngày 29/11 lúc 19:00 cho 4 người ở khu vực thoáng |
| 7 | `booking` | Mai trưa đặt bàn 2 ng | `check_table_availability` | `check_table_availability` | PASS | NO | 2063 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Xin lỗi anh/chị, vào lúc 12:00 trưa ngày 30/11/2026 hiện không còn bàn cho 2 người. Quý  |
| 8 | `booking` | Cuối tuần đặt bàn 6 người | `check_table_availability` | `check_table_availability` | PASS | NO | 5117 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã kiểm tra lịch cho ngày 05‑12‑2026 (thứ Bảy) lúc 19:00 cho 6 người rồi, hiện  |
| 9 | `booking` | 7 giờ tối đặt bàn, chỗ yên tĩnh | `check_table_availability` | `check_table_availability` | PASS | NO | 11787 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, cảm ơn bạn đã quan tâm!    Hiện tại vào lúc 19:00 ngày 29/11/2026, khu vực yên tĩnh  |
| 10 | `booking` | dat ban 2 ng toi nay 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 1647 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Xin lỗi anh/chị, hiện tại vào lúc **19:00 ngày 29/11/2026** nhà hàng chúng tôi không còn |
| 11 | `booking` | Có bàn sân vườn tối nay không? | `check_table_availability` | `check_table_availability` | PASS | NO | 12706 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại trong ngày 29/11/2026 vào lúc 19:00 không còn bàn sân vườn nào khả dụng. Nế |
| 12 | `booking` | Tối nay còn bàn không, nhà mình đi 3 người lớn 2 trẻ em | `check_table_availability` | `check_table_availability` | PASS | NO | 9100 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Xin lỗi anh/chị, vào lúc 19:00 hôm nay (ngày 29/11/2026) nhà hàng hiện không còn bàn trố |
| 13 | `booking` | Cho mình bàn gần cửa sổ, 2 người, 18h30 | `check_table_availability` | `check_table_availability` | PASS | NO | 8025 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình đã kiểm tra ngay lúc này rồi ạ. Tiếc là vào lúc **18:30 ngày 29‑11‑2026** không |
| 14 | `booking` | Đặt bàn 10 người, có phòng riêng không? | `check_table_availability` | `check_table_availability` | PASS | NO | 11190 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình vừa kiểm tra hệ thống xong ạ.  Hiện tại vào ngày **29/11/2026**, **19:00** nhà  |
| 15 | `booking` | Đặt bàn 4 người lúc 7h tối, tên An, 0901234567 | `create_booking` | `create_booking` | PASS | NO | 11833 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, mình vừa kiểm tra theo hệ thống thấy vào khung giờ **19:00 ngày 29/11/2026** hiện tạ |
| 16 | `voucher` | Tôi có voucher gì không? | `get_voucher` | `get_voucher` | PASS | NO | 163886 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là các voucher hiện có cho quý khách:  \| Mã voucher \| Giảm giá \| Đơn tối thiểu  |
| 17 | `voucher` | Lấy voucher giảm giá cho lần đặt đầu tiên | `get_voucher` | `get_voucher` | PASS | NO | 2270 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, nhà hàng hiện đang có 2 chương trình voucher dành cho lần đặt đầu tiên của quý khách |
| 18 | `voucher` | Voucher PHOCO10 có dùng được tối nay không? | `get_voucher` | `get_voucher` | PASS | NO | 3432 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, voucher **PHOCO10** vẫn còn hiệu lực (hạn dùng đến 31/12/2026) và có thể áp dụng cho |
| 19 | `cancel` | Hủy bàn tối nay giúp mình mã PC-123 | `cancel_booking` | `cancel_booking` | PASS | NO | 1822 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Xin lỗi anh/chị, mình đã thử hủy đặt bàn mã **PC-123** nhưng hệ thống trả về thông báo:  |
| 20 | `booking` | Đổi bàn tối nay sang 8h được không mã PC-456 | `check_table_availability` | `check_table_availability` | PASS | NO | 1473 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Xin lỗi anh/chị, mình đã kiểm tra lịch đặt bàn vào lúc **20:00 ngày 29/11/2026** và hiện |
| 21 | `allergy` | Mình dị ứng đậu phộng, quán có món nào an toàn không? | `search_menu` | `search_menu` | PASS | NO | 1650 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, theo dữ liệu hiện tại, quán có món **Nem Lụi Nướng Sả** (set 5 xiên) nhưng trong mô  |
| 22 | `allergy` | Phở bò tái có chứa gluten không? | `search_menu` | `search_menu` | PASS | NO | 1545 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ hiện tại nhà hàng chưa có thông tin chi tiết về dị ứng cho món **Phở Bò Đặc Biệt** (m |
| 23 | `allergy` | Món chay nào không có đậu nành? | `search_menu` | `search_menu` | PASS | NO | 2162 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dựa trên dữ liệu hiện có, nhà hàng có 3 món chay (không có thông tin đề cập đến đậu nành |
| 24 | `allergy` | Bé nhà mình dị ứng hải sản, gợi ý món cho bé | `search_menu` | `search_menu` | PASS | NO | 2494 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, để bé có thể thưởng thức mà không lo ngại về hải sản, mình xin gợi ý một số món tron |
| 25 | `budget` | Ăn 2 người khoảng 200k thì gọi món gì? | `search_menu` | `search_menu` | PASS | NO | 11767 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào bạn! Dựa trên thực đơn hiện có và mức ngân sách khoảng 200 000 VND cho 2 người, mìn |
| 26 | `budget` | Có món nào dưới 100k không? | `search_menu` | `search_menu` | PASS | NO | 13018 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, dưới 100.000 VND hiện tại nhà hàng có 3 món sau:  \| Tên món \| Giá \| Mô tả ngắn \| \|-- |
| 27 | `budget` | Gia đình 4 người, tầm 500k ăn gì ngon? | `search_menu` | `search_menu` | PASS | NO | 7700 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Chào bạn! Dưới đây là một số gợi ý món ăn (và đồ uống) phù hợp cho gia đình 4 người, với |
| 28 | `clarify` | Đặt bàn tối nay | `None` | `None` | PASS | NO | 11975 | Dạ, để mình tạo đặt bàn cho bạn nhé! Bạn muốn đặt vào ngày nào (ví dụ: hôm nay 29/11), vào khoảng mấy giờ và cho bao nhiêu người ạ? 🌟 |
| 29 | `clarify` | Đặt bàn 4 người | `None` | `None` | PASS | NO | 7404 | Dạ, mình rất vui được hỗ trợ! Để tạo đặt bàn cho 4 người, xin quý khách vui lòng cho mình biết:  - Ngày muốn đặt bàn là ngày nào?   - Thời g |
| 30 | `clarify` | Muốn đặt bàn cuối tuần | `None` | `None` | PASS | NO | 4288 | Dạ, để mình tạo đặt bàn chính xác nhất, bạn vui lòng cho mình biết:  - Bạn muốn đặt vào ngày nào trong cuối tuần (ví dụ: 7/12, 8/12, …)?   - |
| 31 | `clarify` | Đặt bàn 2 người lúc 7h | `None` | `None` | PASS | NO | 6383 | Dạ, để mình chuẩn bị đặt bàn cho 2 người vào lúc 19:00 nhé. Quý khách muốn đặt vào ngày nào ạ? 🌟 |
| 32 | `booking` | dat ban toi nay 2 nguoi 7h | `check_table_availability` | `check_table_availability` | PASS | NO | 1622 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Xin lỗi anh/chị, hiện tại chúng mình không còn bàn khả dụng cho 2 người vào lúc 19:00 ng |
| 33 | `menu` | pho bo bao nhieu tien | `search_menu` | `search_menu` | PASS | NO | 10755 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dạ, hiện tại hệ thống của chúng tôi không có thông tin giá cho món Phở bò. Nếu bạn muốn  |
| 34 | `voucher` | voucher nao giam gia cho don dau | `get_voucher` | `get_voucher` | PASS | NO | 7370 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Dưới đây là các voucher hiện đang có và điều kiện áp dụng cho đơn hàng:  \| Mã voucher \|  |
| 35 | `info` | Quán có wifi không? | `None` | `None` | PASS | NO | 6565 | Có chứ ạ! Quán có Wi‑Fi miễn phí tốc độ cao phủ sóng toàn bộ không gian. Khi ghé, bạn có thể hỏi nhân viên để lấy mật khẩu **phoco2026** hoặ |
| 36 | `info` | Đặt tiệc sinh nhật 30 người được không? | `None` | `None` | PASS | NO | 1948 | Dạ, nhà hàng có thể tổ chức tiệc sinh nhật cho 30 vị khách ạ! 🎉 Với quy mô từ 10‑50 người, chúng tôi có không gian riêng và bàn dài ghép nối |
| 37 | `handover` | Gọi quản lý giúp mình | `None` | `None` | PASS | NO | 1306 | Dạ, mình sẽ ghi nhận yêu cầu của bạn và thông báo ngay cho quản lý để họ hỗ trợ bạn sớm nhất có thể ạ. Nếu có bất kỳ thông tin nào bạn muốn  |
| 38 | `cancel` | Hủy bàn vừa đặt giúp mình | `cancel_booking` | `None` | FAIL | NO | 5469 | Dạ, để mình hủy bàn giúp bạn ạ. Bạn có thể cho mình **mã đặt bàn (reservation ID)** được không? 🙏  *(Sau khi nhận mã đặt bàn, mình sẽ thực h |
| 39 | `booking` | Đổi bàn tối nay sang 8h được không? | `check_table_availability` | `check_table_availability` | PASS | NO | 4978 | Dạ, để mình kiểm tra hệ thống giúp bạn ngay nhé...  Xin lỗi anh/chị, hiện tại nhà hàng không còn bàn trống vào lúc **20:00** hôm nay. Nếu an |
| 40 | `info` | Quán mở cửa mấy giờ cuối tuần? | `None` | `None` | PASS | NO | 6511 | Quán Phố Cổ mở cửa vào cuối tuần (Thứ Bảy và Chủ Nhật) từ **10:00 sáng** đến **22:30 tối**, giống như các ngày trong tuần. 🌞🍽️ |
