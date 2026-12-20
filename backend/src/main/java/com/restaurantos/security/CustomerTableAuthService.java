package com.restaurantos.security;

import com.restaurantos.common.enums.Permission;
import com.restaurantos.entity.OrderTableEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.enums.TableStatus;
import com.restaurantos.repository.OrderTableRepository;
import com.restaurantos.repository.TableRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Xác thực quyền truy cập cho cả 2 đối tượng dùng chung luồng gọi món:
 * 1. Nhân sự nội bộ (Staff JWT) có Permission tương ứng.
 * 2. Khách hàng tại bàn (Customer) mang header X-Table-Token khớp với restaurant_tables.qr_code_token.
 */
@Service
public class CustomerTableAuthService {

    /**
     * Allow-list trạng thái bàn cho phép Khách hàng gửi đơn / thao tác giỏ hàng nhóm.
     * Chỉ khi nhân viên đã MỞ BÀN (SERVING, gồm cả bàn đã check-in đặt trước) khách mới được gọi món;
     * VACANT / RESERVED / CLEANING / BILLING đều bị chặn để tránh đặt món phá từ xa bằng ảnh QR.
     */
    private static final Set<TableStatus> ORDERABLE_TABLE_STATUSES = EnumSet.of(TableStatus.SERVING);

    /**
     * Trạng thái bàn cho phép khách dùng các chức năng hỗ trợ tại bàn (gọi nhân viên...).
     */
    private static final Set<TableStatus> ASSISTABLE_TABLE_STATUSES =
            EnumSet.of(TableStatus.SERVING, TableStatus.BILLING);

    private final TableRepository tableRepository;
    private final ObjectProvider<OrderTableRepository> orderTableRepositoryProvider;

    public CustomerTableAuthService(TableRepository tableRepository) {
        this(tableRepository, null);
    }

    @Autowired
    public CustomerTableAuthService(
            TableRepository tableRepository,
            ObjectProvider<OrderTableRepository> orderTableRepositoryProvider) {
        this.tableRepository = tableRepository;
        this.orderTableRepositoryProvider = orderTableRepositoryProvider;
    }

