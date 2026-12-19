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
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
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

    public record CreateOpenShiftRequest(
            LocalDate dateKey,
            String shiftType,
            LocalTime startTime,
            LocalTime endTime,
            String role,
            String title,
            String zone,
            Integer slotsTotal,
            String note
    ) {}

    public record AdminShiftRegistrationDto(
            UUID id,
            UUID staffId,
            String staffName,
            String staffRole,
            UUID openShiftId,
            String dateKey,
            String shiftTitle,
            String startTime,
            String endTime,
            String zone,
            String role,
            String status,
            String note,
            String createdAt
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
     * Quản lý tạo ca trống (open_shifts) để nhân viên đăng ký trên /staff/schedule.
     */
    @Transactional
    public OpenShiftDto createOpenShift(CreateOpenShiftRequest req, UUID postedById) {
        if (req == null || req.dateKey() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn ngày mở ca.");
        }
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        if (req.dateKey().isBefore(today)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể mở ca trống cho ngày đã qua.");
        }
        int slotsTotal = req.slotsTotal() != null ? req.slotsTotal() : 1;
        if (slotsTotal < 1 || slotsTotal > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng cần tuyển phải từ 1 đến 50.");
        }

        String normalizedType = req.shiftType() != null ? req.shiftType().trim().toUpperCase() : "MORNING";
        LocalTime startTime = req.startTime() != null ? req.startTime() : switch (normalizedType) {
            case "AFTERNOON" -> LocalTime.of(14, 0);
            case "NIGHT" -> LocalTime.of(17, 0);
            case "SPLIT" -> LocalTime.of(10, 0);
            default -> LocalTime.of(8, 0);
        };
        LocalTime endTime = req.endTime() != null ? req.endTime() : switch (normalizedType) {
            case "AFTERNOON" -> LocalTime.of(22, 0);
            case "NIGHT" -> LocalTime.of(23, 0);
            case "SPLIT" -> LocalTime.of(21, 0);
            default -> LocalTime.of(14, 0);
        };
        if (!startTime.isBefore(endTime)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giờ bắt đầu phải sớm hơn giờ kết thúc.");
        }

        String role = (req.role() != null && !req.role().isBlank()) ? req.role().trim().toUpperCase() : "WAITER";

        // Chống mở trùng ca trống cho cùng ngày, cùng vai trò và cùng khung giờ
        boolean duplicateExists = openShiftRepository.findByDateKey(req.dateKey()).stream()
                .anyMatch(existing -> existing.getRole() != null
                        && existing.getRole().equalsIgnoreCase(role)
                        && startTime.equals(existing.getStartTime())
                        && endTime.equals(existing.getEndTime()));
        if (duplicateExists) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ca trống cho vai trò này trong cùng khung giờ ngày " + req.dateKey() + " đã tồn tại. Vui lòng xóa ca cũ hoặc chọn khung giờ khác."
            );
        }

        String defaultTitle = switch (normalizedType) {
            case "AFTERNOON" -> "Ca Chiều";
            case "NIGHT" -> "Ca Tối";
            case "SPLIT" -> "Ca Gãy";
            default -> "Ca Sáng";
        };
        String title = (req.title() != null && !req.title().isBlank()) ? req.title().trim() : defaultTitle;
        String zone = (req.zone() != null && !req.zone().isBlank()) ? req.zone().trim() : "Sảnh chính";

        OffsetDateTime now = OffsetDateTime.now();
        OpenShiftEntity entity = new OpenShiftEntity();
        entity.setDateKey(req.dateKey());
        entity.setStartTime(startTime);
        entity.setEndTime(endTime);
        entity.setRole(role);
        entity.setTitle(title);
        entity.setZone(zone);
        entity.setSlotsTotal(slotsTotal);
        entity.setSlotsTaken(0);
        entity.setPostedById(postedById != null ? postedById : UUID.randomUUID());
        entity.setNote(req.note() != null && !req.note().isBlank() ? req.note().trim() : null);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        OpenShiftEntity saved = openShiftRepository.save(entity);
        return toDto(saved);
    }

    /**
     * Lấy danh sách ca trống đang mở trong tuần (phục vụ màn hình /roster của Quản lý).
     */
    @Transactional(readOnly = true)
    public List<OpenShiftDto> listOpenShiftsForWeek(LocalDate weekStart) {
        LocalDate start = weekStart != null
                ? weekStart
                : LocalDate.now(RESTAURANT_ZONE).with(DayOfWeek.MONDAY);
        LocalDate end = start.plusDays(6);
        return openShiftRepository.findByDateKeyBetween(start, end).stream()
                .sorted(Comparator.comparing(OpenShiftEntity::getDateKey)
                        .thenComparing(OpenShiftEntity::getStartTime)
                        .thenComparing(OpenShiftEntity::getRole))
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    /**
     * Quản lý xóa ca trống chưa có nhân viên đăng ký.
     */
    @Transactional
    public void deleteOpenShift(UUID openShiftId) {
        OpenShiftEntity openShift = openShiftRepository.findByIdWithLock(openShiftId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca trống."));
        if (openShift.getSlotsTaken() != null && openShift.getSlotsTaken() > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Không thể xóa ca trống đã có nhân viên đăng ký (" + openShift.getSlotsTaken() + " người)."
            );
        }
        List<ShiftRegistrationEntity> linkedRegistrations = shiftRegistrationRepository.findByOpenShiftId(openShiftId);
        if (!linkedRegistrations.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Không thể xóa ca trống đã có lịch sử đăng ký của nhân viên."
            );
        }
        openShiftRepository.delete(openShift);
    }

    /**
     * Lấy danh sách đơn đăng ký ca trống trong tuần cho Quản lý xem & phê duyệt trên /roster.
     */
    @Transactional(readOnly = true)
    public List<AdminShiftRegistrationDto> listShiftRegistrationsForWeek(LocalDate weekStart) {
        LocalDate start = weekStart != null
                ? weekStart
                : LocalDate.now(RESTAURANT_ZONE).with(DayOfWeek.MONDAY);
        LocalDate end = start.plusDays(6);
        List<ShiftRegistrationEntity> regs = shiftRegistrationRepository.findByDateKeyBetween(start, end);
        if (regs.isEmpty()) {
            return List.of();
        }
        Map<UUID, UserEntity> userMap = userRepository != null
                ? userRepository.findAllById(regs.stream().map(ShiftRegistrationEntity::getStaffId).collect(Collectors.toSet()))
                        .stream().collect(Collectors.toMap(UserEntity::getId, u -> u))
                : Map.of();

        return regs.stream()
                .sorted(Comparator
                        .comparingInt((ShiftRegistrationEntity r) -> isPendingRegistration(r.getStatus()) ? 0 : 1)
                        .thenComparing(ShiftRegistrationEntity::getDateKey)
                        .thenComparing(r -> r.getOpenShift().getStartTime()))
                .map(r -> toAdminRegistrationDto(r, userMap.get(r.getStaffId())))
                .collect(Collectors.toList());
    }

    /**
     * Quản lý phê duyệt đơn đăng ký ca trống:
     * Chuyển status -> APPROVED và tự động thêm bản ghi work_shifts (PUBLISHED) lên ma trận lịch tuần.
     */
    @Transactional
    public AdminShiftRegistrationDto approveShiftRegistration(UUID registrationId) {
        ShiftRegistrationEntity reg = shiftRegistrationRepository.findById(registrationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn đăng ký ca."));
        if (!isPendingRegistration(reg.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Đơn đăng ký ca này đã được xử lý trước đó.");
        }

        OpenShiftEntity openShift = reg.getOpenShift();
        LocalDate shiftDate = reg.getDateKey();
        LocalTime startTime = openShift.getStartTime();
        LocalTime endTime = openShift.getEndTime();
        String shiftType = inferShiftType(startTime, endTime);

        if (workShiftRepository != null) {
            List<WorkShiftEntity> existingDayShifts = workShiftRepository
                    .findByUserIdAndShiftDateOrderByStartTimeAsc(reg.getStaffId(), shiftDate);
            for (WorkShiftEntity existing : existingDayShifts) {
                if ("ON_LEAVE".equalsIgnoreCase(existing.getStatus())) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Nhân sự đang trong kỳ nghỉ phép vào ngày " + shiftDate + ", không thể phê duyệt ca này."
                    );
                }
                if (shiftType.equalsIgnoreCase(existing.getShiftType())) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Nhân sự đã có cùng loại ca trong ngày " + shiftDate + "."
                    );
                }
                if (existing.getStartTime() != null && existing.getEndTime() != null
                        && startTime.isBefore(existing.getEndTime())
                        && endTime.isAfter(existing.getStartTime())) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Khung giờ ca đăng ký bị trùng với ca hiện có của nhân sự trong ngày " + shiftDate + "."
                    );
                }
            }

            Instant now = Instant.now();
            WorkShiftEntity ws = WorkShiftEntity.builder()
                    .id(UUID.randomUUID())
                    .userId(reg.getStaffId())
                    .shiftDate(shiftDate)
                    .shiftType(shiftType)
                    .startTime(startTime)
                    .endTime(endTime)
                    .roleInShift(openShift.getRole() != null ? openShift.getRole() : "STAFF")
                    .status("SCHEDULED")
                    .isPublished(true)
                    .publishedAt(now)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            workShiftRepository.save(ws);
        }

        reg.setStatus("APPROVED");
        reg.setUpdatedAt(OffsetDateTime.now());
        shiftRegistrationRepository.save(reg);

        UserEntity user = userRepository != null ? userRepository.findById(reg.getStaffId()).orElse(null) : null;
        return toAdminRegistrationDto(reg, user);
    }

    /**
     * Quản lý từ chối đơn đăng ký ca trống:
     * Chuyển status -> REJECTED và hoàn trả 1 chỗ trống (slotsTaken - 1) trên open_shifts.
     */
    @Transactional
    public AdminShiftRegistrationDto rejectShiftRegistration(UUID registrationId) {
        ShiftRegistrationEntity reg = shiftRegistrationRepository.findById(registrationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn đăng ký ca."));
        if (!isPendingRegistration(reg.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Đơn đăng ký ca này đã được xử lý trước đó.");
        }

        OpenShiftEntity openShift = openShiftRepository.findByIdWithLock(reg.getOpenShift().getId())
                .orElse(reg.getOpenShift());
        openShift.setSlotsTaken(Math.max(0, openShift.getSlotsTaken() - 1));
        openShift.setUpdatedAt(OffsetDateTime.now());
        openShiftRepository.save(openShift);

        reg.setStatus("REJECTED");
        reg.setUpdatedAt(OffsetDateTime.now());
        shiftRegistrationRepository.save(reg);

        UserEntity user = userRepository != null ? userRepository.findById(reg.getStaffId()).orElse(null) : null;
        return toAdminRegistrationDto(reg, user);
    }

    private boolean isPendingRegistration(String status) {
        return "PENDING".equalsIgnoreCase(status) || "REGISTERED".equalsIgnoreCase(status);
    }

    private String inferShiftType(LocalTime start, LocalTime end) {
        if (LocalTime.of(8, 0).equals(start) && LocalTime.of(14, 0).equals(end)) return "MORNING";
        if (LocalTime.of(14, 0).equals(start) && LocalTime.of(22, 0).equals(end)) return "AFTERNOON";
        if (LocalTime.of(17, 0).equals(start) && LocalTime.of(23, 0).equals(end)) return "NIGHT";
        if (LocalTime.of(10, 0).equals(start) && LocalTime.of(21, 0).equals(end)) return "SPLIT";
        if (start.isBefore(LocalTime.of(12, 0))) return "MORNING";
        if (start.isBefore(LocalTime.of(16, 0))) return "AFTERNOON";
        return "NIGHT";
    }

    private AdminShiftRegistrationDto toAdminRegistrationDto(ShiftRegistrationEntity r, UserEntity user) {
        OpenShiftEntity os = r.getOpenShift();
        String staffName = user != null ? user.getFullName() : "Nhân viên";
        String staffRole = (user != null && user.getRole() != null) ? user.getRole().getCode() : os.getRole();
        return new AdminShiftRegistrationDto(
                r.getId(),
                r.getStaffId(),
                staffName,
                staffRole,
                os.getId(),
                r.getDateKey().toString(),
                os.getTitle(),
                os.getStartTime() != null ? os.getStartTime().toString().substring(0, 5) : "",
                os.getEndTime() != null ? os.getEndTime().toString().substring(0, 5) : "",
                os.getZone(),
                os.getRole(),
                r.getStatus(),
                r.getNote(),
                r.getCreatedAt() != null ? r.getCreatedAt().toString() : null
        );
    }

    /**
     * Đăng ký một ca cho nhân viên.
     * Kiểm tra ngày hợp lệ (>= hôm nay), idempotencyKey, khóa ghi Pessimistic Lock chống overselling, và chống đăng ký trùng ca.
     */
    @Transactional
    public ShiftRegistrationDto registerShift(ShiftRegistrationDto request) {
        if (request.getStaffId() == null) {
            throw new IllegalArgumentException("staffId không được để trống");
        }
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        if (request.getDateKey() != null && request.getDateKey().isBefore(today)) {
            throw new IllegalArgumentException("Không thể đăng ký ca làm việc cho ngày đã qua");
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
        if (openShift.getDateKey() != null && openShift.getDateKey().isBefore(today)) {
            throw new IllegalArgumentException("Không thể đăng ký ca làm việc cho ngày đã qua");
        }

        // 3. Kiểm tra slot còn khả dụng
        if (openShift.getSlotsTaken() >= openShift.getSlotsTotal()) {
            throw new IllegalArgumentException("Ca làm việc đã hết chỗ khả dụng");
        }

        // 4. Kiểm tra nhân viên chưa đăng ký trùng ca hoặc trùng khung giờ với đơn đăng ký khác trong ngày
        LocalDate targetDate = openShift.getDateKey() != null ? openShift.getDateKey() : request.getDateKey();
        List<ShiftRegistrationEntity> existingRegs = shiftRegistrationRepository
                .findByStaffIdAndDateKey(request.getStaffId(), targetDate);
        for (ShiftRegistrationEntity reg : existingRegs) {
            if ("REJECTED".equalsIgnoreCase(reg.getStatus()) || "CANCELLED".equalsIgnoreCase(reg.getStatus())) {
                continue;
            }
            OpenShiftEntity regShift = reg.getOpenShift();
            if (regShift != null && regShift.getId().equals(openShift.getId())) {
                throw new IllegalArgumentException("Nhân viên đã đăng ký ca làm việc này");
            }
            if (regShift != null
                    && openShift.getStartTime() != null && openShift.getEndTime() != null
                    && regShift.getStartTime() != null && regShift.getEndTime() != null
                    && openShift.getStartTime().isBefore(regShift.getEndTime())
                    && openShift.getEndTime().isAfter(regShift.getStartTime())) {
                throw new IllegalArgumentException("Khung giờ ca trống này bị trùng với một đơn đăng ký ca khác của bạn trong ngày");
            }
        }

        // 4b. Kiểm tra không trùng khung giờ với ca hiện có (work_shifts) và không rơi vào ngày nghỉ phép (ON_LEAVE)
        if (workShiftRepository != null && targetDate != null) {
            List<WorkShiftEntity> existingWorkShifts = workShiftRepository
                    .findByUserIdAndShiftDateOrderByStartTimeAsc(request.getStaffId(), targetDate);
            for (WorkShiftEntity ws : existingWorkShifts) {
                if ("ON_LEAVE".equalsIgnoreCase(ws.getStatus())) {
                    throw new IllegalArgumentException("Bạn đang trong kỳ nghỉ phép vào ngày này, không thể đăng ký thêm ca");
                }
                if ("ABSENT".equalsIgnoreCase(ws.getStatus())) {
                    continue;
                }
                if (openShift.getStartTime() != null && openShift.getEndTime() != null
                        && ws.getStartTime() != null && ws.getEndTime() != null
                        && openShift.getStartTime().isBefore(ws.getEndTime())
                        && openShift.getEndTime().isAfter(ws.getStartTime())) {
                    throw new IllegalArgumentException("Khung giờ ca trống này bị trùng với ca làm việc hiện có của bạn trong ngày");
                }
            }
        }

        // 5. Tạo bản ghi đăng ký và cập nhật slot an toàn
        ShiftRegistrationEntity entity = new ShiftRegistrationEntity();
        entity.setStaffId(request.getStaffId());
        entity.setOpenShift(openShift);
        entity.setDateKey(targetDate);
        entity.setStatus(request.getStatus() != null ? request.getStatus() : "PENDING");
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
        if ("APPROVED".equalsIgnoreCase(entity.getStatus()) && !isManagerOrOwner) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Đơn đăng ký ca đã được phê duyệt, không thể tự hủy. Vui lòng liên hệ quản lý hoặc gửi yêu cầu đổi ca."
            );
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
