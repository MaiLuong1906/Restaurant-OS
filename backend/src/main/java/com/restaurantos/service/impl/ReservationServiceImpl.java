package com.restaurantos.service.impl;

import com.restaurantos.dto.reservation.AvailableTableResponse;
import com.restaurantos.dto.reservation.CancelReservationRequest;
import com.restaurantos.dto.reservation.GuestCancelReservationRequest;
import com.restaurantos.dto.reservation.ManageTimeSlotResponse;
import com.restaurantos.dto.reservation.CreateReservationRequest;
import com.restaurantos.dto.reservation.DiningZoneResponse;
import com.restaurantos.dto.reservation.PosTableEvent;
import com.restaurantos.dto.reservation.PublicReservationResponse;
import com.restaurantos.dto.reservation.RescheduleReservationRequest;
import com.restaurantos.dto.reservation.ReservationResponse;
import com.restaurantos.dto.reservation.UpdateReservationRequest;
import com.restaurantos.entity.DiningZoneEntity;
import com.restaurantos.entity.RestaurantTableEntity;
import com.restaurantos.entity.TableReservationEntity;
import com.restaurantos.enums.DepositMethod;
import com.restaurantos.enums.ReservationStatus;
import com.restaurantos.enums.TableStatus;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DiningZoneRepository;
import com.restaurantos.repository.RestaurantTableRepository;
import com.restaurantos.repository.TableReservationRepository;
import com.restaurantos.service.ReservationConfirmationEmailService;
import com.restaurantos.service.ReservationService;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationServiceImpl implements ReservationService {

    public static final Duration CONFLICT_WINDOW = Duration.ofHours(2);
    /**
     * "Đặt ngay" chỉ tính trong 30 phút tới: bàn đang SERVING/RESERVED vẫn đặt
     * trước được cho khung tương lai xa hơn nếu không trùng lịch đặt khác.
     */
    public static final Duration IMMEDIATE_WINDOW = Duration.ofMinutes(30);
    public static final String POS_TABLES_TOPIC = "/topic/pos/tables";
    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<ReservationStatus> ACTIVE_STATUSES =
            Set.of(ReservationStatus.PENDING, ReservationStatus.CONFIRMED);
    /** Short booking code alphabet: no 0/O/1/I to avoid misreading. */
    private static final String SHORT_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int SHORT_CODE_LENGTH = 6;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    /** First bookable start time offered on the manage-link reschedule page. */
    static final LocalTime FIRST_SLOT_TIME = LocalTime.of(10, 0);
    /** Last bookable start time; the kitchen serves until 22:30. */
    static final LocalTime LAST_SLOT_TIME = LocalTime.of(22, 0);
    static final Duration SLOT_STEP = Duration.ofMinutes(30);
    /** How far ahead a guest may move a booking through the manage link. */
    static final int MAX_RESCHEDULE_DAYS_AHEAD = 30;

    private final TableReservationRepository reservationRepository;
    private final RestaurantTableRepository tableRepository;
    private final DiningZoneRepository diningZoneRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final ReservationConfirmationEmailService confirmationEmailService;

    @Override
    @Transactional(readOnly = true)
    public List<DiningZoneResponse> listDiningZones() {
        return diningZoneRepository.findAllByOrderByDisplayOrderAsc().stream()
                .map(zone -> new DiningZoneResponse(zone.getId(), zone.getName(), zone.getDisplayOrder()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AvailableTableResponse> getAvailableTables(Instant reservationTime, Integer guestCount, UUID zoneId) {
        if (reservationTime == null) {
            throw BusinessException.badRequest("INVALID_RESERVATION_TIME", "Thời gian dự kiến đến không được để trống");
        }
        int requiredSeats = (guestCount == null || guestCount < 1) ? 1 : guestCount;

        List<RestaurantTableEntity> eligibleTables = (zoneId != null)
                ? tableRepository.findAllWithMinCapacityAndZone(requiredSeats, zoneId)
                : tableRepository.findAllWithMinCapacity(requiredSeats);

        Instant windowStart = reservationTime.minus(CONFLICT_WINDOW);
        Instant windowEnd = reservationTime.plus(CONFLICT_WINDOW);
        Set<UUID> conflictingTableIds =
                reservationRepository.findConflictingTableIds(windowStart, windowEnd, ACTIVE_STATUSES);

        boolean isImmediateWindow = reservationTime.isBefore(Instant.now().plus(IMMEDIATE_WINDOW));

        return eligibleTables.stream()
                .filter(table -> !conflictingTableIds.contains(table.getId()))
                .filter(table -> !isImmediateWindow || table.getStatus() == TableStatus.VACANT)
                .map(this::toAvailableTableResponse)
                .toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReservationResponse createReservation(CreateReservationRequest request, String idempotencyKey) {
        String normalizedKey = normalizeBlankToNull(idempotencyKey);
        if (normalizedKey != null) {
            Optional<TableReservationEntity> existing = reservationRepository.findByIdempotencyKey(normalizedKey);
            if (existing.isPresent()) {
                log.info("Idempotent replay detected for reservation key={}", normalizedKey);
                return toResponse(existing.get());
            }
        }

        long depositAmount = request.resolvedDepositAmount();
        DepositMethod depositMethod = validateAndResolveDepositMethod(depositAmount, request.depositMethod());

        RestaurantTableEntity table = tableRepository.findByIdForUpdate(request.tableId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn với ID: " + request.tableId()));

        validateTableForReservation(table, request.guestCount(), request.reservationTime(), null);

        String shortCode = generateUniqueShortCode();
        String rawManageToken = generateManageToken();

        TableReservationEntity entity = TableReservationEntity.builder()
                .table(table)
                .customerName(request.customerName().trim())
                .customerPhone(request.customerPhone().trim())
                .customerEmail(normalizeBlankToNull(request.customerEmail()))
                .shortCode(shortCode)
                .manageTokenHash(hashManageToken(rawManageToken))
                .manageTokenExpiresAt(request.reservationTime())
                .guestCount(request.guestCount())
                .reservationTime(request.reservationTime())
                .depositAmount(depositAmount)
                .depositMethod(depositMethod)
                .status(ReservationStatus.CONFIRMED)
                .notes(normalizeBlankToNull(request.notes()))
                .source(normalizeBlankToNull(request.source()) != null ? normalizeBlankToNull(request.source()) : ((request.createdBy() != null || canViewQrCodeToken()) ? "STAFF" : "WEB_FORM"))
                .createdBy(request.createdBy())
                .idempotencyKey(normalizedKey)
                .build();

        TableReservationEntity saved = reservationRepository.save(entity);

        if (table.getStatus() == TableStatus.VACANT) {
            table.setStatus(TableStatus.RESERVED);
            tableRepository.save(table);
        }

        ReservationResponse response = toResponse(saved);
        publishPosTableEventAfterCommit("RESERVATION_CREATED", table, saved);
        sendConfirmationEmailAfterCommit(saved, rawManageToken);
        log.info("Created reservation id={} table={} guests={} deposit={}VND",
                saved.getId(), table.getTableNumber(), saved.getGuestCount(), saved.getDepositAmount());
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ReservationResponse> listReservations(LocalDate date, ReservationStatus status, String search) {
        Specification<TableReservationEntity> spec = (root, query, cb) -> {
            if (query != null && !Long.class.equals(query.getResultType()) && !long.class.equals(query.getResultType())) {
                root.fetch("table", JoinType.LEFT).fetch("zone", JoinType.LEFT);
                query.distinct(true);
            }

            List<Predicate> predicates = new ArrayList<>();

            if (date != null) {
                Instant dayStart = date.atStartOfDay(RESTAURANT_ZONE).toInstant();
                Instant dayEnd = date.plusDays(1).atStartOfDay(RESTAURANT_ZONE).toInstant();
                predicates.add(cb.greaterThanOrEqualTo(root.get("reservationTime"), dayStart));
                predicates.add(cb.lessThan(root.get("reservationTime"), dayEnd));
            }

            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }

            String keyword = normalizeBlankToNull(search);
            if (keyword != null) {
                String pattern = "%" + keyword.toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("customerName")), pattern),
                        cb.like(cb.lower(root.get("customerPhone")), pattern),
                        cb.like(cb.lower(root.get("shortCode")), pattern),
                        cb.like(cb.lower(root.get("customerEmail")), pattern)
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return reservationRepository.findAll(spec, Sort.by(Sort.Direction.ASC, "reservationTime"))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ReservationResponse getReservationById(UUID id) {
        TableReservationEntity entity = reservationRepository.findByIdWithTableAndZone(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt bàn với ID: " + id));
        return toResponse(entity);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReservationResponse updateReservation(UUID id, UpdateReservationRequest request) {
        TableReservationEntity reservation = reservationRepository.findByIdWithTableAndZone(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt bàn với ID: " + id));

        ensureEditableStatus(reservation);

        RestaurantTableEntity currentTable = reservation.getTable();
        UUID targetTableId = (request.tableId() != null)
                ? request.tableId()
                : (currentTable != null ? currentTable.getId() : null);

        if (targetTableId == null) {
            throw BusinessException.unprocessable("TABLE_NOT_ASSIGNED", "Đơn đặt bàn bắt buộc phải được gán một bàn cụ thể");
        }

        int newGuestCount = request.guestCount() != null ? request.guestCount() : reservation.getGuestCount();
        Instant newReservationTime = request.reservationTime() != null
                ? request.reservationTime()
                : reservation.getReservationTime();

        long newDepositAmount = request.depositAmount() != null
                ? request.depositAmount()
                : reservation.getDepositAmount();
        DepositMethod candidateMethod = request.depositMethod() != null
                ? request.depositMethod()
                : reservation.getDepositMethod();
        DepositMethod resolvedDepositMethod = validateAndResolveDepositMethod(newDepositAmount, candidateMethod);

        RestaurantTableEntity targetTable;
        RestaurantTableEntity previousTable = null;

        if (currentTable != null && !currentTable.getId().equals(targetTableId)) {
            // Khóa 2 bàn theo thứ tự UUID cố định để tránh deadlock
            UUID firstId = currentTable.getId().compareTo(targetTableId) < 0 ? currentTable.getId() : targetTableId;
            UUID secondId = firstId.equals(currentTable.getId()) ? targetTableId : currentTable.getId();

            RestaurantTableEntity first = tableRepository.findByIdForUpdate(firstId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn với ID: " + firstId));
            RestaurantTableEntity second = tableRepository.findByIdForUpdate(secondId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn với ID: " + secondId));

            previousTable = first.getId().equals(currentTable.getId()) ? first : second;
            targetTable = first.getId().equals(targetTableId) ? first : second;
        } else {
            targetTable = tableRepository.findByIdForUpdate(targetTableId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn với ID: " + targetTableId));
        }

        validateTableForReservation(targetTable, newGuestCount, newReservationTime, reservation.getId());

        if (request.customerName() != null) {
            String trimmedName = request.customerName().trim();
            if (trimmedName.isEmpty()) {
                throw BusinessException.badRequest("INVALID_CUSTOMER_NAME", "Họ tên khách hàng không được để trống");
            }
            reservation.setCustomerName(trimmedName);
        }
        if (request.customerPhone() != null) {
            reservation.setCustomerPhone(request.customerPhone().trim());
        }
        if (request.notes() != null) {
            reservation.setNotes(normalizeBlankToNull(request.notes()));
        }

        reservation.setTable(targetTable);
        reservation.setGuestCount(newGuestCount);
        reservation.setReservationTime(newReservationTime);
        if (reservation.getManageTokenHash() != null) {
            reservation.setManageTokenExpiresAt(newReservationTime);
        }
        reservation.setDepositAmount(newDepositAmount);
        reservation.setDepositMethod(resolvedDepositMethod);

        TableReservationEntity saved = reservationRepository.save(reservation);

        if (previousTable != null) {
            releaseTableIfUnused(previousTable, saved.getId());
            publishPosTableEventAfterCommit("TABLE_UPDATED", previousTable, saved);
        }

        if (targetTable.getStatus() == TableStatus.VACANT) {
            targetTable.setStatus(TableStatus.RESERVED);
            tableRepository.save(targetTable);
        }

        publishPosTableEventAfterCommit("RESERVATION_UPDATED", targetTable, saved);
        return toResponse(saved);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReservationResponse checkInReservation(UUID id) {
        TableReservationEntity reservation = reservationRepository.findByIdWithTableAndZone(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt bàn với ID: " + id));

        if (reservation.getStatus() == ReservationStatus.SEATED) {
            throw BusinessException.conflict("RESERVATION_ALREADY_SEATED", "Đơn đặt bàn này đã được check-in trước đó");
        }
        if (!ACTIVE_STATUSES.contains(reservation.getStatus())) {
            throw BusinessException.conflict(
                    "INVALID_RESERVATION_STATUS",
                    "Không thể check-in đơn đặt bàn ở trạng thái: " + reservation.getStatus()
            );
        }
        if (reservation.getTable() == null) {
            throw BusinessException.unprocessable("TABLE_NOT_ASSIGNED", "Đơn đặt bàn chưa được gán bàn cụ thể");
        }

        RestaurantTableEntity table = tableRepository.findByIdForUpdate(reservation.getTable().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn gắn với đơn đặt bàn"));

        if (table.getStatus() != TableStatus.RESERVED && table.getStatus() != TableStatus.VACANT) {
            throw BusinessException.conflict(
                    "TABLE_NOT_READY_FOR_CHECKIN",
                    "Bàn " + table.getTableNumber() + " hiện đang ở trạng thái " + table.getStatus() + ", chưa sẵn sàng check-in"
            );
        }

        Instant now = Instant.now();
        reservation.setStatus(ReservationStatus.SEATED);
        reservation.setCheckedInAt(now);
        TableReservationEntity saved = reservationRepository.save(reservation);

        table.setStatus(TableStatus.SERVING);
        table.setOccupiedAt(now);
        tableRepository.save(table);

        publishPosTableEventAfterCommit("RESERVATION_CHECKED_IN", table, saved);
        log.info("Checked in reservation id={} table={} deposit={}VND",
                saved.getId(), table.getTableNumber(), saved.getDepositAmount());
        return toResponse(saved);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReservationResponse cancelReservation(UUID id, CancelReservationRequest request) {
        TableReservationEntity reservation = reservationRepository.findByIdWithTableAndZone(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt bàn với ID: " + id));

        ensureEditableStatus(reservation);

        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelledAt(Instant.now());
        if (request != null) {
            reservation.setCancelReason(normalizeBlankToNull(request.reason()));
        }

        // Invalidate the manage token: the emailed link must not work after cancellation.
        reservation.setManageTokenHash(null);
        reservation.setManageTokenExpiresAt(null);

        TableReservationEntity saved = reservationRepository.save(reservation);
        RestaurantTableEntity lockedTable = releaseAssociatedTable(reservation);

        if (lockedTable != null) {
            publishPosTableEventAfterCommit("RESERVATION_CANCELLED", lockedTable, saved);
        }
        sendEmailAfterCommit(saved, () -> confirmationEmailService.sendCancellation(saved));
        log.info("Cancelled reservation id={} reason={}", saved.getId(), saved.getCancelReason());
        return toResponse(saved);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReservationResponse cancelReservationByCode(GuestCancelReservationRequest request, String idempotencyKey) {
        TableReservationEntity reservation = resolveGuestReservation(request);

        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            return toResponse(reservation);
        }

        ensureEditableStatus(reservation);

        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelledAt(Instant.now());
        String reason = normalizeBlankToNull(request.reason());
        reservation.setCancelReason(reason != null ? reason : "Khách hủy qua trợ lý AI");
        // Invalidate the manage token: the emailed link must not work after cancellation.
        reservation.setManageTokenHash(null);
        reservation.setManageTokenExpiresAt(null);

        TableReservationEntity saved = reservationRepository.save(reservation);
        RestaurantTableEntity lockedTable = releaseAssociatedTable(reservation);

        if (lockedTable != null) {
            publishPosTableEventAfterCommit("RESERVATION_CANCELLED", lockedTable, saved);
        }
        sendEmailAfterCommit(saved, () -> confirmationEmailService.sendCancellation(saved));
        log.info("Guest cancelled reservation id={} idempotencyKey={}", saved.getId(), idempotencyKey);
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public ReservationResponse lookupReservationByCode(GuestCancelReservationRequest request) {
        return toResponse(resolveGuestReservation(request));
    }

    /** Resolve a guest reservation by UUID or short code, verifying the phone matches. */
    private TableReservationEntity resolveGuestReservation(GuestCancelReservationRequest request) {
        String bookingCode = request.bookingCode().trim();
        TableReservationEntity reservation;
        try {
            UUID reservationId = UUID.fromString(bookingCode);
            reservation = reservationRepository.findByIdWithTableAndZone(reservationId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt bàn với mã: " + request.bookingCode()));
        } catch (IllegalArgumentException ex) {
            // Mã ngắn 6 ký tự trên thẻ đặt bàn (bảng chữ bỏ I/O/0/1 dễ nhầm)
            String shortCode = bookingCode.toUpperCase(java.util.Locale.ROOT);
            if (!shortCode.matches("[A-HJ-NP-Z2-9]{6}")) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_BOOKING_CODE", "Mã đặt bàn không hợp lệ");
            }
            reservation = reservationRepository.findByShortCodeWithTableAndZone(shortCode)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt bàn với mã: " + request.bookingCode()));
        }

        String storedPhone = reservation.getCustomerPhone() != null ? reservation.getCustomerPhone().replaceAll("\\s+", "") : "";
        String providedPhone = request.phone().replaceAll("\\s+", "");
        if (storedPhone.isEmpty() || !storedPhone.equals(providedPhone)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "PHONE_MISMATCH", "Số điện thoại không khớp với thông tin đặt bàn");
        }
        return reservation;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReservationResponse markNoShow(UUID id) {
        TableReservationEntity reservation = reservationRepository.findByIdWithTableAndZone(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt bàn với ID: " + id));

        ensureEditableStatus(reservation);

        reservation.setStatus(ReservationStatus.NO_SHOW);
        TableReservationEntity saved = reservationRepository.save(reservation);
        RestaurantTableEntity lockedTable = releaseAssociatedTable(reservation);

        if (lockedTable != null) {
            publishPosTableEventAfterCommit("RESERVATION_NO_SHOW", lockedTable, saved);
        }
        log.info("Marked reservation id={} as NO_SHOW", saved.getId());
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public PublicReservationResponse getReservationByManageToken(String token) {
        return toPublicResponse(resolveManageToken(token));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PublicReservationResponse cancelReservationByManageToken(String token, CancelReservationRequest request) {
        TableReservationEntity reservation = resolveManageToken(token);
        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            throw BusinessException.conflict(
                    "RESERVATION_ALREADY_CANCELLED",
                    "Đơn đặt bàn này đã được hủy trước đó");
        }
        ensureEditableStatus(reservation);

        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelledAt(Instant.now());
        String reason = request != null ? normalizeBlankToNull(request.reason()) : null;
        reservation.setCancelReason(reason != null ? reason : "Khách hủy qua link email");
        // Invalidate the manage token: the emailed link must not work again.
        reservation.setManageTokenHash(null);
        reservation.setManageTokenExpiresAt(null);

        TableReservationEntity saved = reservationRepository.save(reservation);
        RestaurantTableEntity lockedTable = releaseAssociatedTable(reservation);
        if (lockedTable != null) {
            publishPosTableEventAfterCommit("RESERVATION_CANCELLED", lockedTable, saved);
        }
        sendEmailAfterCommit(saved, () -> confirmationEmailService.sendCancellation(saved));
        log.info("Guest cancelled reservation id={} shortCode={} via manage link",
                saved.getId(), saved.getShortCode());
        return toPublicResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ManageTimeSlotResponse> getManageTimeSlots(String token, LocalDate date) {
        TableReservationEntity reservation = resolveManageToken(token);
        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            throw BusinessException.conflict(
                    "RESERVATION_ALREADY_CANCELLED",
                    "Đơn đặt bàn này đã được hủy trước đó, không thể đổi giờ");
        }
        ensureEditableStatus(reservation);
        if (reservation.getTable() == null) {
            throw BusinessException.unprocessable("TABLE_NOT_ASSIGNED", "Đơn đặt bàn chưa được gán bàn cụ thể");
        }
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        LocalDate slotDate = date != null ? date : today;
        if (slotDate.isBefore(today) || slotDate.isAfter(today.plusDays(MAX_RESCHEDULE_DAYS_AHEAD))) {
            throw BusinessException.badRequest(
                    "INVALID_RESERVATION_DATE",
                    "Chỉ đổi giờ được trong vòng " + MAX_RESCHEDULE_DAYS_AHEAD + " ngày tới");
        }

        RestaurantTableEntity table = reservation.getTable();
        Instant now = Instant.now();
        List<ManageTimeSlotResponse> slots = new ArrayList<>();
        for (LocalTime time = FIRST_SLOT_TIME; !time.isAfter(LAST_SLOT_TIME);
             time = time.plus(SLOT_STEP)) {
            Instant slotStart = slotDate.atTime(time).atZone(RESTAURANT_ZONE).toInstant();
            boolean available = slotStart.isAfter(now)
                    && !slotStart.equals(reservation.getReservationTime())
                    && isSlotAvailable(table, reservation, slotStart, now);
            slots.add(new ManageTimeSlotResponse(
                    time.toString(), slotStart, available));
        }
        return slots;
    }

    private boolean isSlotAvailable(
            RestaurantTableEntity table, TableReservationEntity reservation, Instant slotStart, Instant now) {
        if (table.getCapacity() < reservation.getGuestCount()) {
            return false;
        }
        boolean isImmediateWindow = slotStart.isBefore(now.plus(IMMEDIATE_WINDOW));
        if (isImmediateWindow && table.getStatus() != TableStatus.VACANT
                && table.getStatus() != TableStatus.RESERVED) {
            return false;
        }
        return !reservationRepository.existsConflictForTableExcluding(
                table.getId(), reservation.getId(),
                slotStart.minus(CONFLICT_WINDOW), slotStart.plus(CONFLICT_WINDOW), ACTIVE_STATUSES);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PublicReservationResponse rescheduleReservationByManageToken(
            String token, RescheduleReservationRequest request) {
        TableReservationEntity reservation = resolveManageToken(token);
        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            throw BusinessException.conflict(
                    "RESERVATION_ALREADY_CANCELLED",
                    "Đơn đặt bàn này đã được hủy trước đó, không thể đổi giờ");
        }
        ensureEditableStatus(reservation);
        if (request == null || request.newReservationTime() == null
                || !request.newReservationTime().isAfter(Instant.now())) {
            throw BusinessException.badRequest(
                    "INVALID_RESERVATION_TIME", "Thời gian đặt bàn mới phải ở tương lai");
        }
        validateManageSlotTime(request.newReservationTime());
        if (request.newReservationTime().equals(reservation.getReservationTime())) {
            throw BusinessException.badRequest(
                    "INVALID_RESERVATION_TIME", "Giờ mới đang trùng với giờ đặt hiện tại");
        }
        if (reservation.getTable() == null) {
            throw BusinessException.unprocessable("TABLE_NOT_ASSIGNED", "Đơn đặt bàn chưa được gán bàn cụ thể");
        }

        // Locking the table row serializes concurrent reschedules onto the
        // same table; the conflict check below then sees the winner's new
        // time, so two guests cannot take the same slot.
        RestaurantTableEntity table = tableRepository.findByIdForUpdate(reservation.getTable().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bàn gắn với đơn đặt bàn"));
        validateTableForReservation(
                table, reservation.getGuestCount(), request.newReservationTime(), reservation.getId());

        Instant previousTime = reservation.getReservationTime();
        // Rotate the manage token: links in earlier emails stop working,
        // the reschedule confirmation email carries the only live links.
        String rawManageToken = generateManageToken();
        reservation.setReservationTime(request.newReservationTime());
        reservation.setManageTokenHash(hashManageToken(rawManageToken));
        reservation.setManageTokenExpiresAt(request.newReservationTime());
        TableReservationEntity saved = reservationRepository.save(reservation);

        if (table.getStatus() == TableStatus.VACANT) {
            table.setStatus(TableStatus.RESERVED);
            tableRepository.save(table);
        }
        publishPosTableEventAfterCommit("RESERVATION_UPDATED", table, saved);
        sendEmailAfterCommit(saved,
                () -> confirmationEmailService.sendRescheduledConfirmation(saved, rawManageToken, previousTime));
        log.info("Guest rescheduled reservation id={} shortCode={} via manage link",
                saved.getId(), saved.getShortCode());
        return toPublicResponse(saved);
    }

    /**
     * Server-side guard mirroring the slot list: a reschedule target must be
     * a 30-minute slot inside opening hours, never a closed or odd hour,
     * even if the request bypasses the manage page.
     */
    private void validateManageSlotTime(Instant newReservationTime) {
        var local = newReservationTime.atZone(RESTAURANT_ZONE);
        LocalTime time = local.toLocalTime();
        boolean aligned = time.getMinute() % SLOT_STEP.toMinutes() == 0
                && time.getSecond() == 0 && time.getNano() == 0;
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        if (!aligned || time.isBefore(FIRST_SLOT_TIME) || time.isAfter(LAST_SLOT_TIME)
                || local.toLocalDate().isAfter(today.plusDays(MAX_RESCHEDULE_DAYS_AHEAD))) {
            throw BusinessException.badRequest(
                    "INVALID_RESERVATION_TIME",
                    "Giờ đặt bàn mới phải nằm trong khung giờ nhà hàng nhận đặt ("
                            + FIRST_SLOT_TIME + "–" + LAST_SLOT_TIME + ", cách nhau 30 phút)");
        }
    }

    private TableReservationEntity resolveManageToken(String token) {
        String normalized = normalizeBlankToNull(token);
        if (normalized == null) {
            throw BusinessException.badRequest("INVALID_MANAGE_TOKEN", "Link quản lý đặt bàn không hợp lệ");
        }
        TableReservationEntity reservation = reservationRepository
                .findByManageTokenHash(hashManageToken(normalized))
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.FORBIDDEN, "INVALID_MANAGE_TOKEN", "Link quản lý đặt bàn không hợp lệ"));
        Instant effectiveExpiry = reservation.getManageTokenExpiresAt();
        if (effectiveExpiry == null
                || (reservation.getReservationTime() != null
                        && reservation.getReservationTime().isBefore(effectiveExpiry))) {
            // Link quản lý hết hạn tại giờ đặt bàn, kể cả token cũ từng
            // được cấp hạn dài hơn.
            effectiveExpiry = reservation.getReservationTime();
        }
        if (effectiveExpiry == null || !effectiveExpiry.isAfter(Instant.now())) {
            throw new BusinessException(
                    HttpStatus.GONE, "MANAGE_TOKEN_EXPIRED",
                    "Link quản lý đặt bàn đã hết hạn, vui lòng liên hệ nhà hàng");
        }
        return reservation;
    }

    private String generateUniqueShortCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder code = new StringBuilder(SHORT_CODE_LENGTH);
            for (int i = 0; i < SHORT_CODE_LENGTH; i++) {
                code.append(SHORT_CODE_ALPHABET.charAt(SECURE_RANDOM.nextInt(SHORT_CODE_ALPHABET.length())));
            }
            if (!reservationRepository.existsByShortCode(code.toString())) {
                return code.toString();
            }
        }
        throw new IllegalStateException("Không thể sinh mã đặt bàn ngắn duy nhất");
    }

    private String generateManageToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hashManageToken(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 không khả dụng", ex);
        }
    }

    private void sendConfirmationEmailAfterCommit(TableReservationEntity reservation, String rawManageToken) {
        sendEmailAfterCommit(reservation,
                () -> confirmationEmailService.sendConfirmation(reservation, rawManageToken));
    }

    private void sendEmailAfterCommit(TableReservationEntity reservation, Runnable emailAction) {
        if (confirmationEmailService == null || normalizeBlankToNull(reservation.getCustomerEmail()) == null) {
            return;
        }
        Runnable sendAction = () -> {
            try {
                emailAction.run();
            } catch (Exception ex) {
                // A mail failure must never fail the reservation itself.
                log.warn("Failed to send reservation email for reservation id={} shortCode={}: {}",
                        reservation.getId(), reservation.getShortCode(), ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendAction.run();
                }
            });
        } else {
            sendAction.run();
        }
    }

    private PublicReservationResponse toPublicResponse(TableReservationEntity entity) {
        RestaurantTableEntity table = entity.getTable();
        DiningZoneEntity zone = table != null ? table.getZone() : null;
        return new PublicReservationResponse(
                entity.getShortCode(),
                maskCustomerName(entity.getCustomerName()),
                maskCustomerPhone(entity.getCustomerPhone()),
                entity.getCustomerEmail() != null
                        ? ReservationConfirmationEmailService.maskEmail(entity.getCustomerEmail()) : null,
                table != null ? table.getTableNumber() : null,
                zone != null ? zone.getName() : null,
                entity.getGuestCount(),
                entity.getReservationTime(),
                entity.getStatus(),
                entity.getManageTokenExpiresAt()
        );
    }

    private String maskCustomerName(String name) {
        String normalized = normalizeBlankToNull(name);
        if (normalized == null) {
            return null;
        }
        String[] parts = normalized.split("\\s+");
        if (parts.length == 1) {
            return parts[0].charAt(0) + "***";
        }
        return parts[0].charAt(0) + "*** " + parts[parts.length - 1].charAt(0) + ".";
    }

    private String maskCustomerPhone(String phone) {
        String normalized = normalizeBlankToNull(phone);
        if (normalized == null || normalized.length() <= 6) {
            return "***";
        }
        return normalized.substring(0, 3) + "****" + normalized.substring(normalized.length() - 3);
    }

    private void ensureEditableStatus(TableReservationEntity reservation) {
        if (!ACTIVE_STATUSES.contains(reservation.getStatus())) {
            throw BusinessException.conflict(
                    "INVALID_RESERVATION_STATUS",
                    "Không thể thay đổi đơn đặt bàn đang ở trạng thái: " + reservation.getStatus()
            );
        }
    }

    private DepositMethod validateAndResolveDepositMethod(long depositAmount, DepositMethod method) {
        if (depositAmount < 0) {
            throw BusinessException.unprocessable("INVALID_DEPOSIT_AMOUNT", "Tiền cọc phải là số nguyên VND không âm");
        }
        if (depositAmount > 0 && method == null) {
            throw BusinessException.unprocessable(
                    "DEPOSIT_METHOD_REQUIRED",
                    "Vui lòng chọn phương thức thu tiền cọc (CASH, VIETQR hoặc CARD)"
            );
        }
        return depositAmount == 0 ? null : method;
    }

    private void validateTableForReservation(
            RestaurantTableEntity table,
            int guestCount,
            Instant reservationTime,
            UUID excludeReservationId
    ) {
        if (table.getCapacity() < guestCount) {
            throw BusinessException.unprocessable(
                    "INSUFFICIENT_TABLE_CAPACITY",
                    String.format("Bàn %s chỉ có sức chứa tối đa %d khách, không đủ cho %d khách",
                            table.getTableNumber(), table.getCapacity(), guestCount)
            );
        }

        Instant now = Instant.now();
        boolean isImmediateWindow = reservationTime.isBefore(now.plus(IMMEDIATE_WINDOW));
        boolean allowExistingReserved = excludeReservationId != null && table.getStatus() == TableStatus.RESERVED;

        if (isImmediateWindow && table.getStatus() != TableStatus.VACANT && !allowExistingReserved) {
            throw BusinessException.conflict(
                    "TABLE_NOT_VACANT",
                    "Bàn " + table.getTableNumber() + " hiện đang ở trạng thái " + table.getStatus()
                            + ", không thể đặt ngay trong vòng 30 phút tới"
            );
        }

        Instant windowStart = reservationTime.minus(CONFLICT_WINDOW);
        Instant windowEnd = reservationTime.plus(CONFLICT_WINDOW);

        boolean hasConflict = (excludeReservationId == null)
                ? reservationRepository.existsConflictForTable(table.getId(), windowStart, windowEnd, ACTIVE_STATUSES)
                : reservationRepository.existsConflictForTableExcluding(
                        table.getId(), excludeReservationId, windowStart, windowEnd, ACTIVE_STATUSES);

        if (hasConflict) {
            throw BusinessException.conflict(
                    "RESERVATION_TIME_CONFLICT",
                    "Bàn " + table.getTableNumber() + " đã có lịch đặt trùng trong khung giờ ±2 tiếng"
            );
        }
    }

    private RestaurantTableEntity releaseAssociatedTable(TableReservationEntity reservation) {
        if (reservation.getTable() == null) {
            return null;
        }
        RestaurantTableEntity table = tableRepository.findByIdForUpdate(reservation.getTable().getId())
                .orElse(null);
        if (table != null) {
            releaseTableIfUnused(table, reservation.getId());
        }
        return table;
    }

    private void releaseTableIfUnused(RestaurantTableEntity table, UUID excludedReservationId) {
        if (table.getStatus() != TableStatus.RESERVED) {
            return;
        }
        boolean hasOtherUpcoming = reservationRepository.existsUpcomingActiveReservationForTable(
                table.getId(),
                excludedReservationId,
                ACTIVE_STATUSES,
                Instant.now().minus(CONFLICT_WINDOW)
        );
        if (!hasOtherUpcoming) {
            table.setStatus(TableStatus.VACANT);
            tableRepository.save(table);
        }
    }

    private void publishPosTableEventAfterCommit(
            String eventType,
            RestaurantTableEntity table,
            TableReservationEntity reservation
    ) {
        PosTableEvent event = new PosTableEvent(
                eventType,
                table.getId(),
                table.getTableNumber(),
                table.getStatus(),
                reservation.getId(),
                reservation.getStatus(),
                reservation.getDepositAmount(),
                reservation.getGuestCount(),
                Instant.now()
        );

        Runnable sendAction = () -> {
            try {
                messagingTemplate.convertAndSend(POS_TABLES_TOPIC, event);
            } catch (Exception ex) {
                log.warn("Failed to publish STOMP event {} for table {}: {}",
                        eventType, table.getTableNumber(), ex.getMessage());
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendAction.run();
                }
            });
        } else {
            sendAction.run();
        }
    }

    private boolean canViewQrCodeToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "TABLE:RESERVATION:VIEW".equals(a.getAuthority()));
    }

    private AvailableTableResponse toAvailableTableResponse(RestaurantTableEntity table) {
        DiningZoneEntity zone = table.getZone();
        return new AvailableTableResponse(
                table.getId(),
                table.getTableNumber(),
                table.getCapacity(),
                table.getStatus(),
                zone != null ? zone.getId() : null,
                zone != null ? zone.getName() : null,
                canViewQrCodeToken() ? table.getQrCodeToken() : null
        );
    }

    private ReservationResponse toResponse(TableReservationEntity entity) {
        RestaurantTableEntity table = entity.getTable();
        DiningZoneEntity zone = table != null ? table.getZone() : null;
        return new ReservationResponse(
                entity.getId(),
                table != null ? table.getId() : null,
                table != null ? table.getTableNumber() : null,
                table != null ? table.getCapacity() : null,
                table != null ? table.getStatus() : null,
                (table != null && canViewQrCodeToken()) ? table.getQrCodeToken() : null,
                zone != null ? zone.getId() : null,
                zone != null ? zone.getName() : null,
                entity.getCustomerName(),
                entity.getCustomerPhone(),
                entity.getGuestCount(),
                entity.getReservationTime(),
                entity.getDepositAmount(),
                entity.getDepositMethod(),
                entity.getStatus(),
                entity.getNotes(),
                entity.getSource(),
                entity.getCreatedBy(),
                entity.getCheckedInAt(),
                entity.getCancelledAt(),
                entity.getCancelReason(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getCustomerEmail(),
                entity.getShortCode()
        );
    }

    private String normalizeBlankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
