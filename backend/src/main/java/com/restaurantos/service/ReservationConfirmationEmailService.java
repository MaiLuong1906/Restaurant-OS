package com.restaurantos.service;

import com.restaurantos.entity.TableReservationEntity;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Sends the reservation confirmation email with cancel / reschedule links.
 *
 * Configuration comes only from environment variables (see application.yml):
 * MAIL_ENABLED, MAIL_FROM, SMTP_HOST, SMTP_PORT, SMTP_USERNAME,
 * SMTP_PASSWORD and APP_PUBLIC_URL. When mail is disabled or not fully
 * configured the service runs in simulated mode: it logs that a message
 * would have been sent (masked recipient + short code only, never the
 * manage token or the full message body) and sends nothing.
 *
 * The email is multipart/alternative: a plain-text part for clients that
 * cannot render HTML, plus an HTML part with the same information and
 * buttons. Manage links only open a confirmation page; cancelling or
 * rescheduling always requires an explicit POST from that page, so mail
 * scanners prefetching links can never cancel a booking.
 */
@Slf4j
@Service
public class ReservationConfirmationEmailService {

    static final String RESTAURANT_NAME = "Nhà hàng Phố Cổ";
    static final String RESTAURANT_ADDRESS = "12 Hàng Bè, Hoàn Kiếm, Hà Nội";
    static final String HOTLINE = "0979880454";
    static final String MAPS_URL =
            "https://www.google.com/maps/search/?api=1&query="
                    + "12+H%C3%A0ng+B%C3%A8%2C+Ho%C3%A0n+Ki%E1%BA%BFm%2C+H%C3%A0+N%E1%BB%99i";

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");
    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(RESTAURANT_ZONE);
    private static final DateTimeFormatter WEEKDAY_DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy 'lúc' HH:mm", VIETNAMESE)
                    .withZone(RESTAURANT_ZONE);
    private static final DateTimeFormatter CALENDAR_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneId.of("UTC"));

    private final boolean enabled;
    private final String from;
    private final String smtpHost;
    private final String publicUrl;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    public ReservationConfirmationEmailService(
            @Value("${app.mail.enabled:false}") boolean enabled,
            @Value("${app.mail.from:}") String from,
            @Value("${spring.mail.host:}") String smtpHost,
            @Value("${app.public-url:http://localhost:3000}") String publicUrl,
            ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.enabled = enabled;
        this.from = from == null ? "" : from.trim();
        this.smtpHost = smtpHost == null ? "" : smtpHost.trim();
        this.publicUrl = publicUrl == null ? "" : publicUrl.trim().replaceAll("/+$", "");
        this.mailSenderProvider = mailSenderProvider;
    }

    /**
     * Sends (or simulates) the confirmation email.
     *
     * @return true when a real message was handed to the SMTP sender,
     *         false in simulated mode or when there is no recipient
     */
    public boolean sendConfirmation(TableReservationEntity reservation, String rawManageToken) {
        return send(reservation, buildSubject(reservation),
                buildBody(reservation, rawManageToken),
                buildHtmlBody(reservation, rawManageToken),
                "confirmation");
    }

    /**
     * Confirmation for a successful reschedule through the manage link.
     * Carries the NEW manage token: rescheduling rotates the token, so the
     * links in earlier emails stop working and this email holds the only
     * live manage links.
     */
    public boolean sendRescheduledConfirmation(
            TableReservationEntity reservation, String rawManageToken, Instant previousTime) {
        return send(reservation, buildRescheduledSubject(reservation),
                buildRescheduledBody(reservation, rawManageToken, previousTime),
                buildRescheduledHtmlBody(reservation, rawManageToken, previousTime),
                "reschedule confirmation");
    }

    /**
     * Confirmation for a successful cancellation through the manage link.
     * No manage links: cancelling invalidates the token.
     */
    public boolean sendCancellation(TableReservationEntity reservation) {
        return send(reservation, buildCancellationSubject(reservation),
                buildCancellationBody(reservation),
                buildCancellationHtmlBody(reservation),
                "cancellation confirmation");
    }

    private boolean send(TableReservationEntity reservation, String subject,
                         String textBody, String htmlBody, String kind) {
        String email = reservation.getCustomerEmail();
        if (email == null || email.isBlank()) {
            return false;
        }
        JavaMailSender sender = mailSenderProvider == null ? null : mailSenderProvider.getIfAvailable();
        if (!enabled || from.isBlank() || smtpHost.isBlank() || sender == null) {
            log.info("Simulated reservation {} email (mail disabled or not configured): "
                            + "to={} shortCode={} reservationId={}",
                    kind, maskEmail(email), reservation.getShortCode(), reservation.getId());
            return false;
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(senderAddress());
            helper.setTo(email.trim());
            helper.setSubject(subject);
            helper.setText(textBody, htmlBody);
            sender.send(message);
        } catch (MessagingException | UnsupportedEncodingException ex) {
            throw new IllegalStateException("Không tạo được email đặt bàn (" + kind + ")", ex);
        }
        log.info("Sent reservation {} email: to={} shortCode={} reservationId={}",
                kind, maskEmail(email), reservation.getShortCode(), reservation.getId());
        return true;
    }

    /** Sender shown in the inbox: "Nhà hàng Phố Cổ <address>". */
    InternetAddress senderAddress() throws UnsupportedEncodingException, MessagingException {
        InternetAddress[] parsed = InternetAddress.parse(from, false);
        String address = parsed.length > 0 ? parsed[0].getAddress() : from;
        return new InternetAddress(address, RESTAURANT_NAME, "UTF-8");
    }

    String buildSubject(TableReservationEntity reservation) {
        return "[Phố Cổ] Xác nhận đặt bàn " + reservation.getShortCode()
                + " · " + DATE_TIME_FORMAT.format(reservation.getReservationTime());
    }

    String buildBody(TableReservationEntity reservation, String rawManageToken) {
        String manageUrl = manageUrl(rawManageToken);
        StringBuilder body = new StringBuilder();
        body.append("Chào ").append(reservation.getCustomerName()).append(",\n\n");
        body.append("Cảm ơn bạn đã đặt bàn tại ").append(RESTAURANT_NAME)
                .append(". Nhà hàng đã giữ bàn cho bạn với thông tin sau:\n");
        body.append("- Mã đặt bàn: ").append(reservation.getShortCode()).append("\n");
        body.append("- Thời gian: ")
                .append(capitalize(WEEKDAY_DATE_TIME_FORMAT.format(reservation.getReservationTime())))
                .append(" (giờ Việt Nam)\n");
        body.append("- Bàn: ").append(tableLabel(reservation)).append("\n");
        body.append("- Số khách: ").append(reservation.getGuestCount()).append("\n");
        body.append("- Địa chỉ: ").append(RESTAURANT_ADDRESS).append("\n");
        body.append("- Hotline: ").append(HOTLINE).append("\n");
        body.append("- Chỉ đường: ").append(MAPS_URL).append("\n");
        body.append("- Thêm vào lịch: ").append(calendarUrl(reservation)).append("\n\n");
        body.append("Nhà hàng giữ bàn tối đa 15 phút kể từ giờ đặt. "
                + "Nếu đến trễ hơn, bạn vui lòng gọi hotline ").append(HOTLINE)
                .append(" để nhà hàng hỗ trợ.\n\n");
        body.append("Cần thay đổi kế hoạch? Bạn đổi giờ hoặc hủy trước giờ đặt bàn tại đây "
                + "(không cần đăng nhập, mở liên kết chưa hủy ngay):\n");
        body.append("- Đổi giờ đặt bàn: ").append(manageUrl).append("?action=reschedule\n");
        body.append("- Hủy đặt bàn: ").append(manageUrl).append("?action=cancel\n\n");
        body.append("Các liên kết trên hết hạn vào giờ đặt bàn (")
                .append(DATE_TIME_FORMAT.format(reservation.getReservationTime()))
                .append("). Vui lòng không chia sẻ liên kết cho người khác.\n\n");
        body.append("Hẹn gặp bạn tại Phố Cổ!");
        return body.toString();
    }

    String buildHtmlBody(TableReservationEntity reservation, String rawManageToken) {
        String manageUrl = manageUrl(rawManageToken);
        String rescheduleUrl = manageUrl + "?action=reschedule";
        String cancelUrl = manageUrl + "?action=cancel";
        String when = capitalize(WEEKDAY_DATE_TIME_FORMAT.format(reservation.getReservationTime()));
        return """
                <!DOCTYPE html>
                <html lang="vi">
                <head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1"></head>
                <body style="margin:0;padding:24px 12px;background:#F5F2EA;font-family:Arial,Helvetica,sans-serif;color:#2B2118;">
                  <div style="max-width:560px;margin:0 auto;background:#FFFFFF;border:1px solid #E9E4DC;border-radius:8px;overflow:hidden;">
                    <div style="background:#8C1D2C;color:#FFFFFF;padding:22px 28px;">
                      <div style="font-size:22px;font-weight:700;">Nhà hàng Phố Cổ</div>
                      <div style="font-size:14px;opacity:.9;margin-top:4px;">Xác nhận đặt bàn %s</div>
                    </div>
                    <div style="padding:24px 28px;">
                      <p style="margin:0 0 12px;font-size:15px;line-height:1.6;">Chào <strong>%s</strong>,</p>
                      <p style="margin:0 0 18px;font-size:15px;line-height:1.6;">Cảm ơn bạn đã đặt bàn. Nhà hàng đã giữ bàn cho bạn với thông tin sau:</p>
                      <table role="presentation" cellpadding="0" cellspacing="0" style="width:100%%;border-collapse:collapse;font-size:14px;">
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;width:34%%;">Mã đặt bàn</td><td style="padding:9px 12px;border:1px solid #E9E4DC;font-weight:700;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Thời gian</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s (giờ Việt Nam)</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Bàn</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Số khách</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Địa chỉ</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Hotline</td><td style="padding:9px 12px;border:1px solid #E9E4DC;"><a href="tel:%s" style="color:#8C1D2C;text-decoration:none;font-weight:700;">%s</a></td></tr>
                      </table>
                      <p style="margin:18px 0 0;font-size:14px;line-height:1.6;">Nhà hàng giữ bàn tối đa <strong>15 phút</strong> kể từ giờ đặt. Nếu đến trễ hơn, bạn vui lòng gọi hotline để nhà hàng hỗ trợ.</p>
                      <p style="margin:12px 0 0;font-size:14px;line-height:1.6;">Cần thay đổi kế hoạch? Bạn đổi giờ hoặc hủy <strong>trước giờ đặt bàn</strong>. Mở liên kết chỉ hiện trang xác nhận, chưa hủy ngay.</p>
                      <div style="margin:20px 0 6px;">
                        <a href="%s" style="display:inline-block;background:#8C1D2C;color:#FFFFFF;text-decoration:none;font-weight:700;font-size:14px;padding:12px 20px;border-radius:8px;margin:0 8px 10px 0;">Đổi giờ đặt bàn</a>
                        <a href="%s" style="display:inline-block;background:#FFFFFF;color:#B3261E;text-decoration:none;font-weight:700;font-size:14px;padding:11px 20px;border:1px solid #B3261E;border-radius:8px;margin:0 0 10px 0;">Hủy đặt bàn</a>
                      </div>
                      <p style="margin:10px 0 0;font-size:14px;line-height:1.7;">
                        <a href="%s" style="color:#8C1D2C;font-weight:700;">Chỉ đường trên Google Maps</a>
                        &nbsp;·&nbsp;
                        <a href="%s" style="color:#8C1D2C;font-weight:700;">Thêm vào lịch</a>
                      </p>
                      <p style="margin:18px 0 0;font-size:13px;line-height:1.6;color:#7A6A58;">Các liên kết quản lý hết hạn vào giờ đặt bàn (%s). Vui lòng không chia sẻ liên kết cho người khác.</p>
                      <p style="margin:16px 0 0;font-size:15px;">Hẹn gặp bạn tại Phố Cổ!</p>
                    </div>
                  </div>
                </body>
                </html>
                """.formatted(
                escapeHtml(reservation.getShortCode()),
                escapeHtml(reservation.getCustomerName()),
                escapeHtml(reservation.getShortCode()),
                escapeHtml(when),
                escapeHtml(tableLabel(reservation)),
                reservation.getGuestCount(),
                escapeHtml(RESTAURANT_ADDRESS),
                HOTLINE,
                HOTLINE,
                escapeHtml(rescheduleUrl),
                escapeHtml(cancelUrl),
                escapeHtml(MAPS_URL),
                escapeHtml(calendarUrl(reservation)),
                escapeHtml(DATE_TIME_FORMAT.format(reservation.getReservationTime())));
    }

    String buildRescheduledSubject(TableReservationEntity reservation) {
        return "[Phố Cổ] Đã đổi giờ đặt bàn " + reservation.getShortCode()
                + " · giờ mới " + DATE_TIME_FORMAT.format(reservation.getReservationTime());
    }

    String buildRescheduledBody(TableReservationEntity reservation, String rawManageToken, Instant previousTime) {
        String manageUrl = manageUrl(rawManageToken);
        StringBuilder body = new StringBuilder();
        body.append("Chào ").append(reservation.getCustomerName()).append(",\n\n");
        body.append("Đơn đặt bàn ").append(reservation.getShortCode())
                .append(" tại ").append(RESTAURANT_NAME).append(" đã được đổi giờ thành công:\n");
        if (previousTime != null) {
            body.append("- Giờ cũ: ")
                    .append(capitalize(WEEKDAY_DATE_TIME_FORMAT.format(previousTime))).append("\n");
        }
        body.append("- Giờ mới: ")
                .append(capitalize(WEEKDAY_DATE_TIME_FORMAT.format(reservation.getReservationTime())))
                .append(" (giờ Việt Nam)\n");
        body.append("- Bàn: ").append(tableLabel(reservation)).append("\n");
        body.append("- Số khách: ").append(reservation.getGuestCount()).append("\n");
        body.append("- Địa chỉ: ").append(RESTAURANT_ADDRESS).append("\n");
        body.append("- Hotline: ").append(HOTLINE).append("\n");
        body.append("- Chỉ đường: ").append(MAPS_URL).append("\n");
        body.append("- Thêm vào lịch: ").append(calendarUrl(reservation)).append("\n\n");
        body.append("Nhà hàng giữ bàn tối đa 15 phút kể từ giờ đặt mới. "
                + "Nếu đến trễ hơn, bạn vui lòng gọi hotline ").append(HOTLINE)
                .append(" để nhà hàng hỗ trợ.\n\n");
        body.append("Liên kết quản lý cũ trong các email trước đã hết hiệu lực. "
                + "Cần thay đổi tiếp? Bạn dùng liên kết mới dưới đây "
                + "(không cần đăng nhập, mở liên kết chưa hủy ngay):\n");
        body.append("- Đổi giờ đặt bàn: ").append(manageUrl).append("?action=reschedule\n");
        body.append("- Hủy đặt bàn: ").append(manageUrl).append("?action=cancel\n\n");
        body.append("Các liên kết trên hết hạn vào giờ đặt bàn mới (")
                .append(DATE_TIME_FORMAT.format(reservation.getReservationTime()))
                .append("). Vui lòng không chia sẻ liên kết cho người khác.\n\n");
        body.append("Hẹn gặp bạn tại Phố Cổ!");
        return body.toString();
    }

    String buildRescheduledHtmlBody(TableReservationEntity reservation, String rawManageToken, Instant previousTime) {
        String manageUrl = manageUrl(rawManageToken);
        String when = capitalize(WEEKDAY_DATE_TIME_FORMAT.format(reservation.getReservationTime()));
        String previousRow = previousTime == null ? "" : """
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Giờ cũ</td><td style="padding:9px 12px;border:1px solid #E9E4DC;color:#7A6A58;text-decoration:line-through;">%s</td></tr>
                """.formatted(escapeHtml(capitalize(WEEKDAY_DATE_TIME_FORMAT.format(previousTime))));
        return htmlShell("Đã đổi giờ đặt bàn " + escapeHtml(reservation.getShortCode()), """
                      <p style="margin:0 0 12px;font-size:15px;line-height:1.6;">Chào <strong>%s</strong>,</p>
                      <p style="margin:0 0 18px;font-size:15px;line-height:1.6;">Đơn đặt bàn của bạn đã được <strong>đổi giờ thành công</strong>. Thông tin mới như sau:</p>
                      <table role="presentation" cellpadding="0" cellspacing="0" style="width:100%%;border-collapse:collapse;font-size:14px;">
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;width:34%%;">Mã đặt bàn</td><td style="padding:9px 12px;border:1px solid #E9E4DC;font-weight:700;">%s</td></tr>
                %s                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Giờ mới</td><td style="padding:9px 12px;border:1px solid #E9E4DC;font-weight:700;">%s (giờ Việt Nam)</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Bàn</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Số khách</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Địa chỉ</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Hotline</td><td style="padding:9px 12px;border:1px solid #E9E4DC;"><a href="tel:%s" style="color:#8C1D2C;text-decoration:none;font-weight:700;">%s</a></td></tr>
                      </table>
                      <p style="margin:18px 0 0;font-size:14px;line-height:1.6;">Nhà hàng giữ bàn tối đa <strong>15 phút</strong> kể từ giờ đặt mới. Nếu đến trễ hơn, bạn vui lòng gọi hotline để nhà hàng hỗ trợ.</p>
                      <p style="margin:12px 0 0;font-size:14px;line-height:1.6;">Liên kết quản lý cũ trong các email trước đã hết hiệu lực. Cần thay đổi tiếp, bạn dùng liên kết mới dưới đây <strong>trước giờ đặt bàn</strong>. Mở liên kết chỉ hiện trang xác nhận, chưa hủy ngay.</p>
                      <div style="margin:20px 0 6px;">
                        <a href="%s" style="display:inline-block;background:#8C1D2C;color:#FFFFFF;text-decoration:none;font-weight:700;font-size:14px;padding:12px 20px;border-radius:8px;margin:0 8px 10px 0;">Đổi giờ đặt bàn</a>
                        <a href="%s" style="display:inline-block;background:#FFFFFF;color:#B3261E;text-decoration:none;font-weight:700;font-size:14px;padding:11px 20px;border:1px solid #B3261E;border-radius:8px;margin:0 0 10px 0;">Hủy đặt bàn</a>
                      </div>
                      <p style="margin:10px 0 0;font-size:14px;line-height:1.7;">
                        <a href="%s" style="color:#8C1D2C;font-weight:700;">Chỉ đường trên Google Maps</a>
                        &nbsp;·&nbsp;
                        <a href="%s" style="color:#8C1D2C;font-weight:700;">Thêm vào lịch</a>
                      </p>
                      <p style="margin:18px 0 0;font-size:13px;line-height:1.6;color:#7A6A58;">Các liên kết quản lý hết hạn vào giờ đặt bàn mới (%s). Vui lòng không chia sẻ liên kết cho người khác.</p>
                      <p style="margin:16px 0 0;font-size:15px;">Hẹn gặp bạn tại Phố Cổ!</p>
                """.formatted(
                escapeHtml(reservation.getCustomerName()),
                escapeHtml(reservation.getShortCode()),
                previousRow,
                escapeHtml(when),
                escapeHtml(tableLabel(reservation)),
                reservation.getGuestCount(),
                escapeHtml(RESTAURANT_ADDRESS),
                HOTLINE,
                HOTLINE,
                escapeHtml(manageUrl + "?action=reschedule"),
                escapeHtml(manageUrl + "?action=cancel"),
                escapeHtml(MAPS_URL),
                escapeHtml(calendarUrl(reservation)),
                escapeHtml(DATE_TIME_FORMAT.format(reservation.getReservationTime()))));
    }

    String buildCancellationSubject(TableReservationEntity reservation) {
        return "[Phố Cổ] Đã hủy đặt bàn " + reservation.getShortCode()
                + " · " + DATE_TIME_FORMAT.format(reservation.getReservationTime());
    }

    String buildCancellationBody(TableReservationEntity reservation) {
        StringBuilder body = new StringBuilder();
        body.append("Chào ").append(reservation.getCustomerName()).append(",\n\n");
        body.append("Đơn đặt bàn ").append(reservation.getShortCode())
                .append(" tại ").append(RESTAURANT_NAME).append(" đã được hủy thành công:\n");
        body.append("- Thời gian đã đặt: ")
                .append(capitalize(WEEKDAY_DATE_TIME_FORMAT.format(reservation.getReservationTime())))
                .append(" (giờ Việt Nam)\n");
        body.append("- Bàn: ").append(tableLabel(reservation)).append("\n");
        body.append("- Số khách: ").append(reservation.getGuestCount()).append("\n");
        String reason = guestCancelReason(reservation);
        if (reason != null) {
            body.append("- Lý do hủy: ").append(reason).append("\n");
        }
        body.append("- Địa chỉ: ").append(RESTAURANT_ADDRESS).append("\n");
        body.append("- Hotline: ").append(HOTLINE).append("\n\n");
        body.append("Bàn đã được nhà hàng giải phóng và liên kết quản lý trong email trước "
                + "không còn hiệu lực. Nếu đây không phải yêu cầu của bạn, "
                + "vui lòng gọi hotline ").append(HOTLINE).append(" ngay để nhà hàng hỗ trợ.\n\n");
        body.append("Muốn đặt lại? Bạn đặt bàn mới tại: ").append(publicUrl).append("\n\n");
        body.append("Hẹn gặp bạn tại Phố Cổ vào dịp khác!");
        return body.toString();
    }

    String buildCancellationHtmlBody(TableReservationEntity reservation) {
        String when = capitalize(WEEKDAY_DATE_TIME_FORMAT.format(reservation.getReservationTime()));
        String reason = guestCancelReason(reservation);
        String reasonRow = reason == null ? "" : """
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Lý do hủy</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                """.formatted(escapeHtml(reason));
        return htmlShell("Đã hủy đặt bàn " + escapeHtml(reservation.getShortCode()), """
                      <p style="margin:0 0 12px;font-size:15px;line-height:1.6;">Chào <strong>%s</strong>,</p>
                      <p style="margin:0 0 18px;font-size:15px;line-height:1.6;">Đơn đặt bàn của bạn đã được <strong>hủy thành công</strong>. Thông tin đơn đã hủy như sau:</p>
                      <table role="presentation" cellpadding="0" cellspacing="0" style="width:100%%;border-collapse:collapse;font-size:14px;">
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;width:34%%;">Mã đặt bàn</td><td style="padding:9px 12px;border:1px solid #E9E4DC;font-weight:700;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Thời gian đã đặt</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s (giờ Việt Nam)</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Bàn</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Số khách</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                %s                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Địa chỉ</td><td style="padding:9px 12px;border:1px solid #E9E4DC;">%s</td></tr>
                        <tr><td style="padding:9px 12px;background:#F5F2EA;border:1px solid #E9E4DC;font-weight:700;">Hotline</td><td style="padding:9px 12px;border:1px solid #E9E4DC;"><a href="tel:%s" style="color:#8C1D2C;text-decoration:none;font-weight:700;">%s</a></td></tr>
                      </table>
                      <p style="margin:18px 0 0;font-size:14px;line-height:1.6;">Bàn đã được nhà hàng giải phóng và liên kết quản lý trong email trước không còn hiệu lực. Nếu đây không phải yêu cầu của bạn, vui lòng gọi hotline ngay để nhà hàng hỗ trợ.</p>
                      <div style="margin:20px 0 6px;">
                        <a href="%s" style="display:inline-block;background:#8C1D2C;color:#FFFFFF;text-decoration:none;font-weight:700;font-size:14px;padding:12px 20px;border-radius:8px;">Đặt bàn mới</a>
                      </div>
                      <p style="margin:16px 0 0;font-size:15px;">Hẹn gặp bạn tại Phố Cổ vào dịp khác!</p>
                """.formatted(
                escapeHtml(reservation.getCustomerName()),
                escapeHtml(reservation.getShortCode()),
                escapeHtml(when),
                escapeHtml(tableLabel(reservation)),
                reservation.getGuestCount(),
                reasonRow,
                escapeHtml(RESTAURANT_ADDRESS),
                HOTLINE,
                HOTLINE,
                escapeHtml(publicUrl)));
    }

    /** Guest-supplied cancel reason, hidden when it is only the system default. */
    private static String guestCancelReason(TableReservationEntity reservation) {
        String reason = reservation.getCancelReason();
        if (reason == null || reason.isBlank()
                || "Khách hủy qua link email".equals(reason.trim())) {
            return null;
        }
        return reason.trim();
    }

    private String htmlShell(String heading, String innerHtml) {
        return """
                <!DOCTYPE html>
                <html lang="vi">
                <head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1"></head>
                <body style="margin:0;padding:24px 12px;background:#F5F2EA;font-family:Arial,Helvetica,sans-serif;color:#2B2118;">
                  <div style="max-width:560px;margin:0 auto;background:#FFFFFF;border:1px solid #E9E4DC;border-radius:8px;overflow:hidden;">
                    <div style="background:#8C1D2C;color:#FFFFFF;padding:22px 28px;">
                      <div style="font-size:22px;font-weight:700;">Nhà hàng Phố Cổ</div>
                      <div style="font-size:14px;opacity:.9;margin-top:4px;">%s</div>
                    </div>
                    <div style="padding:24px 28px;">
                %s                    </div>
                  </div>
                </body>
                </html>
                """.formatted(heading, innerHtml);
    }

    /** Google Calendar template link; carries no manage token. */
    String calendarUrl(TableReservationEntity reservation) {
        Instant start = reservation.getReservationTime();
        Instant end = start.plusSeconds(2 * 60 * 60);
        String title = "Đặt bàn tại Nhà hàng Phố Cổ (" + reservation.getShortCode() + ")";
        String details = "Mã đặt bàn: " + reservation.getShortCode()
                + "\nBàn: " + tableLabel(reservation)
                + "\nSố khách: " + reservation.getGuestCount()
                + "\nHotline: " + HOTLINE
                + "\nNhà hàng giữ bàn tối đa 15 phút kể từ giờ đặt.";
        return "https://calendar.google.com/calendar/render?action=TEMPLATE"
                + "&text=" + urlEncode(title)
                + "&dates=" + CALENDAR_FORMAT.format(start) + "/" + CALENDAR_FORMAT.format(end)
                + "&details=" + urlEncode(details)
                + "&location=" + urlEncode(RESTAURANT_NAME + ", " + RESTAURANT_ADDRESS);
    }

    private String manageUrl(String rawManageToken) {
        return publicUrl + "/reservations/manage/" + rawManageToken;
    }

    private static String tableLabel(TableReservationEntity reservation) {
        return reservation.getTable() != null
                ? reservation.getTable().getTableNumber() : "sẽ được nhà hàng sắp xếp";
    }

    private static String capitalize(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    public static String maskEmail(String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        int at = trimmed.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String local = trimmed.substring(0, at);
        String domain = trimmed.substring(at + 1);
        String visible = local.length() <= 2 ? local.substring(0, 1) : local.substring(0, 2);
        return visible + "***@" + domain;
    }
}
