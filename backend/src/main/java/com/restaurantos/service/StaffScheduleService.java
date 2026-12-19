package com.restaurantos.service;

import com.restaurantos.common.dto.OpenShiftDto;
import com.restaurantos.common.dto.ShiftRegistrationDto;
import com.restaurantos.entity.OpenShiftEntity;
import com.restaurantos.entity.ShiftRegistrationEntity;
import com.restaurantos.entity.ShiftSwapEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.entity.WorkShiftEntity;
import com.restaurantos.repository.OpenShiftRepository;
import com.restaurantos.repository.ShiftRegistrationRepository;
import com.restaurantos.repository.ShiftSwapRepository;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.repository.WorkShiftRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class StaffScheduleService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public record StaffShiftDto(
            UUID id,
            String dateKey,
            String startTime,
            String endTime,
            String role,
            String shiftType,
            String title,
            String zone,
            String status,
            boolean isPublished
    ) {}

    public record StaffWeekDayDto(
            String dateKey,
            List<StaffShiftDto> myShifts,
            List<OpenShiftDto> openShifts,
            List<ShiftRegistrationDto> registrations
    ) {}

    public record StaffScheduleSummaryDto(
            int totalShifts,
            double totalHours,
            int openShiftsAvailable,
            int pendingRegistrations
    ) {}

    public record StaffWeekScheduleDto(
            String weekStart,
            String weekEnd,
            List<StaffWeekDayDto> days,
            StaffScheduleSummaryDto summary
    ) {}

    public record SwapPeerDto(
            UUID peerId,
            String peerName,
            String role,
            List<StaffShiftDto> shifts
    ) {}

    public record CreateShiftSwapRequest(
            UUID requesterShiftId,
            UUID targetUserId,
            UUID targetShiftId,
            String reason,
            String idempotencyKey
    ) {}

    public record ShiftSwapResponse(
            UUID id,
            UUID requesterId,
            UUID requesterShiftId,
            UUID targetUserId,
            UUID targetShiftId,
            String reason,
            String status,
            String createdAt
    ) {}

    private final OpenShiftRepository openShiftRepository;
    private final ShiftRegistrationRepository shiftRegistrationRepository;
    private final WorkShiftRepository workShiftRepository;
    private final UserRepository userRepository;
    private final ShiftSwapRepository shiftSwapRepository;

    public StaffScheduleService(
            OpenShiftRepository openShiftRepository,
            ShiftRegistrationRepository shiftRegistrationRepository
    ) {
        this(openShiftRepository, shiftRegistrationRepository, null, null, null);
    }

    @Autowired
    public StaffScheduleService(
            OpenShiftRepository openShiftRepository,
            ShiftRegistrationRepository shiftRegistrationRepository,
            WorkShiftRepository workShiftRepository,
            UserRepository userRepository,
            ShiftSwapRepository shiftSwapRepository
    ) {
        this.openShiftRepository = openShiftRepository;
        this.shiftRegistrationRepository = shiftRegistrationRepository;
        this.workShiftRepository = workShiftRepository;
        this.userRepository = userRepository;
        this.shiftSwapRepository = shiftSwapRepository;
    }

    /**
     * Lấy lịch làm việc tuần thực tế của nhân viên đang đăng nhập từ bảng work_shifts,
     * gộp kèm open_shifts và shift_registrations trong cùng tuần.
     */
    @Transactional(readOnly = true)
    public StaffWeekScheduleDto getWeekSchedule(UUID staffId, LocalDate weekStartParam) {
        LocalDate baseDate = weekStartParam != null ? weekStartParam : LocalDate.now(RESTAURANT_ZONE);
        LocalDate monday = baseDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate sunday = monday.plusDays(6);

        List<WorkShiftEntity> myWorkShifts = workShiftRepository != null
                ? workShiftRepository.findByUserIdAndShiftDateBetweenOrderByShiftDateAscStartTimeAsc(staffId, monday, sunday)
                : List.of();
        List<OpenShiftEntity> weekOpenShifts = openShiftRepository.findByDateKeyBetween(monday, sunday);
        List<ShiftRegistrationEntity> myRegistrations = shiftRegistrationRepository
                .findByStaffIdAndDateKeyBetween(staffId, monday, sunday);

        Map<LocalDate, List<StaffShiftDto>> shiftsByDay = new LinkedHashMap<>();
        int activeShiftsCount = 0;
        double totalHours = 0.0;
        for (WorkShiftEntity ws : myWorkShifts) {
            StaffShiftDto dto = toStaffShiftDto(ws);
            shiftsByDay.computeIfAbsent(ws.getShiftDate(), k -> new ArrayList<>()).add(dto);
            if (!"ON_LEAVE".equalsIgnoreCase(ws.getStatus()) && !"ABSENT".equalsIgnoreCase(ws.getStatus())) {
                activeShiftsCount++;
                if (ws.getStartTime() != null && ws.getEndTime() != null && ws.getStartTime().isBefore(ws.getEndTime())) {
                    totalHours += Duration.between(ws.getStartTime(), ws.getEndTime()).toMinutes() / 60.0;
                }
            }
        }

        Map<LocalDate, List<OpenShiftDto>> openByDay = weekOpenShifts.stream()
                .collect(Collectors.groupingBy(OpenShiftEntity::getDateKey, Collectors.mapping(this::toDto, Collectors.toList())));
        Map<LocalDate, List<ShiftRegistrationDto>> regsByDay = myRegistrations.stream()
                .collect(Collectors.groupingBy(ShiftRegistrationEntity::getDateKey, Collectors.mapping(this::toDto, Collectors.toList())));

        List<StaffWeekDayDto> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate d = monday.plusDays(i);
            days.add(new StaffWeekDayDto(
                    d.toString(),
                    shiftsByDay.getOrDefault(d, List.of()),
                    openByDay.getOrDefault(d, List.of()),
                    regsByDay.getOrDefault(d, List.of())
            ));
        }

        int openAvailable = (int) weekOpenShifts.stream()
                .filter(s -> s.getSlotsTaken() < s.getSlotsTotal())
                .count();
        int pendingRegs = (int) myRegistrations.stream()
                .filter(r -> "PENDING".equalsIgnoreCase(r.getStatus()) || "REGISTERED".equalsIgnoreCase(r.getStatus()))
                .count();

        double roundedHours = Math.round(totalHours * 10.0) / 10.0;
        return new StaffWeekScheduleDto(
                monday.toString(),
                sunday.toString(),
                days,
                new StaffScheduleSummaryDto(activeShiftsCount, roundedHours, openAvailable, pendingRegs)
        );
    }

    /**
     * Lấy danh sách đồng nghiệp active và các ca tương lai của họ từ work_shifts để nhân viên chọn đổi ca.
     */
    @Transactional(readOnly = true)
    public List<SwapPeerDto> listSwapPeers(UUID currentStaffId) {
        if (workShiftRepository == null || userRepository == null) {
            return List.of();
        }
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        LocalDate horizon = today.plusDays(14);

        List<UserEntity> peers = userRepository.findAll().stream()
                .filter(u -> u.getDeletedAt() == null && Boolean.TRUE.equals(u.getIsActive()))
                .filter(u -> !Objects.equals(u.getId(), currentStaffId))
                .filter(u -> u.getRole() == null || !"OWNER".equalsIgnoreCase(u.getRole().getCode()))
                .toList();

        List<WorkShiftEntity> upcomingShifts = workShiftRepository
                .findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(today, horizon);
        Map<UUID, List<StaffShiftDto>> shiftsByUser = upcomingShifts.stream()
                .filter(ws -> !"ON_LEAVE".equalsIgnoreCase(ws.getStatus()) && !"ABSENT".equalsIgnoreCase(ws.getStatus()))
                .collect(Collectors.groupingBy(
                        WorkShiftEntity::getUserId,
                        Collectors.mapping(this::toStaffShiftDto, Collectors.toList())
                ));

        List<SwapPeerDto> result = new ArrayList<>();
        for (UserEntity peer : peers) {
            List<StaffShiftDto> peerShifts = shiftsByUser.getOrDefault(peer.getId(), List.of());
            if (!peerShifts.isEmpty()) {
                String roleCode = peer.getRole() != null ? peer.getRole().getCode() : "STAFF";
                result.add(new SwapPeerDto(peer.getId(), peer.getFullName(), roleCode, peerShifts));
            }
        }
        return result;
    }

    /**
     * Tạo yêu cầu đổi ca thật lưu bảng shift_swaps (trạng thái PENDING_MANAGER) để Quản lý duyệt trên /roster.
     */
    @Transactional
    public ShiftSwapResponse createShiftSwap(UUID currentStaffId, CreateShiftSwapRequest req) {
        if (workShiftRepository == null || shiftSwapRepository == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Dịch vụ đổi ca chưa sẵn sàng.");
        }
        if (req == null || req.requesterShiftId() == null || req.targetUserId() == null || req.targetShiftId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn đầy đủ ca của bạn, đồng nghiệp và ca muốn đổi.");
        }
        if (Objects.equals(currentStaffId, req.targetUserId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể gửi yêu cầu đổi ca với chính mình.");
        }
        if (Objects.equals(req.requesterShiftId(), req.targetShiftId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ca gốc và ca đích không được trùng nhau.");
        }

        WorkShiftEntity myShift = workShiftRepository.findById(req.requesterShiftId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca làm việc của bạn."));
        if (!Objects.equals(myShift.getUserId(), currentStaffId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không sở hữu ca làm việc này.");
        }
        WorkShiftEntity peerShift = workShiftRepository.findById(req.targetShiftId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca làm việc của đồng nghiệp."));
        if (!Objects.equals(peerShift.getUserId(), req.targetUserId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ca được chọn không thuộc đồng nghiệp này.");
        }

        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        if ((myShift.getShiftDate() != null && myShift.getShiftDate().isBefore(today))
                || (peerShift.getShiftDate() != null && peerShift.getShiftDate().isBefore(today))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể đổi ca cho ngày đã qua.");
        }

        // Chặn đổi ca nếu một trong hai ca đang ON_LEAVE / ABSENT / COMPLETED
        if (isNonSwappableShiftStatus(myShift.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Ca làm việc của bạn không ở trạng thái có thể đổi (" + myShift.getStatus() + ").");
        }
        if (isNonSwappableShiftStatus(peerShift.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Ca làm việc của đồng nghiệp không ở trạng thái có thể đổi (" + peerShift.getStatus() + ").");
        }

        // Idempotency & chống bấm đúp: nếu đã có yêu cầu đang chờ duyệt cho đúng cặp ca thì trả về bản ghi hiện có
        var existingPending = shiftSwapRepository
                .findFirstByRequesterIdAndRequesterShiftIdAndTargetShiftIdAndStatusIn(
                        currentStaffId,
                        myShift.getId(),
                        peerShift.getId(),
                        List.of("PENDING_MANAGER", "PENDING_PEER")
                );
        if (existingPending.isPresent()) {
            ShiftSwapEntity existing = existingPending.get();
            return new ShiftSwapResponse(
                    existing.getId(),
                    existing.getRequesterId(),
                    existing.getRequesterShiftId(),
                    existing.getTargetUserId(),
                    existing.getTargetShiftId(),
                    existing.getReason(),
                    existing.getStatus(),
                    existing.getCreatedAt() != null ? existing.getCreatedAt().toString() : Instant.now().toString()
            );
        }

        String reason = req.reason() != null && !req.reason().isBlank()
                ? req.reason().trim()
                : "Đề nghị đổi ca làm việc";

        Instant now = Instant.now();
        ShiftSwapEntity entity = ShiftSwapEntity.builder()
                .id(UUID.randomUUID())
                .requesterId(currentStaffId)
                .requesterShiftId(myShift.getId())
                .targetUserId(req.targetUserId())
                .targetShiftId(peerShift.getId())
                .reason(reason)
                .status("PENDING_MANAGER")
                .createdAt(now)
                .updatedAt(now)
                .build();
        ShiftSwapEntity saved = shiftSwapRepository.save(entity);

        return new ShiftSwapResponse(
                saved.getId(),
                saved.getRequesterId(),
                saved.getRequesterShiftId(),
                saved.getTargetUserId(),
                saved.getTargetShiftId(),
                saved.getReason(),
                saved.getStatus(),
                saved.getCreatedAt().toString()
        );
    }

    private static boolean isNonSwappableShiftStatus(String status) {
        if (status == null) {
            return false;
        }
        String normalized = status.trim().toUpperCase();
        return "ON_LEAVE".equals(normalized) || "ABSENT".equals(normalized) || "COMPLETED".equals(normalized);
    }

    private StaffShiftDto toStaffShiftDto(WorkShiftEntity ws) {
        String st = ws.getStartTime() != null ? ws.getStartTime().toString().substring(0, 5) : "08:00";
        String et = ws.getEndTime() != null ? ws.getEndTime().toString().substring(0, 5) : "14:00";
        String type = ws.getShiftType() != null ? ws.getShiftType().toUpperCase() : "MORNING";
        String title = switch (type) {
            case "MORNING" -> "Ca Sáng";
            case "AFTERNOON" -> "Ca Chiều";
            case "NIGHT" -> "Ca Tối";
            case "SPLIT" -> "Ca Gãy";
            default -> "Ca làm việc";
        };
        if ("ON_LEAVE".equalsIgnoreCase(ws.getStatus())) {
            title = title + " (Nghỉ phép)";
        }
        return new StaffShiftDto(
                ws.getId(),
                ws.getShiftDate() != null ? ws.getShiftDate().toString() : "",
                st,
                et,
                ws.getRoleInShift() != null ? ws.getRoleInShift() : "STAFF",
                type,
                title,
                "Phố Cổ",
                ws.getStatus() != null ? ws.getStatus() : "SCHEDULED",
                Boolean.TRUE.equals(ws.getIsPublished())
        );
    }

    /**
     * Lấy danh sách các ca mở cho ngày cụ thể.
     */
    @Transactional(readOnly = true)
    public List<OpenShiftDto> listOpenShifts(LocalDate dateKey) {
        return openShiftRepository.findByDateKey(dateKey)
                .stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    /**
     * Đăng ký một ca cho nhân viên.
     * Kiểm tra idempotencyKey, khóa ghi Pessimistic Lock chống overselling, và chống đăng ký trùng ca.
     */
    @Transactional
    public ShiftRegistrationDto registerShift(ShiftRegistrationDto request) {
        if (request.getStaffId() == null) {
            throw new IllegalArgumentException("staffId không được để trống");
        }

        // 1. Kiểm tra Idempotency
        if (request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank()) {
            var existing = shiftRegistrationRepository.findByIdempotencyKey(request.getIdempotencyKey());
            if (existing.isPresent()) {
                return toDto(existing.get());
            }
        }

        // 2. Khóa ghi ca mở chống overselling (Pessimistic Write Lock)
        OpenShiftEntity openShift = openShiftRepository.findByIdWithLock(request.getOpenShiftId())
                .orElseThrow(() -> new IllegalArgumentException("Ca làm việc không tồn tại"));

        // 3. Kiểm tra slot còn khả dụng
        if (openShift.getSlotsTaken() >= openShift.getSlotsTotal()) {
            throw new IllegalArgumentException("Ca làm việc đã hết chỗ khả dụng");
        }

        // 4. Kiểm tra nhân viên chưa đăng ký trùng ca làm việc này
        boolean alreadyRegistered = shiftRegistrationRepository
                .findByStaffIdAndDateKey(request.getStaffId(), request.getDateKey())
                .stream()
                .anyMatch(reg -> reg.getOpenShift().getId().equals(openShift.getId()));
        if (alreadyRegistered) {
            throw new IllegalArgumentException("Nhân viên đã đăng ký ca làm việc này");
        }

        // 5. Tạo bản ghi đăng ký và cập nhật slot an toàn
        ShiftRegistrationEntity entity = new ShiftRegistrationEntity();
        entity.setStaffId(request.getStaffId());
        entity.setOpenShift(openShift);
        entity.setDateKey(request.getDateKey());
        entity.setStatus(request.getStatus() != null ? request.getStatus() : "REGISTERED");
        entity.setNote(request.getNote());
        entity.setIdempotencyKey(request.getIdempotencyKey());
        shiftRegistrationRepository.save(entity);

        openShift.setSlotsTaken(openShift.getSlotsTaken() + 1);
        openShiftRepository.save(openShift);

        return toDto(entity);
    }

    /**
     * Huỷ đăng ký ca làm việc (hỗ trợ kiểm tra quyền sở hữu chống IDOR và khóa ghi Pessimistic Lock).
     */
    @Transactional
    public void cancelRegistration(UUID registrationId, UUID currentUserId, boolean isManagerOrOwner) {
        ShiftRegistrationEntity entity = shiftRegistrationRepository.findById(registrationId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy bản ghi đăng ký ca"));

        if (currentUserId != null && !isManagerOrOwner && !currentUserId.equals(entity.getStaffId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền hủy ca của nhân viên khác");
        }

        OpenShiftEntity openShift = openShiftRepository.findByIdWithLock(entity.getOpenShift().getId())
                .orElse(entity.getOpenShift());
        openShift.setSlotsTaken(Math.max(0, openShift.getSlotsTaken() - 1));
        openShiftRepository.save(openShift);

        shiftRegistrationRepository.delete(entity);
    }

    @Transactional
    public void cancelRegistration(UUID registrationId) {
        cancelRegistration(registrationId, null, false);
    }

    private OpenShiftDto toDto(OpenShiftEntity e) {
        return new OpenShiftDto(
                e.getId(),
                e.getDateKey(),
                e.getStartTime(),
                e.getEndTime(),
                e.getRole(),
                e.getTitle(),
                e.getZone(),
                e.getSlotsTotal(),
                e.getSlotsTaken(),
                e.getPostedById(),
                e.getNote()
        );
    }

    private ShiftRegistrationDto toDto(ShiftRegistrationEntity e) {
        return new ShiftRegistrationDto(
                e.getId(),
                e.getStaffId(),
                e.getOpenShift().getId(),
                e.getDateKey(),
                e.getStatus(),
                e.getNote(),
                e.getIdempotencyKey()
        );
    }
}
