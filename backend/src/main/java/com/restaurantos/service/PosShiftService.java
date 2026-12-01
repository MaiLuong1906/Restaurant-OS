package com.restaurantos.service;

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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Quản lý Ca thu ngân, Phiếu chi nội bộ & Đối soát chốt ca (UC_CASH_05).
 * Công thức bất biến (số nguyên VND):
 *   expectedCash = openingCash + cashSales + depositCashCollected - totalPayouts == closingCashSystem
 *   discrepancy = actualCountedCash - expectedCash
 *   Nếu discrepancy != 0 -> BẮT BUỘC có discrepancyReason.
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
     * Lấy ca thu ngân hiện hành (ưu tiên ca đang OPEN; nếu chưa có ca nào hôm nay thì tự mở ca mới).
     */
    @Transactional
    public PosShiftDtos.CashShiftResponse getOrCreateCurrentShift(UUID authenticatedCashierId) {
        Optional<CashShiftEntity> openShift = cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN");
        if (openShift.isPresent()) {
            return toShiftResponse(openShift.get());
        }

        // Nếu đã có ca vừa chốt trong ngày hôm nay -> trả về để thu ngân xem kết quả chốt sổ & bấm mở ca mới nếu muốn
        Instant startOfToday = LocalDate.now(RESTAURANT_ZONE).atStartOfDay(RESTAURANT_ZONE).toInstant();
        Optional<CashShiftEntity> latestShift = cashShiftRepository.findFirstByOrderByStartTimeDesc();
        if (latestShift.isPresent()
                && latestShift.get().getStartTime() != null
                && !latestShift.get().getStartTime().isBefore(startOfToday)) {
            return toShiftResponse(latestShift.get());
        }

        // Tự động mở ca làm việc mới cho ngày mới (openingCash = 0 VND)
        UUID cashierId = resolveCashierId(authenticatedCashierId);
        Instant now = Instant.now();
        CashShiftEntity created = CashShiftEntity.builder()
                .id(UUID.randomUUID())
                .cashierId(cashierId)
                .startTime(now)
                .openingCash(0L)
                .closingCashSystem(0L)
                .depositCashCollected(0L)
                .totalPayouts(0L)
                .totalVietqrSales(0L)
                .totalCardSales(0L)
                .totalOrdersSettled(0)
                .discrepancy(0L)
                .status("OPEN")
                .createdAt(now)
                .updatedAt(now)
                .build();
        CashShiftEntity saved = cashShiftRepository.save(created);
        log.info("Auto-opened new POS cash shift id={} cashierId={}", saved.getId(), cashierId);
        return toShiftResponse(saved);
    }

    /**
     * Mở một ca thu ngân mới (sau khi ca trước đã CLOSED).
     */
    @Transactional
    public PosShiftDtos.CashShiftResponse openNewShift(
            PosShiftDtos.OpenShiftRequest request,
            String headerIdempotencyKey,
            UUID authenticatedCashierId
    ) {
        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey,
                request != null ? request.idempotencyKey() : null);

        Optional<CashShiftEntity> existingOpen = cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN");
        if (existingOpen.isPresent()) {
            return toShiftResponse(existingOpen.get());
        }

        long openingCash = request != null && request.openingCash() != null ? request.openingCash() : 0L;
        if (openingCash < 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số dư tiền mặt đầu ca không được âm.");
        }

        UUID cashierId = resolveCashierId(authenticatedCashierId);
        Instant now = Instant.now();
        CashShiftEntity created = CashShiftEntity.builder()
                .id(UUID.randomUUID())
                .cashierId(cashierId)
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
        log.info("Opened new POS cash shift id={} openingCash={}VND cashierId={}", saved.getId(), openingCash, cashierId);
        return toShiftResponse(saved);
    }

    /**
     * Ghi nhận phiếu chi tiền mặt nội bộ từ két ca đang mở (Idempotent).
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
        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idempotencyKey != null) {
            Optional<CashShiftPayoutEntity> replay = payoutRepository.findByIdempotencyKey(idempotencyKey);
            if (replay.isPresent()) {
                CashShiftEntity shift = cashShiftRepository.findById(replay.get().getShiftId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca thu ngân."));
                return toShiftResponse(shift);
            }
        }

        long amount = request.amount() != null ? request.amount() : 0L;
        if (amount <= 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số tiền chi nội bộ phải lớn hơn 0 VND.");
        }
        String note = normalizeBlankToNull(request.note());
        if (note == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bắt buộc nhập ghi chú lý do chi tiền nội bộ.");
        }

        CashShiftEntity shift = resolveOpenShiftForAction(request.shiftId());
        UUID cashierId = resolveCashierId(authenticatedCashierId);
        Instant now = Instant.now();

        CashShiftPayoutEntity payout = CashShiftPayoutEntity.builder()
                .id(UUID.randomUUID())
                .shiftId(shift.getId())
                .amount(amount)
                .note(note)
                .createdBy(cashierId)
                .idempotencyKey(idempotencyKey)
                .createdAt(now)
                .build();
        payoutRepository.save(payout);

        long currentPayouts = shift.getTotalPayouts() != null ? shift.getTotalPayouts() : 0L;
        long currentSystemCash = shift.getClosingCashSystem() != null ? shift.getClosingCashSystem() : 0L;
        shift.setTotalPayouts(currentPayouts + amount);
        shift.setClosingCashSystem(currentSystemCash - amount);
        shift.setUpdatedAt(now);
        CashShiftEntity savedShift = cashShiftRepository.save(shift);

        log.info("Recorded internal cash payout shiftId={} amount={}VND note={}", savedShift.getId(), amount, note);
        return toShiftResponse(savedShift);
    }

    /**
     * Đối soát tiền mặt thực tế & Chốt kết ca thu ngân (UC_CASH_05).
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
        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idempotencyKey != null) {
            Optional<CashShiftEntity> replay = cashShiftRepository.findByIdempotencyKey(idempotencyKey);
            if (replay.isPresent() && "CLOSED".equalsIgnoreCase(replay.get().getStatus())) {
                return toShiftResponse(replay.get());
            }
        }

        if (request.actualCountedCash() == null || request.actualCountedCash() < 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số tiền mặt kiểm đếm thực tế không được âm.");
        }

        CashShiftEntity shift = resolveOpenShiftForAction(request.shiftId());

        long expectedCash = shift.getClosingCashSystem() != null ? shift.getClosingCashSystem() : 0L;
        long actualCash = request.actualCountedCash();
        long discrepancy = actualCash - expectedCash;
        String reason = normalizeBlankToNull(request.discrepancyReason());

        if (discrepancy != 0L && reason == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số tiền mặt thực tế đang lệch " + discrepancy + " VND so với dự kiến — bắt buộc nhập lý do giải trình.");
        }

        Instant now = Instant.now();
        shift.setClosingCashActual(actualCash);
        shift.setDiscrepancy(discrepancy);
        shift.setDiscrepancyReason(reason);
        shift.setStatus("CLOSED");
        shift.setEndTime(now);
        if (idempotencyKey != null) {
            shift.setIdempotencyKey(idempotencyKey);
        }
        shift.setUpdatedAt(now);
        CashShiftEntity saved = cashShiftRepository.save(shift);

        log.info("Settled POS cash shift id={} expected={}VND actual={}VND discrepancy={}VND",
                saved.getId(), expectedCash, actualCash, discrepancy);
        return toShiftResponse(saved);
    }

    private CashShiftEntity resolveOpenShiftForAction(UUID requestedShiftId) {
        CashShiftEntity shift;
        if (requestedShiftId != null) {
            shift = cashShiftRepository.findById(requestedShiftId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Không tìm thấy ca thu ngân: " + requestedShiftId));
        } else {
            shift = cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.CONFLICT, "Hiện không có ca thu ngân nào đang mở."));
        }
        if (!"OPEN".equalsIgnoreCase(shift.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ca thu ngân này đã đóng (" + shift.getStatus() + "), không thể tiếp tục thao tác.");
        }
        return shift;
    }

    private PosShiftDtos.CashShiftResponse toShiftResponse(CashShiftEntity shift) {
        List<CashShiftPayoutEntity> payouts = payoutRepository.findByShiftIdOrderByCreatedAtDesc(shift.getId());

        Set<UUID> userIds = payouts.stream().map(CashShiftPayoutEntity::getCreatedBy).collect(Collectors.toSet());
        if (shift.getCashierId() != null) {
            userIds.add(shift.getCashierId());
        }
        Map<UUID, String> userNameById = userIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(userIds).stream()
                        .collect(Collectors.toMap(UserEntity::getId, UserEntity::getFullName, (a, b) -> a));

        String cashierName = shift.getCashierId() != null
                ? userNameById.getOrDefault(shift.getCashierId(), "Thu ngân")
                : "Thu ngân";

        long openingCash = safeLong(shift.getOpeningCash());
        long depositCash = safeLong(shift.getDepositCashCollected());
        long totalPayouts = safeLong(shift.getTotalPayouts());
        long expectedCash = safeLong(shift.getClosingCashSystem());
        // cashSales = closingCashSystem - openingCash - depositCash + totalPayouts
        long cashSales = Math.max(0L, expectedCash - openingCash - depositCash + totalPayouts);
        long vietqrSales = safeLong(shift.getTotalVietqrSales());
        long cardSales = safeLong(shift.getTotalCardSales());
        long eWalletSales = 0L;
        long qrAndCardSales = vietqrSales + cardSales + eWalletSales;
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
                eWalletSales,
                qrAndCardSales,
                totalOrdersSettled,
                totalRevenue,
                shift.getClosingCashActual(),
                shift.getDiscrepancy(),
                shift.getDiscrepancyReason(),
                shift.getStatus(),
                shift.getNotes(),
                payoutDtos
        );
    }

    private UUID resolveCashierId(UUID authenticatedCashierId) {
        if (authenticatedCashierId != null) {
            return authenticatedCashierId;
        }
        List<UserEntity> cashiers = userRepository.findAllByRoleCodeAndDeletedAtIsNull("CASHIER");
        if (!cashiers.isEmpty()) {
            return cashiers.get(0).getId();
        }
        List<UserEntity> owners = userRepository.findAllByRoleCodeAndDeletedAtIsNull("OWNER");
        if (!owners.isEmpty()) {
            return owners.get(0).getId();
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không xác định được tài khoản Thu ngân.");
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