    public void verifyCanCreateOrder(String rawTableId, String tableToken, Authentication auth) {
        if (hasAuthority(auth, Permission.ORDER_CREATE_APPEND_EXECUTE.getAuthority())) {
            return;
        }

        UUID tableId = parseUuid(rawTableId);
        TableEntity table = verifyTableToken(tableId, tableToken);

        TableStatus currentStatus = parseTableStatus(table.getStatus());
        if (currentStatus == null || !ORDERABLE_TABLE_STATUSES.contains(currentStatus)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, notOpenMessage(currentStatus, true));
        }
    }

    /**
     * Chặn khách dùng chức năng hỗ trợ tại bàn (gọi nhân viên) khi bàn chưa được mở / đang dọn / đã đặt trước.
     */
    public void verifyTableOpenForAssistance(TableEntity table) {
        TableStatus currentStatus = parseTableStatus(table.getStatus());
        if (currentStatus == null || !ASSISTABLE_TABLE_STATUSES.contains(currentStatus)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, notOpenMessage(currentStatus, false));
        }
    }

    /**
     * Dùng cho kênh STOMP SEND của khách: token hợp lệ VÀ bàn đã được nhân viên mở (SERVING).
     */
    public boolean isValidTableTokenForOrdering(UUID tableId, String tableToken) {
        if (tableId == null || tableToken == null || tableToken.isBlank()) {
            return false;
        }
        return tableRepository.findById(tableId)
                .filter(t -> t.getQrCodeToken() != null && t.getQrCodeToken().equals(tableToken.trim()))
                .map(t -> ORDERABLE_TABLE_STATUSES.contains(parseTableStatus(t.getStatus())))
                .orElse(false);
    }

    private String notOpenMessage(TableStatus status, boolean forOrdering) {
        if (status == TableStatus.CLEANING) {
            return "Bàn đang được dọn dẹp, vui lòng đợi trong giây lát hoặc liên hệ nhân viên phục vụ.";
        }
        if (status == TableStatus.RESERVED) {
            return "Bàn này đã được đặt trước. Vui lòng liên hệ nhân viên để làm thủ tục nhận bàn.";
        }
        if (status == TableStatus.BILLING && forOrdering) {
            return "Bàn đang trong quá trình thanh toán, không thể gọi thêm món. Vui lòng liên hệ nhân viên phục vụ.";
        }
        return "Bàn chưa được mở, vui lòng liên hệ nhân viên phục vụ.";
    }

    public void verifyCanViewOrder(UUID orderTableId, String tableToken, Authentication auth) {
        if (hasAuthority(auth, Permission.ORDER_ACTIVE_VIEW.getAuthority())) {
            return;
        }
        if (tableToken == null || tableToken.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Yêu cầu đăng nhập nhân sự hoặc mã QR bàn hợp lệ (X-Table-Token)");
        }
        String trimmedToken = tableToken.trim();
        TableEntity table = tableRepository.findById(orderTableId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bàn không tồn tại"));

        if (table.getQrCodeToken() != null && table.getQrCodeToken().equals(trimmedToken)) {
            return;
        }

        // Nếu bàn nằm trong nhóm bàn gộp active (order_tables), cho phép token của bất kỳ bàn thành viên nào trong nhóm xem đơn chung
        if (isTokenInSameMergedGroup(orderTableId, trimmedToken)) {
            return;
        }

        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Mã QR bàn (X-Table-Token) không hợp lệ hoặc không khớp với bàn này");
    }

    private boolean isTokenInSameMergedGroup(UUID orderTableId, String trimmedToken) {
        if (orderTableRepositoryProvider == null || orderTableId == null) {
            return false;
        }
        OrderTableRepository orderTableRepo = orderTableRepositoryProvider.getIfAvailable();
        if (orderTableRepo == null) {
            return false;
        }
        Optional<OrderTableEntity> activeLink = orderTableRepo.findByTableIdAndIsActiveTrue(orderTableId);
        if (activeLink.isEmpty() || activeLink.get().getOrderId() == null) {
            return false;
        }
        List<UUID> groupTableIds = orderTableRepo.findByOrderIdAndIsActiveTrue(activeLink.get().getOrderId())
                .stream()
                .map(OrderTableEntity::getTableId)
                .filter(Objects::nonNull)
                .toList();
        if (groupTableIds.size() <= 1) {
            return false;
        }
        return tableRepository.findAllById(groupTableIds).stream()
                .anyMatch(t -> t.getQrCodeToken() != null && t.getQrCodeToken().equals(trimmedToken));
    }

    public boolean isValidTableToken(UUID tableId, String tableToken) {
        if (tableId == null || tableToken == null || tableToken.isBlank()) {
            return false;
        }
        return tableRepository.findById(tableId)
                .map(t -> t.getQrCodeToken() != null && t.getQrCodeToken().equals(tableToken.trim()))
                .orElse(false);
    }

    public boolean isValidAnyTableToken(String tableToken) {
        if (tableToken == null || tableToken.isBlank()) {
            return false;
        }
        return tableRepository.existsByQrCodeToken(tableToken.trim());
    }

    private TableStatus parseTableStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return TableStatus.valueOf(rawStatus.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private TableEntity verifyTableToken(UUID tableId, String tableToken) {
        if (tableToken == null || tableToken.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Yêu cầu đăng nhập nhân sự hoặc mã QR bàn hợp lệ (X-Table-Token)");
        }

        TableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bàn không tồn tại"));

        if (table.getQrCodeToken() == null || !table.getQrCodeToken().equals(tableToken.trim())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Mã QR bàn (X-Table-Token) không hợp lệ hoặc không khớp với bàn này");
        }
        return table;
    }

    private boolean hasAuthority(Authentication auth, String authority) {
        if (auth == null || !auth.isAuthenticated()) {
            return false;
        }
        return auth.getAuthorities().stream()
                .anyMatch(a -> authority.equals(a.getAuthority()));
    }

    private UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tableId không hợp lệ: " + raw);
        }
    }
}
