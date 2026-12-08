package com.restaurantos.service;

import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.enums.UserRole;
import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.CashShiftPayoutEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.CashShiftPayoutRepository;
import com.restaurantos.repository.CashShiftRepository;
import com.restaurantos.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Quản lý Ca thu ngân, Phiếu chi khẩn cấp (Petty Cash) & Đối soát chốt ca (UC_CASH_05, UC_MGR_01, UC_MGR_06).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PosShiftService {

    public static final String MANAGER_SHIFTS_TOPIC = "/topic/manager/shifts";
    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final CashShiftRepository cashShiftRepository;
    private final CashShiftPayoutRepository payoutRepository;
    private final UserRepository userRepository;
    private final AdminAuditLogRepository auditLogRepository;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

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

    @Transactional(readOnly = true)
    public List<PosShiftDtos.CashShiftResponse> getShiftHistory() {
        return cashShiftRepository.findTop30ByOrderByStartTimeDesc().stream()
                .map(this::toShiftResponse)
                .toList();
    }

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

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("CASH_SHIFT_OPENED")
                .targetType("CASH_SHIFT")
                .targetId(saved.getId())
                .actorId(cashier.getId())
                .reason("Mở ca thu ngân - quỹ đầu ca " + openingCash + " VND")
                .createdAt(now)
                .build());

        publishShiftEventAfterCommit("SHIFT_OPENED", saved.getId(), saved.getStatus());
        log.info("Opened new POS cash shift id={} openingCash={}VND cashierId={}", saved.getId(), openingCash, cashier.getId());
        return toShiftResponse(saved);
    }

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

        CashShiftEntity shift = resolveAndLockOpenShiftForAction(request.shiftId(), caller);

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
        String receiptImg = normalizeBlankToNull(request.receiptImageUrl());
        boolean canApprovePettyCash = resolveUserRole(caller).hasPermission(Permission.POS_PETTY_CASH_APPROVE);

        CashShiftPayoutEntity payout = CashShiftPayoutEntity.builder()
                .id(UUID.randomUUID())
                .shiftId(shift.getId())
                .amount(amount)
                .note(note)
                .spenderName(normalizeBlankToNull(request.spenderName()) != null
                        ? request.spenderName().trim()
                        : caller.getFullName())
                .receiptStatus(receiptImg != null ? "RECEIPT_ATTACHED" : "PENDING_RECEIPT")
                .receiptImageUrl(receiptImg)
                .approvedBy(canApprovePettyCash ? caller.getId() : null)
                .createdBy(caller.getId())
                .idempotencyKey(idempotencyKey)
                .createdAt(now)
                .updatedAt(now)
                .build();
        payoutRepository.save(payout);

        long currentPayouts = safeLong(shift.getTotalPayouts());
        shift.setTotalPayouts(currentPayouts + amount);
        shift.setClosingCashSystem(currentSystemCash - amount);
        shift.setUpdatedAt(now);
        CashShiftEntity savedShift = cashShiftRepository.save(shift);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PETTY_CASH_PAYOUT")
                .targetType("CASH_SHIFT_PAYOUT")
                .targetId(payout.getId())
                .actorId(caller.getId())
                .approverId(canApprovePettyCash ? caller.getId() : null)
                .reason(note + " (" + amount + " VND)")
                .createdAt(now)
                .build());

        publishShiftEventAfterCommit("PAYOUT_RECORDED", savedShift.getId(), savedShift.getStatus());
        log.info("Recorded internal cash payout shiftId={} amount={}VND remainingCash={}VND note={}",
                savedShift.getId(), amount, savedShift.getClosingCashSystem(), note);
        return toShiftResponse(savedShift);
    }

    /**
     * UC_MGR_06: Hoàn ứng & đính kèm hóa đơn bán lẻ sau khi mua khẩn cấp bằng tiền két.
     * Nếu actualSpentAmount < amount đã tạm ứng, phần tiền dư được hoàn lại vào két (closingCashSystem).
     */
    @Transactional
    public PosShiftDtos.CashShiftResponse reconcilePayout(
            UUID payoutId,
            PosShiftDtos.ReconcilePayoutRequest request,
            UUID authenticatedUserId
    ) {
        if (request == null || request.actualSpentAmount() == null || request.actualSpentAmount() < 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số tiền thực chi không hợp lệ.");
        }
        UserEntity caller = resolveAuthenticatedUser(authenticatedUserId);

        CashShiftPayoutEntity payout = payoutRepository.findById(payoutId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy phiếu chi: " + payoutId));

        CashShiftEntity shift = resolveAndLockOpenShiftForAction(payout.getShiftId(), caller);

        long advanceAmount = safeLong(payout.getAmount());
        long previousEffective = payout.getActualSpentAmount() != null ? payout.getActualSpentAmount() : advanceAmount;
        long newActual = request.actualSpentAmount();
        if (newActual > advanceAmount) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số tiền thực chi (" + newActual + " VND) không được vượt quá số tiền tạm ứng (" + advanceAmount + " VND). Hãy tạo phiếu chi bổ sung nếu thiếu.");
        }

        long delta = newActual - previousEffective; // âm nếu hoàn tiền dư về két
        Instant now = Instant.now();

        payout.setActualSpentAmount(newActual);
        if (normalizeBlankToNull(request.receiptImageUrl()) != null) {
            payout.setReceiptImageUrl(request.receiptImageUrl().trim());
        }
        payout.setReceiptStatus(normalizeBlankToNull(request.receiptStatus()) != null
                ? request.receiptStatus().trim().toUpperCase()
                : "RECONCILED");
        if (payout.getApprovedBy() == null && resolveUserRole(caller).hasPermission(Permission.POS_PETTY_CASH_APPROVE)) {
            payout.setApprovedBy(caller.getId());
        }
        payout.setUpdatedAt(now);
        payoutRepository.save(payout);

        if (delta != 0L) {
            shift.setTotalPayouts(Math.max(0L, safeLong(shift.getTotalPayouts()) + delta));
            shift.setClosingCashSystem(Math.max(0L, safeLong(shift.getClosingCashSystem()) - delta));
            shift.setUpdatedAt(now);
            cashShiftRepository.save(shift);
        }

        publishShiftEventAfterCommit("PAYOUT_RECONCILED", shift.getId(), shift.getStatus());
        return toShiftResponse(shift);
    }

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

        CashShiftEntity shift = resolveAndLockOpenShiftForAction(request.shiftId(), caller);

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

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("CASH_SHIFT_SETTLED")
                .targetType("CASH_SHIFT")
                .targetId(saved.getId())
                .actorId(caller.getId())
                .approverId("CLOSED".equals(nextStatus) && callerCanApprove ? caller.getId() : null)
                .reason(reason != null ? reason : "Khớp két 100% (" + actualCash + " VND)")
                .createdAt(now)
                .build());

        publishShiftEventAfterCommit("SHIFT_SETTLED", saved.getId(), saved.getStatus());
        log.info("Settled POS cash shift id={} status={} expected={}VND actual={}VND discrepancy={}VND",
                saved.getId(), nextStatus, expectedCash, actualCash, discrepancy);
        return toShiftResponse(saved);
    }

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

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("CASH_SHIFT_APPROVED")
                .targetType("CASH_SHIFT")
                .targetId(saved.getId())
                .actorId(shift.getCashierId())
                .approverId(approver.getId())
                .reason(trimmedNote != null ? trimmedNote : "Phê duyệt biên bản chênh lệch két")
                .createdAt(now)
                .build());

        publishShiftEventAfterCommit("SHIFT_APPROVED", saved.getId(), saved.getStatus());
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

        boolean isOwnerOfShift = Objects.equals(shift.getCashierId(), caller.getId());
        boolean isShiftApprover = resolveUserRole(caller).hasPermission(Permission.POS_CASH_SHIFT_APPROVE)
                || resolveUserRole(caller).hasPermission(Permission.POS_PETTY_CASH_APPROVE);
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
        payouts.stream().map(CashShiftPayoutEntity::getApprovedBy).filter(Objects::nonNull).forEach(userIds::add);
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
                        p.getActualSpentAmount(),
                        p.getNote(),
                        p.getSpenderName() != null ? p.getSpenderName() : userNameById.getOrDefault(p.getCreatedBy(), cashierName),
                        p.getReceiptStatus() != null ? p.getReceiptStatus() : "PENDING_RECEIPT",
                        p.getReceiptImageUrl(),
                        p.getApprovedBy() != null ? userNameById.getOrDefault(p.getApprovedBy(), "Quản lý") : null,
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

    private void publishShiftEventAfterCommit(String eventType, UUID shiftId, String status) {
        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template == null) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("shiftId", shiftId);
        payload.put("status", status);
        payload.put("timestamp", Instant.now());

        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    template.convertAndSend(MANAGER_SHIFTS_TOPIC, payload);
                }
            });
        } else {
            template.convertAndSend(MANAGER_SHIFTS_TOPIC, payload);
        }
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
