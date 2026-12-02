package com.restaurantos.service;

import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.enums.UserRole;
import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.CashShiftPayoutEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.CashShiftPayoutRepository;
import com.restaurantos.repository.CashShiftRepository;
import com.restaurantos.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Quản lý Ca thu ngân, Phiếu chi nội bộ & Đối soát chốt ca (UC_CASH_05).
 * - GET /current chỉ đọc (readOnly), KHÔNG tự tạo ca (MF-4).
 * - Đảm bảo tối đa 1 ca OPEN tại mọi thời điểm bằng PESSIMISTIC_WRITE + partial unique index (MF-2, MF-5).
 * - Chặn chi nội bộ vượt số dư tiền mặt khả dụng trong két (MF-1).
 * - Idempotency riêng biệt cho open (idempotency_key), payout (cash_shift_payouts.idempotency_key kèm kiểm tra amount/shiftId),
 *   và settle (settle_idempotency_key) (MF-5, MF-7).
 * - Kiểm tra quyền sở hữu ca (chủ ca hoặc quản lý có POS:CASH_SHIFT:APPROVE) (SF-9).
 * - Hỗ trợ đầy đủ luồng phê duyệt chênh lệch: OPEN -> PENDING_APPROVAL (khi thu ngân lệch két) -> CLOSED (quản lý approve) (SF-10).
 * - Công thức bất biến (số nguyên VND):
 *   expectedCash = openingCash + cashSales + depositCashCollected - totalPayouts == closingCashSystem
 *   cashSales = closingCashSystem - openingCash - depositCashCollected + totalPayouts (không clamp che lỗi — SF-12).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PosShiftService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final CashShiftRepository cashShiftRepository;
    private final CashShiftPayoutRepository payoutRepository;
    private final UserRepository userRepository;

    /**
     * MF-4: Lấy thông tin ca thu ngân hiện hành (CHỈ ĐỌC — không tự tạo ca).
     * Ưu tiên ca đang OPEN -> ca vừa chốt/chờ duyệt trong ngày hôm nay -> 404 nếu chưa mở ca nào hôm nay.
     */
    @Transactional(readOnly = true)
    public PosShiftDtos.CashShiftResponse getCurrentShift() {
        Optional<CashShiftEntity> openShift = cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN");
        if (openShift.isPresent()) {
            return toShiftResponse(openShift.get());
        }

        Instant startOfToday = LocalDate.now(RESTAURANT_ZONE).atStartOfDay(RESTAURANT_ZONE).toInstant();
        Optional<CashShiftEntity> latestShift = cashShiftRepository.findFirstByOrderByStartTimeDesc();
        if (latestShift.isPresent()
                && latestShift.get().getStartTime() != null
                && !latestShift.get().getStartTime().isBefore(startOfToday)) {
            return toShiftResponse(latestShift.get());
        }

        throw new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Chưa có ca thu ngân nào được mở hôm nay. Vui lòng mở ca mới trước khi giao dịch.");
    }

    /**
     * MF-2 & MF-5: Mở ca thu ngân mới tường minh.
     * - Kiểm tra replay theo idempotencyKey (trả 200 nếu khớp openingCash, 409 nếu tái dùng key khác openingCash).
     * - Khóa kiểm tra ca OPEN -> nếu đã có ca OPEN trả 409 CONFLICT (không lặng lẽ bỏ qua request).
     */
    @Transactional
    public PosShiftDtos.CashShiftResponse openNewShift(
            PosShiftDtos.OpenShiftRequest request,
            String headerIdempotencyKey,
            UUID authenticatedCashierId
    ) {
        UserEntity cashier = resolveAuthenticatedUser(authenticatedCashierId);

        long openingCash = request != null && request.openingCash() != null ? request.openingCash() : 0L;
        if (openingCash < 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số dư tiền mặt đầu ca không được âm.");
        }

        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey,
                request != null ? request.idempotencyKey() : null);

        if (idempotencyKey != null) {
            Optional<CashShiftEntity> replay = cashShiftRepository.findByIdempotencyKey(idempotencyKey);
            if (replay.isPresent()) {
                CashShiftEntity existing = replay.get();
                if (!Objects.equals(safeLong(existing.getOpeningCash()), openingCash)) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Khóa chống trùng lặp (idempotencyKey) đã được sử dụng để mở ca với số tiền đầu ca khác.");
                }
                return toShiftResponse(existing);
            }
        }

        List<CashShiftEntity> openShifts = cashShiftRepository.findByStatusOrderByStartTimeDescForUpdate("OPEN");
        if (!openShifts.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Đã có ca thu ngân đang mở (" + openShifts.get(0).getId()
                            + "). Vui lòng chốt ca hiện tại trước khi mở ca mới.");
        }

        // Kiểm tra lại replay sau khi lấy khóa phòng trường hợp 2 request mở ca đồng thời cùng key
        if (idempotencyKey != null) {
            Optional<CashShiftEntity> postLockReplay = cashShiftRepository.findByIdempotencyKey(idempotencyKey);
            if (postLockReplay.isPresent()) {
                return toShiftResponse(postLockReplay.get());
            }
        }

        Instant now = Instant.now();
        CashShiftEntity created = CashShiftEntity.builder()
                .id(UUID.randomUUID())
                .cashierId(cashier.getId())
                .startTime(now)
                .openingCash(openingCash)
                .closingCashSystem(openingCash)
                .depositCashCollected(0L)
                .totalPayouts(0L)
                .totalVietqrSales(0L)
                .totalCardSales(0L)
                .totalOrdersSettled(0)
                .discrepancy(0L)
                .status("OPEN")
                .notes(normalizeBlankToNull(request != null ? request.notes() : null))
                .idempotencyKey(idempotencyKey)
                .createdAt(now)
                .updatedAt(now)
                .build();
        CashShiftEntity saved = cashShiftRepository.save(created);
        log.info("Opened new POS cash shift id={} openingCash={}VND cashierId={}", saved.getId(), openingCash, cashier.getId());
        return toShiftResponse(saved);
    }

    /**
     * MF-1, MF-7 & SF-9: Ghi nhận phiếu chi tiền mặt nội bộ từ két ca đang mở.
     * - Kiểm tra replay idempotency trước và sau khi lock shift, validate khớp amount & shiftId (409 nếu lệch).
     * - Khóa bi quan dòng shift (`findByIdForUpdate`), kiểm tra quyền sở hữu ca (SF-9).
     * - Chặn chi vượt quá số dư tiền mặt dự kiến trong két (`amount > closingCashSystem` -> 400 BAD_REQUEST) (MF-1).
     */
    @Transactional
    public PosShiftDtos.CashShiftResponse recordInternalPayout(
            PosShiftDtos.RecordPayoutRequest request,
            String headerIdempotencyKey,
            UUID authenticatedCashierId
    ) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu phiếu chi không được để trống.");
        }
        UserEntity caller = resolveAuthenticatedUser(authenticatedCashierId);

        long amount = request.amount() != null ? request.amount() : 0L;
        if (amount <= 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số tiền chi nội bộ phải lớn hơn 0 VND.");
        }
        String note = normalizeBlankToNull(request.note());
        if (note == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bắt buộc nhập ghi chú lý do chi tiền nội bộ.");
        }

        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idempotencyKey == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khóa chống trùng lặp (idempotencyKey) không được để trống.");
        }

        Optional<PosShiftDtos.CashShiftResponse> preLockReplay = findPayoutIdempotentReplay(idempotencyKey, request.shiftId(), amount);
        if (preLockReplay.isPresent()) {
            return preLockReplay.get();
        }

        // Khóa bi quan dòng ca & kiểm tra quyền sở hữu (MF-1, MF-7, SF-9)
        CashShiftEntity shift = resolveAndLockOpenShiftForAction(request.shiftId(), caller);

        // Kiểm tra lại replay SAU khi giữ khóa shift để chống race 2 payout đồng thời cùng key
        Optional<PosShiftDtos.CashShiftResponse> postLockReplay = findPayoutIdempotentReplay(idempotencyKey, shift.getId(), amount);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get();
        }

        long currentSystemCash = safeLong(shift.getClosingCashSystem());
        if (amount > currentSystemCash) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số tiền chi nội bộ (" + amount + " VND) vượt quá số dư tiền mặt hiện có trong két (" + currentSystemCash + " VND).");
        }

        Instant now = Instant.now();
        CashShiftPayoutEntity payout = CashShiftPayoutEntity.builder()
                .id(UUID.randomUUID())
                .shiftId(shift.getId())
                .amount(amount)
                .note(note)
                .createdBy(caller.getId())
                .idempotencyKey(idempotencyKey)
                .createdAt(now)
                .build();
        payoutRepository.save(payout);

        long currentPayouts = safeLong(shift.getTotalPayouts());
        shift.setTotalPayouts(currentPayouts + amount);
        shift.setClosingCashSystem(currentSystemCash - amount);
        shift.setUpdatedAt(now);
        CashShiftEntity savedShift = cashShiftRepository.save(shift);

        log.info("Recorded internal cash payout shiftId={} amount={}VND remainingCash={}VND note={}",
                savedShift.getId(), amount, savedShift.getClosingCashSystem(), note);
        return toShiftResponse(savedShift);
    }

    /**
     * MF-3, MF-5, SF-9 & SF-10: Đối soát tiền mặt thực tế & Chốt kết ca thu ngân.
     * - Dùng cột settle_idempotency_key riêng (không ghi đè open idempotency_key).
     * - Khóa bi quan dòng shift (`findByIdForUpdate`), chặn double-settle (409).
     * - Kiểm tra quyền sở hữu ca (chủ ca hoặc Quản lý có POS:CASH_SHIFT:APPROVE).
     * - Khi discrepancy != 0 và người chốt không có quyền POS:CASH_SHIFT:APPROVE -> chuyển PENDING_APPROVAL chờ Quản lý duyệt.
     * - Khi khớp két (discrepancy == 0) hoặc Quản lý/Chủ quán tự chốt -> đóng thẳng CLOSED (kèm verifiedBy).
     */
    @Transactional
    public PosShiftDtos.CashShiftResponse settleShift(
            PosShiftDtos.SettleShiftRequest request,
            String headerIdempotencyKey,
            UUID authenticatedCashierId
    ) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu chốt ca không được để trống.");
        }
        UserEntity caller = resolveAuthenticatedUser(authenticatedCashierId);

        if (request.actualCountedCash() == null || request.actualCountedCash() < 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số tiền mặt kiểm đếm thực tế không được âm.");
        }

        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idempotencyKey == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khóa chống trùng lặp (idempotencyKey) không được để trống.");
        }

        Optional<PosShiftDtos.CashShiftResponse> preLockReplay = findSettleIdempotentReplay(
                idempotencyKey, request.shiftId(), request.actualCountedCash());
        if (preLockReplay.isPresent()) {
            return preLockReplay.get();
        }

        // Khóa bi quan dòng ca & kiểm tra quyền sở hữu (MF-3, SF-9)
        CashShiftEntity shift = resolveAndLockOpenShiftForAction(request.shiftId(), caller);

        // Kiểm tra lại replay SAU khi giữ khóa
        Optional<PosShiftDtos.CashShiftResponse> postLockReplay = findSettleIdempotentReplay(
                idempotencyKey, shift.getId(), request.actualCountedCash());
        if (postLockReplay.isPresent()) {
            return postLockReplay.get();
        }

        long expectedCash = safeLong(shift.getClosingCashSystem());
        long actualCash = request.actualCountedCash();
        long discrepancy = actualCash - expectedCash;
        String reason = normalizeBlankToNull(request.discrepancyReason());

        if (discrepancy != 0L && reason == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số tiền mặt thực tế đang lệch " + discrepancy + " VND so với dự kiến — bắt buộc nhập lý do giải trình.");
        }

        boolean callerCanApprove = resolveUserRole(caller).hasPermission(Permission.POS_CASH_SHIFT_APPROVE);
        String nextStatus = (discrepancy != 0L && !callerCanApprove) ? "PENDING_APPROVAL" : "CLOSED";

        Instant now = Instant.now();
        shift.setClosingCashActual(actualCash);
        shift.setDiscrepancy(discrepancy);
        shift.setDiscrepancyReason(reason);
        shift.setStatus(nextStatus);
        shift.setEndTime(now);
        shift.setSettleIdempotencyKey(idempotencyKey);
        if ("CLOSED".equals(nextStatus) && callerCanApprove) {
            shift.setVerifiedBy(caller.getId());
        }
        shift.setUpdatedAt(now);
        CashShiftEntity saved = cashShiftRepository.save(shift);

        log.info("Settled POS cash shift id={} status={} expected={}VND actual={}VND discrepancy={}VND",
                saved.getId(), nextStatus, expectedCash, actualCash, discrepancy);
        return toShiftResponse(saved);
    }

    /**
     * SF-10: Quản lý / Chủ quán kiểm toán và ký duyệt đóng ca có chênh lệch (PENDING_APPROVAL -> CLOSED).
     */
    @Transactional
    public PosShiftDtos.CashShiftResponse approveShift(UUID shiftId, String approvalNote, UUID authenticatedApproverId) {
        UserEntity approver = resolveAuthenticatedUser(authenticatedApproverId);
        if (!resolveUserRole(approver).hasPermission(Permission.POS_CASH_SHIFT_APPROVE)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Bạn không có quyền phê duyệt đóng ca thu ngân (POS:CASH_SHIFT:APPROVE).");
        }

        CashShiftEntity shift = cashShiftRepository.findByIdForUpdate(shiftId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy ca thu ngân: " + shiftId));

        if (!"PENDING_APPROVAL".equalsIgnoreCase(shift.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể phê duyệt ca đang ở trạng thái PENDING_APPROVAL (trạng thái hiện tại: " + shift.getStatus() + ").");
        }

        Instant now = Instant.now();
        shift.setStatus("CLOSED");
        shift.setVerifiedBy(approver.getId());
        String trimmedNote = normalizeBlankToNull(approvalNote);
        if (trimmedNote != null) {
            String prevNotes = normalizeBlankToNull(shift.getNotes());
            shift.setNotes(prevNotes != null ? prevNotes + " | Duyệt chốt ca: " + trimmedNote : "Duyệt chốt ca: " + trimmedNote);
        }
        shift.setUpdatedAt(now);
        CashShiftEntity saved = cashShiftRepository.save(shift);

        log.info("Approved POS cash shift id={} by approverId={}", saved.getId(), approver.getId());
        return toShiftResponse(saved);
    }

    private Optional<PosShiftDtos.CashShiftResponse> findPayoutIdempotentReplay(
            String idempotencyKey,
            UUID requestedShiftId,
            long requestedAmount
    ) {
        Optional<CashShiftPayoutEntity> replayOpt = payoutRepository.findByIdempotencyKey(idempotencyKey);
        if (replayOpt.isEmpty()) {
            return Optional.empty();
        }
        CashShiftPayoutEntity existing = replayOpt.get();
        if (!Objects.equals(existing.getAmount(), requestedAmount)
                || (requestedShiftId != null && !Objects.equals(existing.getShiftId(), requestedShiftId))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Khóa chống trùng lặp (idempotencyKey) đã được sử dụng cho phiếu chi khác (số tiền hoặc ca không khớp).");
        }
        CashShiftEntity shift = cashShiftRepository.findById(existing.getShiftId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca thu ngân."));
        return Optional.of(toShiftResponse(shift));
    }

    private Optional<PosShiftDtos.CashShiftResponse> findSettleIdempotentReplay(
            String idempotencyKey,
            UUID requestedShiftId,
            long requestedActualCash
    ) {
        Optional<CashShiftEntity> replayOpt = cashShiftRepository.findBySettleIdempotencyKey(idempotencyKey);
        if (replayOpt.isEmpty()) {
            return Optional.empty();
        }
        CashShiftEntity existing = replayOpt.get();
        if ((requestedShiftId != null && !Objects.equals(existing.getId(), requestedShiftId))
                || !Objects.equals(existing.getClosingCashActual(), requestedActualCash)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Khóa chống trùng lặp (idempotencyKey) đã được sử dụng cho thao tác chốt ca khác.");
        }
        return Optional.of(toShiftResponse(existing));
    }

    private CashShiftEntity resolveAndLockOpenShiftForAction(UUID requestedShiftId, UserEntity caller) {
        CashShiftEntity shift;
        if (requestedShiftId != null) {
            shift = cashShiftRepository.findByIdForUpdate(requestedShiftId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Không tìm thấy ca thu ngân: " + requestedShiftId));
        } else {
            shift = cashShiftRepository.findByStatusOrderByStartTimeDescForUpdate("OPEN")
                    .stream()
                    .findFirst()
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.CONFLICT, "Hiện không có ca thu ngân nào đang mở."));
        }

        if (!"OPEN".equalsIgnoreCase(shift.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ca thu ngân này đã đóng (" + shift.getStatus() + "), không thể tiếp tục thao tác.");
        }

        // SF-9: Kiểm tra quyền sở hữu ca (chỉ chủ ca hoặc Quản lý có POS:CASH_SHIFT:APPROVE)
        boolean isOwnerOfShift = Objects.equals(shift.getCashierId(), caller.getId());
        boolean isShiftApprover = resolveUserRole(caller).hasPermission(Permission.POS_CASH_SHIFT_APPROVE);
        if (!isOwnerOfShift && !isShiftApprover) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bạn không có quyền ghi chi hoặc chốt ca thu ngân thuộc về nhân sự khác.");
        }

        return shift;
    }

    private PosShiftDtos.CashShiftResponse toShiftResponse(CashShiftEntity shift) {
        List<CashShiftPayoutEntity> payouts = payoutRepository.findByShiftIdOrderByCreatedAtDesc(shift.getId());

        Set<UUID> userIds = payouts.stream().map(CashShiftPayoutEntity::getCreatedBy).collect(Collectors.toSet());
        if (shift.getCashierId() != null) {
            userIds.add(shift.getCashierId());
        }
        if (shift.getVerifiedBy() != null) {
            userIds.add(shift.getVerifiedBy());
        }
        Map<UUID, String> userNameById = userIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(userIds).stream()
                        .collect(Collectors.toMap(UserEntity::getId, UserEntity::getFullName, (a, b) -> a));

        String cashierName = shift.getCashierId() != null
                ? userNameById.getOrDefault(shift.getCashierId(), "Thu ngân")
                : "Thu ngân";
        String verifiedByName = shift.getVerifiedBy() != null
                ? userNameById.getOrDefault(shift.getVerifiedBy(), "Quản lý")
                : null;

        long openingCash = safeLong(shift.getOpeningCash());
        long depositCash = safeLong(shift.getDepositCashCollected());
        long totalPayouts = safeLong(shift.getTotalPayouts());
        long expectedCash = safeLong(shift.getClosingCashSystem());
        // SF-12: Không clamp ở 0 để không che giấu bất thường kế toán nếu có
        long cashSales = expectedCash - openingCash - depositCash + totalPayouts;
        long vietqrSales = safeLong(shift.getTotalVietqrSales());
        long cardSales = safeLong(shift.getTotalCardSales());
        long qrAndCardSales = vietqrSales + cardSales;
        long totalRevenue = cashSales + qrAndCardSales;
        int totalOrdersSettled = shift.getTotalOrdersSettled() != null ? shift.getTotalOrdersSettled() : 0;

        List<PosShiftDtos.CashPayoutResponse> payoutDtos = payouts.stream()
                .map(p -> new PosShiftDtos.CashPayoutResponse(
                        p.getId(),
                        p.getShiftId(),
                        p.getAmount(),
                        p.getNote(),
                        userNameById.getOrDefault(p.getCreatedBy(), cashierName),
                        p.getIdempotencyKey(),
                        p.getCreatedAt()
                ))
                .toList();

        return new PosShiftDtos.CashShiftResponse(
                shift.getId(),
                shift.getCashierId(),
                cashierName,
                shift.getStartTime(),
                shift.getEndTime(),
                openingCash,
                cashSales,
                depositCash,
                totalPayouts,
                expectedCash,
                vietqrSales,
                cardSales,
                qrAndCardSales,
                totalOrdersSettled,
                totalRevenue,
                shift.getClosingCashActual(),
                shift.getDiscrepancy(),
                shift.getDiscrepancyReason(),
                shift.getStatus(),
                shift.getVerifiedBy(),
                verifiedByName,
                shift.getNotes(),
                payoutDtos
        );
    }

    private UserEntity resolveAuthenticatedUser(UUID authenticatedUserId) {
        if (authenticatedUserId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không xác định được tài khoản đang đăng nhập.");
        }
        return userRepository.findById(authenticatedUserId)
                .filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Tài khoản không tồn tại hoặc đã bị khóa."));
    }

    private UserRole resolveUserRole(UserEntity user) {
        String code = user.getRole() != null ? user.getRole().getCode() : "CASHIER";
        return UserRole.fromCode(code).orElse(UserRole.CASHIER);
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String h = normalizeBlankToNull(headerKey);
        return h != null ? h : normalizeBlankToNull(bodyKey);
    }

    private String normalizeBlankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private long safeLong(Long value) {
        return value != null ? value : 0L;
    }
}
