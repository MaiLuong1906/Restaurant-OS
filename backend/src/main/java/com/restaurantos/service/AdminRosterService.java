package com.restaurantos.service;

import com.restaurantos.common.dto.LeaveRequestDto;
import com.restaurantos.dto.admin.AdminRosterDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.LeaveRequestEntity;
import com.restaurantos.entity.ShiftSwapEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.entity.WorkShiftEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.LeaveRequestRepository;
import com.restaurantos.repository.ShiftSwapRepository;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.repository.WorkShiftRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Xếp lịch tuần, Duyệt đổi ca, Nghỉ phép & Gợi ý tối ưu lịch phân ca (UC_MGR_09, UC_OWN_09).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminRosterService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> VALID_SHIFT_TYPES = Set.of("MORNING", "AFTERNOON", "NIGHT", "SPLIT", "OFF");

    private final WorkShiftRepository workShiftRepository;
    private final ShiftSwapRepository shiftSwapRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final StaffLeaveService staffLeaveService;
    private final UserRepository userRepository;
    private final AdminAuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public AdminRosterDtos.WeeklyRosterResponse getWeeklyRoster(LocalDate weekStartParam) {
        LocalDate baseDate = weekStartParam != null ? weekStartParam : LocalDate.now(RESTAURANT_ZONE);
        LocalDate weekStart = baseDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate weekEnd = weekStart.plusDays(6);

        List<UserEntity> activeUsers = userRepository.findAll().stream()
                .filter(u -> u.getDeletedAt() == null && Boolean.TRUE.equals(u.getIsActive()))
                .toList();

        List<WorkShiftEntity> weekShifts = workShiftRepository
                .findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(weekStart, weekEnd);

        Map<UUID, List<WorkShiftEntity>> shiftsByUser = weekShifts.stream()
                .collect(Collectors.groupingBy(WorkShiftEntity::getUserId));

        List<AdminRosterDtos.StaffRosterRowDto> rows = activeUsers.stream().map(u -> {
            String roleCode = u.getRole() != null ? u.getRole().getCode() : "STAFF";
            String roleName = u.getRole() != null ? u.getRole().getName() : "Nhân viên";
            String dept = resolveDepartment(roleCode);

            Map<String, AdminRosterDtos.WorkShiftCellDto> byDate = new LinkedHashMap<>();
            Map<String, List<AdminRosterDtos.WorkShiftCellDto>> listByDate = new LinkedHashMap<>();
            for (WorkShiftEntity ws : shiftsByUser.getOrDefault(u.getId(), List.of())) {
                AdminRosterDtos.WorkShiftCellDto cell = new AdminRosterDtos.WorkShiftCellDto(
                        ws.getId(),
                        ws.getShiftDate(),
                        ws.getShiftType(),
                        ws.getStartTime(),
                        ws.getEndTime(),
                        ws.getRoleInShift(),
                        ws.getStatus(),
                        Boolean.TRUE.equals(ws.getIsPublished())
                );
                String dateKey = ws.getShiftDate().toString();
                byDate.putIfAbsent(dateKey, cell);
                listByDate.computeIfAbsent(dateKey, k -> new ArrayList<>()).add(cell);
            }
            return new AdminRosterDtos.StaffRosterRowDto(
                    u.getId(),
                    u.getEmployeeCode(),
                    u.getFullName(),
                    roleCode,
                    roleName,
                    dept,
                    byDate,
                    listByDate
            );
        }).toList();

        List<LeaveRequestDto> leaves = staffLeaveService.listAllLeaveRequests("ALL").stream()
                .filter(l -> "PENDING".equalsIgnoreCase(l.getStatus())
                        || (l.getStartDate() != null && l.getEndDate() != null
                        && !l.getEndDate().isBefore(weekStart) && !l.getStartDate().isAfter(weekEnd)))
                .toList();
        int pendingLeaves = (int) leaves.stream().filter(l -> "PENDING".equalsIgnoreCase(l.getStatus())).count();

        List<ShiftSwapEntity> rawSwaps = shiftSwapRepository.findAllByOrderByCreatedAtDesc();
        Map<UUID, String> userNameMap = activeUsers.stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getFullName, (a, b) -> a));
        Set<UUID> swapShiftIds = rawSwaps.stream()
                .flatMap(s -> java.util.stream.Stream.of(s.getRequesterShiftId(), s.getTargetShiftId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, WorkShiftEntity> swapShiftMap = swapShiftIds.isEmpty()
                ? Map.of()
                : workShiftRepository.findAllById(swapShiftIds).stream()
                        .collect(Collectors.toMap(WorkShiftEntity::getId, s -> s, (a, b) -> a));

        List<AdminRosterDtos.ShiftSwapAdminDto> swaps = rawSwaps.stream()
                .filter(s -> {
                    if ("PENDING_MANAGER".equalsIgnoreCase(s.getStatus())
                            || "PENDING_PEER".equalsIgnoreCase(s.getStatus())) {
                        return true;
                    }
                    WorkShiftEntity reqS = swapShiftMap.get(s.getRequesterShiftId());
                    WorkShiftEntity tgtS = swapShiftMap.get(s.getTargetShiftId());
                    boolean reqInWeek = reqS != null && reqS.getShiftDate() != null
                            && !reqS.getShiftDate().isBefore(weekStart) && !reqS.getShiftDate().isAfter(weekEnd);
                    boolean tgtInWeek = tgtS != null && tgtS.getShiftDate() != null
                            && !tgtS.getShiftDate().isBefore(weekStart) && !tgtS.getShiftDate().isAfter(weekEnd);
                    return reqInWeek || tgtInWeek;
                })
                .map(s -> {
                    WorkShiftEntity reqShift = swapShiftMap.get(s.getRequesterShiftId());
                    WorkShiftEntity tgtShift = swapShiftMap.get(s.getTargetShiftId());
                    return new AdminRosterDtos.ShiftSwapAdminDto(
                            s.getId(),
                            s.getRequesterId(),
                            userNameMap.getOrDefault(s.getRequesterId(), "Nhân viên"),
                            reqShift != null ? reqShift.getShiftDate() : null,
                            reqShift != null ? reqShift.getShiftType() : "—",
                            s.getTargetUserId(),
                            userNameMap.getOrDefault(s.getTargetUserId(), "Đồng nghiệp"),
                            tgtShift != null ? tgtShift.getShiftDate() : null,
                            tgtShift != null ? tgtShift.getShiftType() : "—",
                            s.getStatus(),
                            s.getReason(),
                            s.getCreatedAt()
                    );
                }).toList();

        int pendingSwaps = (int) swaps.stream()
                .filter(s -> "PENDING_MANAGER".equalsIgnoreCase(s.status()))
                .count();

        boolean allPublished = !weekShifts.isEmpty() && weekShifts.stream().allMatch(s -> Boolean.TRUE.equals(s.getIsPublished()));

        return new AdminRosterDtos.WeeklyRosterResponse(
                weekStart,
                weekEnd,
                allPublished,
                weekShifts.size(),
                pendingLeaves,
                pendingSwaps,
                rows,
                leaves,
                swaps
        );
    }

    @Transactional
    public AdminRosterDtos.WorkShiftCellDto upsertWorkShift(AdminRosterDtos.UpsertWorkShiftRequest request) {
        return upsertWorkShift(request, null);
    }

    @Transactional
    public AdminRosterDtos.WorkShiftCellDto upsertWorkShift(AdminRosterDtos.UpsertWorkShiftRequest request, UUID actorId) {
        UserEntity staff = userRepository.findById(request.userId())
                .filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân sự."));

        if (request.shiftDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày làm việc không được để trống.");
        }
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        if (request.shiftDate().isBefore(today)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Không thể chỉnh sửa hoặc xóa ca làm việc trong quá khứ (" + request.shiftDate() + ").");
        }

        String normalizedType = request.shiftType() != null ? request.shiftType().trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_SHIFT_TYPES.contains(normalizedType)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Loại ca không hợp lệ: " + request.shiftType() + " (chỉ chấp nhận MORNING, AFTERNOON, NIGHT, SPLIT, OFF).");
        }

        Optional<WorkShiftEntity> existingOpt = workShiftRepository.findFirstByUserIdAndShiftDate(
                request.userId(), request.shiftDate());

        Instant now = Instant.now();
        boolean wasPublished = existingOpt.map(e -> Boolean.TRUE.equals(e.getIsPublished())).orElse(false);

        if ("OFF".equals(normalizedType)) {
            if (existingOpt.isPresent()) {
                WorkShiftEntity existing = existingOpt.get();
                workShiftRepository.delete(existing);
                if (wasPublished) {
                    auditLogRepository.save(AdminAuditLogEntity.builder()
                            .id(UUID.randomUUID())
                            .actionType("ROSTER_SHIFT_CHANGED")
                            .targetType("WORK_SHIFT")
                            .targetId(existing.getId())
                            .actorId(actorId)
                            .reason("Hủy ca đã ban hành (" + existing.getShiftType() + ") ngày " + existing.getShiftDate()
                                    + " của " + staff.getFullName())
                            .createdAt(now)
                            .build());
                }
            }
            return null;
        }

        LocalTime startTime = request.startTime() != null ? request.startTime() : defaultStartTime(normalizedType);
        LocalTime endTime = request.endTime() != null ? request.endTime() : defaultEndTime(normalizedType);
        if (!startTime.isBefore(endTime)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Giờ bắt đầu ca (" + startTime + ") phải sớm hơn giờ kết thúc (" + endTime + ").");
        }

        String roleInShift = (request.roleInShift() != null && !request.roleInShift().isBlank())
                ? request.roleInShift().trim().toUpperCase(Locale.ROOT)
                : (staff.getRole() != null ? staff.getRole().getCode() : "STAFF");

        WorkShiftEntity entity = existingOpt.orElseGet(() -> WorkShiftEntity.builder()
                .id(UUID.randomUUID())
                .userId(staff.getId())
                .shiftDate(request.shiftDate())
                .status("SCHEDULED")
                .isPublished(false)
                .createdAt(now)
                .build());

        String prevType = entity.getShiftType();
        entity.setShiftType(normalizedType);
        entity.setStartTime(startTime);
        entity.setEndTime(endTime);
        entity.setRoleInShift(roleInShift);
        if (wasPublished) {
            // Đánh dấu lại chưa ban hành để quản lý ban hành bản cập nhật mới & lưu vết kiểm toán
            entity.setIsPublished(false);
            entity.setPublishedAt(null);
        }
        entity.setUpdatedAt(now);

        WorkShiftEntity saved = workShiftRepository.save(entity);
        if (wasPublished) {
            auditLogRepository.save(AdminAuditLogEntity.builder()
                    .id(UUID.randomUUID())
                    .actionType("ROSTER_SHIFT_CHANGED")
                    .targetType("WORK_SHIFT")
                    .targetId(saved.getId())
                    .actorId(actorId)
                    .reason("Điều chỉnh ca đã ban hành của " + staff.getFullName() + " ngày " + saved.getShiftDate()
                            + ": " + prevType + " -> " + normalizedType)
                    .createdAt(now)
                    .build());
        }

        return new AdminRosterDtos.WorkShiftCellDto(
                saved.getId(),
                saved.getShiftDate(),
                saved.getShiftType(),
                saved.getStartTime(),
                saved.getEndTime(),
                saved.getRoleInShift(),
                saved.getStatus(),
                Boolean.TRUE.equals(saved.getIsPublished())
        );
    }

    /**
     * Gán đồng bộ danh sách nhiều ca rời trong cùng 1 ngày cho 1 nhân sự (Hướng 2 — Multi-Shift).
     * - Kiểm tra chống chồng lấn khung giờ (startA < endB && endA > startB).
     * - Giới hạn tổng giờ làm việc trong ngày <= 14 giờ.
     */
    @Transactional
    public List<AdminRosterDtos.WorkShiftCellDto> setDayShifts(
            AdminRosterDtos.SetDayShiftsRequest request,
            UUID actorId
    ) {
        UserEntity staff = userRepository.findById(request.userId())
                .filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân sự."));

        if (request.shiftDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày làm việc không được để trống.");
        }
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        if (request.shiftDate().isBefore(today)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Không thể chỉnh sửa ca làm việc trong quá khứ (" + request.shiftDate() + ").");
        }

        List<String> normalizedTypes = (request.shiftTypes() == null ? List.<String>of() : request.shiftTypes())
                .stream()
                .filter(Objects::nonNull)
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .filter(s -> !s.isEmpty() && !"OFF".equals(s))
                .distinct()
                .toList();

        for (String t : normalizedTypes) {
            if (!VALID_SHIFT_TYPES.contains(t) || "OFF".equals(t)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Loại ca không hợp lệ: " + t + " (chỉ chấp nhận MORNING, AFTERNOON, NIGHT, SPLIT).");
            }
        }

        // Validate chống chồng lấn khung giờ & giới hạn tổng giờ làm <= 14h/ngày
        long totalHours = 0L;
        for (int i = 0; i < normalizedTypes.size(); i++) {
            String typeA = normalizedTypes.get(i);
            LocalTime startA = defaultStartTime(typeA);
            LocalTime endA = defaultEndTime(typeA);
            totalHours += Math.max(0L, Duration.between(startA, endA).toHours());
            for (int j = i + 1; j < normalizedTypes.size(); j++) {
                String typeB = normalizedTypes.get(j);
                LocalTime startB = defaultStartTime(typeB);
                LocalTime endB = defaultEndTime(typeB);
                if (startA.isBefore(endB) && endA.isAfter(startB)) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Khung giờ ca " + shiftLabelVi(typeA) + " và ca " + shiftLabelVi(typeB)
                                    + " bị chồng lấn, không thể xếp cùng ngày.");
                }
            }
        }
        if (totalHours > 14L) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tổng giờ làm việc trong ngày (" + totalHours + "h) vượt quá giới hạn 14 giờ/ngày.");
        }

        List<WorkShiftEntity> existingList = workShiftRepository
                .findByUserIdAndShiftDateOrderByStartTimeAsc(request.userId(), request.shiftDate());
        boolean hasOnLeave = existingList.stream()
                .anyMatch(ws -> "ON_LEAVE".equalsIgnoreCase(ws.getStatus()));
        if (hasOnLeave) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Nhân sự đang trong kỳ nghỉ phép đã duyệt vào ngày " + request.shiftDate()
                            + ", không thể chỉnh sửa hoặc ghi đè ca trực tiếp.");
        }
        Map<String, WorkShiftEntity> existingByType = existingList.stream()
                .collect(Collectors.toMap(
                        ws -> ws.getShiftType().toUpperCase(Locale.ROOT),
                        ws -> ws,
                        (a, b) -> a));

        Set<String> desiredSet = new java.util.LinkedHashSet<>(normalizedTypes);
        Instant now = Instant.now();
        boolean hadPublishedChange = false;

        List<WorkShiftEntity> toDelete = existingList.stream()
                .filter(ws -> !desiredSet.contains(ws.getShiftType().toUpperCase(Locale.ROOT)))
                .toList();
        if (!toDelete.isEmpty()) {
            hadPublishedChange = toDelete.stream().anyMatch(ws -> Boolean.TRUE.equals(ws.getIsPublished()));
            workShiftRepository.deleteAll(toDelete);
            workShiftRepository.flush();
        }

        String roleInShift = (request.roleInShift() != null && !request.roleInShift().isBlank())
                ? request.roleInShift().trim().toUpperCase(Locale.ROOT)
                : (staff.getRole() != null ? staff.getRole().getCode() : "STAFF");

        List<WorkShiftEntity> toSave = new ArrayList<>();
        for (String type : desiredSet) {
            WorkShiftEntity existing = existingByType.get(type);
            if (existing != null) {
                if ("ON_LEAVE".equalsIgnoreCase(existing.getStatus())) {
                    existing.setStatus("SCHEDULED");
                    existing.setUpdatedAt(now);
                    toSave.add(existing);
                }
            } else {
                toSave.add(WorkShiftEntity.builder()
                        .id(UUID.randomUUID())
                        .userId(staff.getId())
                        .shiftDate(request.shiftDate())
                        .shiftType(type)
                        .startTime(defaultStartTime(type))
                        .endTime(defaultEndTime(type))
                        .roleInShift(roleInShift)
                        .status("SCHEDULED")
                        .isPublished(false)
                        .createdAt(now)
                        .updatedAt(now)
                        .build());
            }
        }
        if (!toSave.isEmpty()) {
            workShiftRepository.saveAll(toSave);
        }

        if (hadPublishedChange) {
            auditLogRepository.save(AdminAuditLogEntity.builder()
                    .id(UUID.randomUUID())
                    .actionType("ROSTER_SHIFT_CHANGED")
                    .targetType("WORK_SHIFT")
                    .targetId(staff.getId())
                    .actorId(actorId)
                    .reason("Điều chỉnh danh sách ca ngày " + request.shiftDate() + " của " + staff.getFullName()
                            + " -> " + (desiredSet.isEmpty() ? "OFF" : String.join("+", desiredSet)))
                    .createdAt(now)
                    .build());
        }

        return workShiftRepository.findByUserIdAndShiftDateOrderByStartTimeAsc(request.userId(), request.shiftDate())
                .stream()
                .map(ws -> new AdminRosterDtos.WorkShiftCellDto(
                        ws.getId(),
                        ws.getShiftDate(),
                        ws.getShiftType(),
                        ws.getStartTime(),
                        ws.getEndTime(),
                        ws.getRoleInShift(),
                        ws.getStatus(),
                        Boolean.TRUE.equals(ws.getIsPublished())
                ))
                .toList();
    }

    private static String shiftLabelVi(String code) {
        return switch (code) {
            case "MORNING" -> "Sáng (08:00–14:00)";
            case "AFTERNOON" -> "Chiều (14:00–22:00)";
            case "NIGHT" -> "Tối (17:00–23:00)";
            case "SPLIT" -> "Gãy (10:00–21:00)";
            default -> code;
        };
    }

    private static boolean shiftsOverlap(WorkShiftEntity a, WorkShiftEntity b) {
        if (a.getStartTime() == null || a.getEndTime() == null || b.getStartTime() == null || b.getEndTime() == null) {
            return true;
        }
        return a.getStartTime().isBefore(b.getEndTime()) && a.getEndTime().isAfter(b.getStartTime());
    }

    @Transactional
    public AdminRosterDtos.PublishRosterResult publishWeeklyRoster(LocalDate weekStartParam, UUID publisherId) {
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        LocalDate baseDate = weekStartParam != null ? weekStartParam : today;
        LocalDate weekStart = baseDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate weekEnd = weekStart.plusDays(6);

        List<WorkShiftEntity> allWeekShifts = workShiftRepository
                .findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(weekStart, weekEnd);

        // Chỉ ban hành các ca từ hôm nay trở đi, không ghi đè trạng thái các ngày đã qua
        List<WorkShiftEntity> publishableShifts = allWeekShifts.stream()
                .filter(ws -> ws.getShiftDate() != null && !ws.getShiftDate().isBefore(today))
                .toList();
        int skippedPast = allWeekShifts.size() - publishableShifts.size();

        Instant now = Instant.now();
        for (WorkShiftEntity ws : publishableShifts) {
            ws.setIsPublished(true);
            ws.setPublishedAt(now);
            ws.setUpdatedAt(now);
        }
        if (!publishableShifts.isEmpty()) {
            workShiftRepository.saveAll(publishableShifts);
        }

        // Kiểm tra phủ nhân sự tối thiểu (BOH & FOH) cho các ngày từ hôm nay đến cuối tuần
        List<String> coverageWarnings = new ArrayList<>();
        Map<LocalDate, List<WorkShiftEntity>> shiftsByDate = publishableShifts.stream()
                .filter(ws -> !"ABSENT".equalsIgnoreCase(ws.getStatus()) && !"ON_LEAVE".equalsIgnoreCase(ws.getStatus()))
                .collect(Collectors.groupingBy(WorkShiftEntity::getShiftDate));

        LocalDate checkStart = weekStart.isBefore(today) ? today : weekStart;
        for (LocalDate d = checkStart; !d.isAfter(weekEnd); d = d.plusDays(1)) {
            List<WorkShiftEntity> dayShifts = shiftsByDate.getOrDefault(d, List.of());
            boolean hasBoh = dayShifts.stream().anyMatch(ws -> "BOH".equals(resolveDepartment(ws.getRoleInShift())));
            boolean hasFoh = dayShifts.stream().anyMatch(ws -> {
                String dept = resolveDepartment(ws.getRoleInShift());
                return "FOH".equals(dept) || "Cashier".equals(dept);
            });
            if (!hasBoh) {
                coverageWarnings.add("Ngày " + d + " chưa có nhân sự Bếp (BOH).");
            }
            if (!hasFoh) {
                coverageWarnings.add("Ngày " + d + " chưa có nhân sự Phục vụ/Thu ngân (FOH).");
            }
        }

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("ROSTER_PUBLISHED")
                .targetType("WORK_SHIFT_WEEK")
                .targetId(UUID.nameUUIDFromBytes(("ROSTER:" + weekStart).getBytes(StandardCharsets.UTF_8)))
                .actorId(publisherId)
                .reason("Ban hành lịch tuần " + weekStart + " -> " + weekEnd + " (" + publishableShifts.size()
                        + " ca, bỏ qua " + skippedPast + " ca quá khứ)")
                .metadata("{\"weekStart\":\"" + weekStart + "\",\"weekEnd\":\"" + weekEnd
                        + "\",\"shifts\":" + publishableShifts.size()
                        + ",\"skippedPast\":" + skippedPast
                        + ",\"warnings\":" + coverageWarnings.size() + "}")
                .createdAt(now)
                .build());

        return new AdminRosterDtos.PublishRosterResult(publishableShifts.size(), skippedPast, coverageWarnings);
    }

    @Transactional
    public AdminRosterDtos.ShiftSwapAdminDto approveShiftSwap(UUID swapId, UUID approverId) {
        ShiftSwapEntity swap = shiftSwapRepository.findById(swapId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu đổi ca."));

        if (!"PENDING_MANAGER".equalsIgnoreCase(swap.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể phê duyệt yêu cầu đổi ca đã được đồng nghiệp xác nhận (PENDING_MANAGER). Trạng thái hiện tại: " + swap.getStatus());
        }
        if (swap.getRequesterId() == null || Objects.equals(swap.getRequesterId(), swap.getTargetUserId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể đổi ca với chính mình.");
        }

        WorkShiftEntity reqShift = workShiftRepository.findById(swap.getRequesterShiftId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca gốc."));
        WorkShiftEntity tgtShift = workShiftRepository.findById(swap.getTargetShiftId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca đổi."));

        if (Objects.equals(reqShift.getId(), tgtShift.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ca gốc và ca đích không được trùng nhau.");
        }
        if (!Objects.equals(reqShift.getUserId(), swap.getRequesterId())
                || !Objects.equals(tgtShift.getUserId(), swap.getTargetUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ca làm việc đã bị thay đổi chủ sở hữu trước khi phê duyệt, không thể hoán đổi.");
        }
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        if ((reqShift.getShiftDate() != null && reqShift.getShiftDate().isBefore(today))
                || (tgtShift.getShiftDate() != null && tgtShift.getShiftDate().isBefore(today))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể phê duyệt đổi ca cho ngày đã qua.");
        }

        // Kiểm tra chống ON_LEAVE, trùng loại ca hoặc chồng lấn giờ cho CẢ đổi ca cùng ngày và khác ngày
        for (WorkShiftEntity other : workShiftRepository.findByUserIdAndShiftDateOrderByStartTimeAsc(
                swap.getRequesterId(), tgtShift.getShiftDate())) {
            if (Objects.equals(other.getId(), reqShift.getId())) {
                continue;
            }
            if ("ON_LEAVE".equalsIgnoreCase(other.getStatus())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Nhân sự yêu cầu đang trong kỳ nghỉ phép vào ngày " + tgtShift.getShiftDate() + ".");
            }
            if (other.getShiftType().equalsIgnoreCase(tgtShift.getShiftType()) || shiftsOverlap(other, tgtShift)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Nhân sự yêu cầu đã có ca bị trùng giờ hoặc trùng loại ca vào ngày " + tgtShift.getShiftDate() + ".");
            }
        }
        for (WorkShiftEntity other : workShiftRepository.findByUserIdAndShiftDateOrderByStartTimeAsc(
                swap.getTargetUserId(), reqShift.getShiftDate())) {
            if (Objects.equals(other.getId(), tgtShift.getId())) {
                continue;
            }
            if ("ON_LEAVE".equalsIgnoreCase(other.getStatus())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Đồng nghiệp nhận đổi đang trong kỳ nghỉ phép vào ngày " + reqShift.getShiftDate() + ".");
            }
            if (other.getShiftType().equalsIgnoreCase(reqShift.getShiftType()) || shiftsOverlap(other, reqShift)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Đồng nghiệp nhận đổi đã có ca bị trùng giờ hoặc trùng loại ca vào ngày " + reqShift.getShiftDate() + ".");
            }
        }

        Instant now = Instant.now();
        if (Objects.equals(reqShift.getShiftDate(), tgtShift.getShiftDate())) {
            // Đổi ca trong CÙNG ngày: hoán đổi thông tin ca thay vì userId
            String tmpType = reqShift.getShiftType();
            LocalTime tmpStart = reqShift.getStartTime();
            LocalTime tmpEnd = reqShift.getEndTime();
            String tmpRole = reqShift.getRoleInShift();

            reqShift.setShiftType(tgtShift.getShiftType());
            reqShift.setStartTime(tgtShift.getStartTime());
            reqShift.setEndTime(tgtShift.getEndTime());
            reqShift.setRoleInShift(tgtShift.getRoleInShift());
            reqShift.setStatus("SWAPPED");
            reqShift.setUpdatedAt(now);

            tgtShift.setShiftType(tmpType);
            tgtShift.setStartTime(tmpStart);
            tgtShift.setEndTime(tmpEnd);
            tgtShift.setRoleInShift(tmpRole);
            tgtShift.setStatus("SWAPPED");
            tgtShift.setUpdatedAt(now);
        } else {
            UUID originalReqUser = reqShift.getUserId();
            reqShift.setUserId(tgtShift.getUserId());
            reqShift.setStatus("SWAPPED");
            reqShift.setUpdatedAt(now);

            tgtShift.setUserId(originalReqUser);
            tgtShift.setStatus("SWAPPED");
            tgtShift.setUpdatedAt(now);
        }

        workShiftRepository.saveAll(List.of(reqShift, tgtShift));

        swap.setStatus("APPROVED");
        swap.setApprovedBy(approverId);
        swap.setUpdatedAt(now);
        ShiftSwapEntity saved = shiftSwapRepository.save(swap);

        Map<UUID, String> names = loadUserNames(Set.of(saved.getRequesterId(), saved.getTargetUserId()));
        return new AdminRosterDtos.ShiftSwapAdminDto(
                saved.getId(),
                saved.getRequesterId(),
                names.getOrDefault(saved.getRequesterId(), "Nhân viên"),
                reqShift.getShiftDate(),
                reqShift.getShiftType(),
                saved.getTargetUserId(),
                names.getOrDefault(saved.getTargetUserId(), "Đồng nghiệp"),
                tgtShift.getShiftDate(),
                tgtShift.getShiftType(),
                saved.getStatus(),
                saved.getReason(),
                saved.getCreatedAt()
        );
    }

    @Transactional
    public AdminRosterDtos.ShiftSwapAdminDto rejectShiftSwap(UUID swapId, UUID approverId) {
        ShiftSwapEntity swap = shiftSwapRepository.findById(swapId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu đổi ca."));
        if ("APPROVED".equalsIgnoreCase(swap.getStatus()) || "REJECTED".equalsIgnoreCase(swap.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Yêu cầu đổi ca này đã được xử lý.");
        }
        swap.setStatus("REJECTED");
        swap.setApprovedBy(approverId);
        swap.setUpdatedAt(Instant.now());
        ShiftSwapEntity saved = shiftSwapRepository.save(swap);

        Set<UUID> uids = java.util.stream.Stream.of(saved.getRequesterId(), saved.getTargetUserId())
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> names = loadUserNames(uids);
        return new AdminRosterDtos.ShiftSwapAdminDto(
                saved.getId(),
                saved.getRequesterId(),
                names.getOrDefault(saved.getRequesterId(), "Nhân viên"),
                null,
                "—",
                saved.getTargetUserId(),
                names.getOrDefault(saved.getTargetUserId(), "Đồng nghiệp"),
                null,
                "—",
                saved.getStatus(),
                saved.getReason(),
                saved.getCreatedAt()
        );
    }

    /**
     * UC_OWN_09: Thuật toán heuristic gợi ý phân ca tuần — tôn trọng đơn nghỉ phép đã duyệt,
     * không ghi đè các ca đã ban hành (isPublished=true) hoặc ngày trong quá khứ,
     * ước tính chênh lệch chi phí nhân công theo đơn giá giờ thực tế của từng vai trò.
     */
    @Transactional
    public AdminRosterDtos.AiRosterSuggestionResponse generateAiOptimalRoster(LocalDate weekStartParam, boolean autoApply) {
        LocalDate today = LocalDate.now(RESTAURANT_ZONE);
        LocalDate baseDate = weekStartParam != null ? weekStartParam : today;
        LocalDate weekStart = baseDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate weekEnd = weekStart.plusDays(6);

        List<UserEntity> staffList = userRepository.findAll().stream()
                .filter(u -> u.getDeletedAt() == null && Boolean.TRUE.equals(u.getIsActive()))
                .filter(u -> {
                    String role = u.getRole() != null ? u.getRole().getCode() : "STAFF";
                    return !"OWNER".equalsIgnoreCase(role);
                })
                .toList();

        List<LeaveRequestEntity> approvedLeaves = leaveRequestRepository.findByStatusOrderByCreatedAtDesc("APPROVED");
        Map<String, WorkShiftEntity> existingByKey = workShiftRepository
                .findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(weekStart, weekEnd)
                .stream()
                .collect(Collectors.toMap(
                        ws -> ws.getUserId() + "|" + ws.getShiftDate(),
                        ws -> ws,
                        (a, b) -> a));

        List<AdminRosterDtos.AiRosterSuggestionItem> suggestions = new ArrayList<>();
        long baselineFullCost = 0L;
        long suggestedCost = 0L;

        for (int dayIdx = 0; dayIdx < 7; dayIdx++) {
            LocalDate date = weekStart.plusDays(dayIdx);
            if (date.isBefore(today)) {
                continue;
            }
            boolean isWeekendPeak = date.getDayOfWeek() == DayOfWeek.FRIDAY
                    || date.getDayOfWeek() == DayOfWeek.SATURDAY
                    || date.getDayOfWeek() == DayOfWeek.SUNDAY;

            int staffIdx = 0;
            for (UserEntity staff : staffList) {
                boolean onApprovedLeave = approvedLeaves.stream().anyMatch(l ->
                        Objects.equals(l.getStaffId(), staff.getId())
                                && l.getStartDate() != null && l.getEndDate() != null
                                && !date.isBefore(l.getStartDate()) && !date.isAfter(l.getEndDate()));
                if (onApprovedLeave) {
                    continue;
                }

                // Không tự ý ghi đè các ca đã ban hành chính thức
                WorkShiftEntity existing = existingByKey.get(staff.getId() + "|" + date);
                if (existing != null && Boolean.TRUE.equals(existing.getIsPublished())) {
                    continue;
                }

                String roleCode = staff.getRole() != null ? staff.getRole().getCode() : "STAFF";
                long hourlyRate = estimateHourlyRate(roleCode);
                baselineFullCost += hourlyRate * 8L; // giả định xếp đầy 8h/ngày nếu không tối ưu

                boolean isRestDay = !isWeekendPeak && ((staffIdx + dayIdx) % 4 == 0);
                if (isRestDay) {
                    staffIdx++;
                    continue;
                }

                String shiftType = isWeekendPeak
                        ? (staffIdx % 2 == 0 ? "NIGHT" : "SPLIT")
                        : ((staffIdx + dayIdx) % 2 == 0 ? "MORNING" : "AFTERNOON");
                long shiftHrs = Duration.between(defaultStartTime(shiftType), defaultEndTime(shiftType)).toHours();
                suggestedCost += hourlyRate * Math.max(0L, shiftHrs);

                String reason = isWeekendPeak
                        ? "Tăng cường cao điểm cuối tuần (T6–CN)"
                        : "Cân bằng định mức giờ công ngày thường (T2–T5)";

                suggestions.add(new AdminRosterDtos.AiRosterSuggestionItem(
                        staff.getId(), staff.getFullName(), roleCode, date, shiftType, reason));

                if (autoApply) {
                    upsertWorkShift(new AdminRosterDtos.UpsertWorkShiftRequest(
                            staff.getId(), date, shiftType, null, null, roleCode));
                }
                staffIdx++;
            }
        }

        long estimatedSavings = Math.max(0L, baselineFullCost - suggestedCost);
        return new AdminRosterDtos.AiRosterSuggestionResponse(
                weekStart,
                estimatedSavings,
                "Heuristic tối ưu lịch tuần: giữ nguyên ca đã ban hành, loại trừ nhân sự nghỉ phép đã duyệt, luân phiên nghỉ ngày thấp điểm T2–T5 và ưu tiên phủ ca T6–CN.",
                suggestions
        );
    }

    private Map<UUID, String> loadUserNames(Set<UUID> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return userRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getFullName, (a, b) -> a));
    }

    private long estimateHourlyRate(String roleCode) {
        return switch (roleCode != null ? roleCode.toUpperCase(Locale.ROOT) : "") {
            case "MANAGER" -> 85_000L;
            case "CHEF" -> 65_000L;
            case "CASHIER" -> 45_000L;
            default -> 38_000L;
        };
    }

    private String resolveDepartment(String roleCode) {
        return switch (roleCode != null ? roleCode.toUpperCase(Locale.ROOT) : "") {
            case "CHEF" -> "BOH";
            case "CASHIER" -> "Cashier";
            case "MANAGER", "OWNER" -> "Management";
            default -> "FOH";
        };
    }

    private LocalTime defaultStartTime(String shiftType) {
        return switch (shiftType) {
            case "MORNING" -> LocalTime.of(8, 0);
            case "AFTERNOON" -> LocalTime.of(14, 0);
            case "SPLIT" -> LocalTime.of(10, 0);
            default -> LocalTime.of(17, 0);
        };
    }

    private LocalTime defaultEndTime(String shiftType) {
        return switch (shiftType) {
            case "MORNING" -> LocalTime.of(14, 0);
            case "AFTERNOON" -> LocalTime.of(22, 0);
            case "SPLIT" -> LocalTime.of(21, 0);
            default -> LocalTime.of(23, 0);
        };
    }
}
