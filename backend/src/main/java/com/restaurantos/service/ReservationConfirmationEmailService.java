package com.restaurantos.service;

import com.restaurantos.entity.TableReservationEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Sends the reservation confirmation email with cancel / reschedule links.
 *
 * Configuration comes only from environment variables (see application.yml):
 * MAIL_ENABLED, MAIL_FROM, SMTP_HOST, SMTP_PORT, SMTP_USERNAME,
 * SMTP_PASSWORD and APP_PUBLIC_URL. When mail is disabled or not fully
 * configured the service runs in simulated mode: it logs that a message
 * would have been sent (masked recipient + short code only, never the
 * manage token or the full message body) and sends nothing.
 */
@Slf4j
@Service
public class ReservationConfirmationEmailService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(RESTAURANT_ZONE);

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
        String email = reservation.getCustomerEmail();
        if (email == null || email.isBlank()) {
            return false;
        }
        JavaMailSender sender = mailSenderProvider == null ? null : mailSenderProvider.getIfAvailable();
        if (!enabled || from.isBlank() || smtpHost.isBlank() || sender == null) {
            log.info("Simulated reservation confirmation email (mail disabled or not configured): "
                            + "to={} shortCode={} reservationId={}",
                    maskEmail(email), reservation.getShortCode(), reservation.getId());
            return false;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email.trim());
        message.setSubject(buildSubject(reservation));
        message.setText(buildBody(reservation, rawManageToken));
        sender.send(message);
        log.info("Sent reservation confirmation email: to={} shortCode={} reservationId={}",
                maskEmail(email), reservation.getShortCode(), reservation.getId());
        return true;
    }

    String buildSubject(TableReservationEntity reservation) {
        return "[Phố Cổ] Xác nhận đặt bàn " + reservation.getShortCode();
    }

    String buildBody(TableReservationEntity reservation, String rawManageToken) {
        String tableNumber = reservation.getTable() != null
                ? reservation.getTable().getTableNumber() : "sẽ được nhà hàng sắp xếp";
        String manageUrl = publicUrl + "/reservations/manage/" + rawManageToken;
        StringBuilder body = new StringBuilder();
        body.append("Kính chào ").append(reservation.getCustomerName()).append(",\n\n");
        body.append("Nhà hàng Phố Cổ xác nhận đơn đặt bàn của quý khách:\n");
        body.append("- Mã đặt bàn: ").append(reservation.getShortCode()).append("\n");
        body.append("- Thời gian: ").append(DATE_TIME_FORMAT.format(reservation.getReservationTime()))
                .append(" (giờ Việt Nam)\n");
        body.append("- Bàn: ").append(tableNumber).append("\n");
        body.append("- Số khách: ").append(reservation.getGuestCount()).append("\n\n");
        body.append("Nếu cần thay đổi, quý khách dùng các liên kết sau (không cần đăng nhập):\n");
        body.append("- Đổi giờ đặt bàn: ").append(manageUrl).append("?action=reschedule\n");
        body.append("- Hủy đặt bàn: ").append(manageUrl).append("?action=cancel\n\n");
        if (reservation.getManageTokenExpiresAt() != null) {
            body.append("Các liên kết trên có hiệu lực đến ")
                    .append(DATE_TIME_FORMAT.format(reservation.getManageTokenExpiresAt()))
                    .append(". Vui lòng không chia sẻ liên kết cho người khác.\n\n");
        }
        body.append("Hẹn gặp quý khách tại Phố Cổ!");
        return body.toString();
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
