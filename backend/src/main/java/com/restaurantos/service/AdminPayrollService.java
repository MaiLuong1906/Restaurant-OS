package com.restaurantos.service;

import com.restaurantos.common.dto.auth.VerifyManagerPinRequest;
import com.restaurantos.common.dto.auth.VerifyManagerPinResponse;
import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.http.ClientIpResolver;
import com.restaurantos.dto.admin.AdminPayrollDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.PayslipEntity;
import com.restaurantos.entity.StaffPayrollAdjustmentEntity;
import com.restaurantos.entity.TipRecordEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.entity.WorkShiftEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.PayslipRepository;
import com.restaurantos.repository.StaffPayrollAdjustmentRepository;
import com.restaurantos.repository.TipRecordRepository;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.repository.WorkShiftRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Tính lương tự động & Phân bổ Quỹ Tip theo giờ công (UC_OWN_05).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminPayrollService {

    private static final ZoneId RESTAURANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /**
     * Tỷ lệ BHXH phần người lao động đóng (8% vào quỹ hưu trí & tử tuất theo Luật BHXH 41/2024/QH15).
     */
    static final double BHXH_EMPLOYEE_RATE = 0.08;

    /**
     * Trần tiền lương tháng đóng BHXH bắt buộc: 20 × mức lương cơ sở (2.340.000 VND theo NĐ 73/2024/NĐ-CP).
     */
    static final long BHXH_STATUTORY_SALARY_CAP_VND = 46_800_000L;

    // Đơn giá giờ & phụ cấp mặc định theo vai trò (fallback khi chưa có bảng cấu hình lương riêng theo hợp đồng)
    private static final long DEFAULT_HOURLY_RATE_MANAGER_VND = 85_000L;
    private static final long DEFAULT_HOURLY_RATE_CHEF_VND = 65_000L;
    private static final long DEFAULT_HOURLY_RATE_CASHIER_VND = 45_000L;
    private static final long DEFAULT_HOURLY_RATE_STAFF_VND = 38_000L;

    private static final long DEFAULT_ALLOWANCE_MANAGER_VND = 2_000_000L;
    private static final long DEFAULT_ALLOWANCE_CHEF_VND = 1_200_000L;
    private static final long DEFAULT_ALLOWANCE_STAFF_VND = 600_000L;

    private final PayslipRepository payslipRepository;
    private final StaffPayrollAdjustmentRepository adjustmentRepository;
    private final TipRecordRepository tipRecordRepository;
    private final WorkShiftRepository workShiftRepository;
    private final UserRepository userRepository;
    private final AuthService authService;
    private final AdminAuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public AdminPayrollDtos.AdminPayrollSummaryResponse getPayrollByMonth(String monthParam) {
        String month = resolveMonth(monthParam);
        List<PayslipEntity> existing = payslipRepository.findByMonthOrderByStaffNameAsc(month);
        Set<UUID> staffIds = existing.stream()
                .map(PayslipEntity::getStaffId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, UserEntity> userMap = staffIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(staffIds).stream()
                        .collect(Collectors.toMap(UserEntity::getId, u -> u, (a, b) -> a));

        List<AdminPayrollDtos.PayrollEntryDto> entries = existing.stream()
                .map(p -> toEntryDto(p, userMap.get(p.getStaffId())))
                .toList();

        boolean isLocked = !existing.isEmpty() && existing.stream().allMatch(p -> "FINAL".equalsIgnoreCase(p.getStatus()));
        int totalHours = entries.stream().mapToInt(e -> e.workedHours() != null ? e.workedHours() : 0).sum();
        long totalBase = entries.stream().mapToLong(e -> safeLong(e.baseSalary()) + safeLong(e.allowance())).sum();
        long totalTips = entries.stream().mapToLong(e -> safeLong(e.tipAmount())).sum();
        long totalNet = entries.stream().mapToLong(e -> safeLong(e.netSalary())).sum();

        return new AdminPayrollDtos.AdminPayrollSummaryResponse(
                month, isLocked, entries.size(), totalHours, totalBase, totalTips, totalNet, entries);
    }

    /**
     * Tính toán tự động bảng lương kỳ tháng từ lịch làm việc thực tế (work_shifts) & chia Quỹ Tip theo giờ công.
     * - Không dùng giả lập 160h hay sàn 4h; loại trừ ca ABSENT & ON_LEAVE.
     * - Phân bổ Tip theo thuật toán Largest-Remainder để SUM(tipShare) == tipPool tuyệt đối (0 sai số 1 VND).
     */
    @Transactional
    public AdminPayrollDtos.AdminPayrollSummaryResponse generatePayroll(
            AdminPayrollDtos.GeneratePayrollRequest request,
            String headerIdempotencyKey,
            UUID actorId
    ) {
        String month = resolveMonth(request.month());
        YearMonth ym = YearMonth.parse(month);
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();
        String idempotencyKey = resolveKey(headerIdempotencyKey, request.idempotencyKey());

        List<PayslipEntity> existing = payslipRepository.findByMonthOrderByStaffNameAsc(month);
        if (idempotencyKey != null && !existing.isEmpty()
                && existing.stream().anyMatch(p -> idempotencyKey.equals(p.getGenerateIdempotencyKey()))) {
            return getPayrollByMonth(month);
        }

        // Chặn ghi đè nếu có BẤT KỲ phiếu lương nào của tháng đã chốt FINAL
        if (existing.stream().anyMatch(p -> "FINAL".equalsIgnoreCase(p.getStatus()))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bảng lương tháng " + month + " đã có phiếu lương chốt FINAL, không thể tính lại.");
        }

        List<UserEntity> activeStaff = userRepository.findAll().stream()
                .filter(u -> u.getDeletedAt() == null && Boolean.TRUE.equals(u.getIsActive()))
                .filter(u -> u.getRole() == null || !"OWNER".equalsIgnoreCase(u.getRole().getCode()))
                .toList();

        List<WorkShiftEntity> monthShifts = workShiftRepository
                .findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(start, end);

        Map<UUID, Integer> hoursByUser = new LinkedHashMap<>();
        for (UserEntity u : activeStaff) {
            long totalMinutes = monthShifts.stream()
                    .filter(ws -> Objects.equals(ws.getUserId(), u.getId()))
                    .filter(ws -> !"ABSENT".equalsIgnoreCase(ws.getStatus()) && !"ON_LEAVE".equalsIgnoreCase(ws.getStatus()))
                    .filter(ws -> ws.getStartTime() != null && ws.getEndTime() != null && ws.getStartTime().isBefore(ws.getEndTime()))
                    .mapToLong(ws -> Duration.between(ws.getStartTime(), ws.getEndTime()).toMinutes())
                    .sum();
            int actualHours = (int) Math.round(totalMinutes / 60.0);
            hoursByUser.put(u.getId(), actualHours);
        }

        int totalHoursAll = hoursByUser.values().stream().mapToInt(Integer::intValue).sum();
        long tipPool = request.tipPoolVnd() != null ? request.tipPoolVnd() : 0L;
        Map<UUID, Long> tipShareByUser = distributeTipPoolLargestRemainder(hoursByUser, tipPool);

        Map<UUID, PayslipEntity> existingByStaff = existing.stream()
                .collect(Collectors.toMap(PayslipEntity::getStaffId, p -> p, (a, b) -> a));

        Map<UUID, List<StaffPayrollAdjustmentEntity>> adjustmentsByStaff = adjustmentRepository
                .findByMonthKeyOrderByWorkDateDescCreatedAtDesc(month)
                .stream()
                .collect(Collectors.groupingBy(StaffPayrollAdjustmentEntity::getStaffId));

        List<PayslipEntity> toSave = new ArrayList<>();
        List<TipRecordEntity> tipsToSave = new ArrayList<>();
        OffsetDateTime now = OffsetDateTime.now();

        for (UserEntity staff : activeStaff) {
            String roleCode = staff.getRole() != null ? staff.getRole().getCode() : "STAFF";
            int hours = hoursByUser.getOrDefault(staff.getId(), 0);
            long hourlyRate = defaultHourlyRate(roleCode);
            long baseSalary = hourlyRate * hours;
            long allowance = hours > 0 ? defaultAllowance(roleCode) : 0L;
            long tipShare = tipShareByUser.getOrDefault(staff.getId(), 0L);
            long bhxh = calculateBhxhVnd(baseSalary);

            PayslipEntity existingEntry = existingByStaff.get(staff.getId());
            List<StaffPayrollAdjustmentEntity> staffLogs = adjustmentsByStaff.getOrDefault(staff.getId(), List.of());

            long resolvedBonus;
            long resolvedDeductions;
            long resolvedAdvance;
            String resolvedNote;
            if (!staffLogs.isEmpty()) {
                resolvedBonus = sumByCategories(staffLogs, Set.of("BONUS"));
                resolvedDeductions = sumByCategories(staffLogs, Set.of("LATE_PENALTY", "VIOLATION"));
                resolvedAdvance = sumByCategories(staffLogs, Set.of("ADVANCE"));
                resolvedNote = buildAdjustmentSummaryNote(staffLogs);
            } else {
                resolvedBonus = existingEntry != null ? safeLong(existingEntry.getBonus()) : 0L;
                resolvedDeductions = existingEntry != null ? safeLong(existingEntry.getDeductions()) : 0L;
                resolvedAdvance = existingEntry != null ? safeLong(existingEntry.getAdvanceAmount()) : 0L;
                resolvedNote = existingEntry != null ? existingEntry.getPaymentNote() : null;
            }
            long netSalary = Math.max(
                    0L,
                    baseSalary + allowance + resolvedBonus + tipShare - bhxh - resolvedDeductions - resolvedAdvance
            );

            PayslipEntity entity = existingEntry != null ? existingEntry : new PayslipEntity();
            entity.setStaffId(staff.getId());
            entity.setStaffName(staff.getFullName());
            entity.setMonth(month);
            entity.setMonthLabel("Tháng " + ym.getMonthValue() + "/" + ym.getYear());
            entity.setStatus("PROVISIONAL");
            entity.setPaymentStatus("EXPECTED");
            entity.setPeriodLabel("01/" + String.format("%02d", ym.getMonthValue()) + " – "
                    + end.getDayOfMonth() + "/" + String.format("%02d", ym.getMonthValue()) + "/" + ym.getYear());
            entity.setPaymentDateLabel("Ngày 05 tháng kế tiếp");
            entity.setPaymentNote(resolvedNote);
            entity.setBaseSalary(baseSalary);
            entity.setWorkedHours(hours);
            entity.setHourlyRate(hourlyRate);
            entity.setAllowance(allowance);
            entity.setBonus(resolvedBonus);
            entity.setTipAmount(tipShare);
            entity.setDeductions(resolvedDeductions);
            entity.setBhxhAmount(bhxh);
            entity.setAdvanceAmount(resolvedAdvance);
            entity.setNetSalary(netSalary);
            entity.setGenerateIdempotencyKey(idempotencyKey);
            entity.setUpdatedAt(now);
            toSave.add(entity);

            if (tipShare > 0) {
                TipRecordEntity tip = new TipRecordEntity();
                tip.setStaffId(staff.getId());
                tip.setTipDate(end);
                tip.setMonthKey(month);
                tip.setDateLabel("Tổng hợp kỳ " + month);
                tip.setShiftLabel("Quỹ Tip tập trung (" + hours + "h)");
                tip.setPoolAmount(tipPool);
                tip.setAllocatedAmount(tipShare);
                tip.setPaymentStatus("UNPAID");
                tip.setPaymentNote("Chia quỹ Tip kỳ " + month);
                tip.setNote("Phân bổ Largest-Remainder theo " + hours + "/" + totalHoursAll + " giờ công");
                tipsToSave.add(tip);
            }
        }

        try {
            payslipRepository.saveAll(toSave);
            // Xóa các bản ghi tip UNPAID cũ của kỳ để tránh nhân đôi khi bấm tính lại lương
            tipRecordRepository.deleteByMonthKeyAndPaymentStatus(month, "UNPAID");
            if (!tipsToSave.isEmpty()) {
                tipRecordRepository.saveAll(tipsToSave);
            }
        } catch (DataIntegrityViolationException ex) {
            if (idempotencyKey != null) {
                List<PayslipEntity> replayed = payslipRepository.findByMonthOrderByStaffNameAsc(month);
                if (!replayed.isEmpty()
                        && replayed.stream().anyMatch(p -> idempotencyKey.equals(p.getGenerateIdempotencyKey()))) {
                    return getPayrollByMonth(month);
                }
            }
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Xung đột đồng thời khi tính bảng lương tháng " + month + ". Vui lòng tải lại trang.");
        }

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PAYROLL_GENERATED")
                .targetType("PAYROLL_MONTH")
                .targetId(deterministicMonthUuid(month))
                .actorId(actorId)
                .reason("Tính bảng lương dự tính tháng " + month + " (" + toSave.size() + " nhân sự, quỹ Tip " + tipPool + " VND)")
                .metadata("{\"month\":\"" + month + "\",\"staffCount\":" + toSave.size() + ",\"tipPoolVnd\":" + tipPool + "}")
                .createdAt(Instant.now())
                .build());

        return getPayrollByMonth(month);
    }

    /**
     * Phê duyệt & khóa bảng lương bằng mã PIN thật của Chủ quán (HR:PAYROLL_TIP_POOL:APPROVE).
     * Tách riêng khâu Phê duyệt (status=FINAL, paymentStatus=EXPECTED) với khâu Giải ngân (markPayrollPaid).
     */
    @Transactional
    public AdminPayrollDtos.AdminPayrollSummaryResponse approveAndLockPayroll(
            AdminPayrollDtos.ApprovePayrollRequest request,
            UUID actorId
    ) {
        String month = resolveMonth(request.month());
        List<PayslipEntity> payslips = payslipRepository.findByMonthOrderByStaffNameAsc(month);
        if (payslips.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chưa có dữ liệu bảng lương tháng " + month + " để phê duyệt.");
        }
        if (payslips.stream().allMatch(p -> "FINAL".equalsIgnoreCase(p.getStatus()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bảng lương tháng " + month + " đã được phê duyệt/khóa trước đó.");
        }

        VerifyManagerPinResponse pin = authService.verifyManagerPin(new VerifyManagerPinRequest(
                request.managerPin(),
                Permission.HR_PAYROLL_TIP_POOL_APPROVE.getAuthority(),
                null
        ), ClientIpResolver.current());

        OffsetDateTime now = OffsetDateTime.now();
        for (PayslipEntity p : payslips) {
            p.setStatus("FINAL");
            if (!"PAID".equalsIgnoreCase(p.getPaymentStatus())) {
                p.setPaymentStatus("EXPECTED");
            }
            p.setPaymentNote(request.note() != null && !request.note().isBlank()
                    ? request.note().trim()
                    : "Đã phê duyệt bởi " + pin.approverName() + " (chờ giải ngân)");
            p.setUpdatedAt(now);
        }
        payslipRepository.saveAll(payslips);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PAYROLL_APPROVED")
                .targetType("PAYROLL_MONTH")
                .targetId(deterministicMonthUuid(month))
                .actorId(actorId)
                .approverId(pin.approverId())
                .reason("Chốt & phát hành bảng lương tháng " + month + " (" + payslips.size() + " nhân sự)")
                .metadata("{\"month\":\"" + month + "\",\"staffCount\":" + payslips.size() + "}")
                .createdAt(Instant.now())
                .build());

        return getPayrollByMonth(month);
    }

    /**
     * Xác nhận đã giải ngân/chi trả tiền lương & quỹ Tip cho kỳ lương đã chốt FINAL.
     */
    @Transactional
    public AdminPayrollDtos.AdminPayrollSummaryResponse markPayrollPaid(
            AdminPayrollDtos.MarkPayrollPaidRequest request,
            UUID actorId
    ) {
        String month = resolveMonth(request.month());
        List<PayslipEntity> payslips = payslipRepository.findByMonthOrderByStaffNameAsc(month);
        if (payslips.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chưa có dữ liệu bảng lương tháng " + month + ".");
        }
        if (payslips.stream().anyMatch(p -> !"FINAL".equalsIgnoreCase(p.getStatus()))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể xác nhận chi trả khi bảng lương tháng " + month + " đã được chốt FINAL.");
        }
        if (payslips.stream().allMatch(p -> "PAID".equalsIgnoreCase(p.getPaymentStatus()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bảng lương tháng " + month + " đã được đánh dấu chi trả trước đó.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        for (PayslipEntity p : payslips) {
            p.setPaymentStatus("PAID");
            p.setPaidAt(now);
            if (request.note() != null && !request.note().isBlank()) {
                p.setPaymentNote(request.note().trim());
            }
            p.setUpdatedAt(now);
        }
        payslipRepository.saveAll(payslips);

        List<TipRecordEntity> tips = tipRecordRepository.findByMonthKeyOrderByTipDateDesc(month);
        for (TipRecordEntity t : tips) {
            t.setPaymentStatus("PAID");
            t.setPaymentNote("Đã chi trả cùng lương tháng " + month);
        }
        if (!tips.isEmpty()) {
            tipRecordRepository.saveAll(tips);
        }

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PAYROLL_PAID")
                .targetType("PAYROLL_MONTH")
                .targetId(deterministicMonthUuid(month))
                .actorId(actorId)
                .reason("Xác nhận đã chi trả bảng lương & quỹ Tip tháng " + month)
                .metadata("{\"month\":\"" + month + "\",\"staffCount\":" + payslips.size() + "}")
                .createdAt(Instant.now())
                .build());

        return getPayrollByMonth(month);
    }

    /**
     * Điều chỉnh Thưởng / Trừ phạt đi trễ / Tạm ứng trên từng phiếu lương đang Dự tính (PROVISIONAL).
     */
    @Transactional
    public AdminPayrollDtos.AdminPayrollSummaryResponse updatePayslipAdjustment(
            UUID payslipId,
            AdminPayrollDtos.UpdatePayslipAdjustmentRequest request,
            UUID actorId
    ) {
        PayslipEntity payslip = payslipRepository.findById(payslipId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy phiếu lương."));

        if ("FINAL".equalsIgnoreCase(payslip.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Phiếu lương tháng " + payslip.getMonth() + " đã chốt FINAL, không thể điều chỉnh.");
        }

        long bonus = request.bonus() != null ? request.bonus() : 0L;
        long deductions = request.deductions() != null ? request.deductions() : 0L;
        long advanceAmount = request.advanceAmount() != null ? request.advanceAmount() : 0L;
        if (bonus < 0L || deductions < 0L || advanceAmount < 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Các khoản thưởng, phạt, tạm ứng không được âm.");
        }

        long baseSalary = safeLong(payslip.getBaseSalary());
        long allowance = safeLong(payslip.getAllowance());
        long tipAmount = safeLong(payslip.getTipAmount());
        long bhxh = safeLong(payslip.getBhxhAmount());
        long netSalary = Math.max(0L, baseSalary + allowance + bonus + tipAmount - bhxh - deductions - advanceAmount);

        payslip.setBonus(bonus);
        payslip.setDeductions(deductions);
        payslip.setAdvanceAmount(advanceAmount);
        payslip.setNetSalary(netSalary);
        payslip.setPaymentNote(request.note() != null && !request.note().isBlank() ? request.note().trim() : null);
        payslip.setUpdatedAt(OffsetDateTime.now());
        payslipRepository.save(payslip);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PAYROLL_ADJUSTED")
                .targetType("PAYSLIP")
                .targetId(payslip.getId())
                .actorId(actorId)
                .reason("Điều chỉnh phiếu lương " + payslip.getStaffName() + " (" + payslip.getMonth() + "): Thưởng "
                        + bonus + ", Phạt/Khấu trừ " + deductions + ", Tạm ứng " + advanceAmount
                        + (payslip.getPaymentNote() != null ? " — " + payslip.getPaymentNote() : ""))
                .metadata("{\"month\":\"" + payslip.getMonth() + "\",\"bonus\":" + bonus
                        + ",\"deductions\":" + deductions + ",\"advanceAmount\":" + advanceAmount + "}")
                .createdAt(Instant.now())
                .build());

        return getPayrollByMonth(payslip.getMonth());
    }

    private static final Set<String> VALID_ADJUSTMENT_CATEGORIES = Set.of(
            "LATE_PENALTY", "VIOLATION", "BONUS", "ADVANCE"
    );

    @Transactional(readOnly = true)
    public List<AdminPayrollDtos.PayrollAdjustmentItemDto> listAdjustmentsByMonth(String monthParam) {
        String month = resolveMonth(monthParam);
        List<StaffPayrollAdjustmentEntity> items = adjustmentRepository.findByMonthKeyOrderByWorkDateDescCreatedAtDesc(month);
        if (items.isEmpty()) {
            return List.of();
        }
        Set<UUID> staffIds = items.stream().map(StaffPayrollAdjustmentEntity::getStaffId).collect(Collectors.toSet());
        Map<UUID, UserEntity> userMap = userRepository.findAllById(staffIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, u -> u, (a, b) -> a));
        return items.stream().map(e -> toAdjustmentDto(e, userMap.get(e.getStaffId()))).toList();
    }

    /**
     * Ghi nhận nhanh 1 sự kiện Thưởng / Phạt đi trễ / Vi phạm / Tạm ứng trong ca làm việc.
     * Tự động cộng dồn ánh xạ sang phiếu lương dự tính (PROVISIONAL) của nhân viên trong tháng đó.
     */
    @Transactional
    public AdminPayrollDtos.PayrollAdjustmentItemDto createAdjustment(
            AdminPayrollDtos.CreatePayrollAdjustmentRequest request,
            UUID actorId
    ) {
        UserEntity staff = userRepository.findById(request.staffId())
                .filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân sự."));

        String category = request.category() != null ? request.category().trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_ADJUSTMENT_CATEGORIES.contains(category)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Loại ghi nhận không hợp lệ (chỉ chấp nhận LATE_PENALTY, VIOLATION, BONUS, ADVANCE).");
        }
        if (request.amountVnd() == null || request.amountVnd() <= 0L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số tiền ghi nhận phải lớn hơn 0 VND.");
        }
        String reason = request.reason() != null ? request.reason().trim() : "";
        if (reason.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập lý do ghi nhận.");
        }

        LocalDate workDate = request.workDate();
        String monthKey = YearMonth.from(workDate).toString();
        assertMonthNotLocked(monthKey);

        StaffPayrollAdjustmentEntity saved = adjustmentRepository.save(StaffPayrollAdjustmentEntity.builder()
                .id(UUID.randomUUID())
                .staffId(staff.getId())
                .workDate(workDate)
                .monthKey(monthKey)
                .category(category)
                .amountVnd(request.amountVnd())
                .reason(reason)
                .createdBy(actorId)
                .createdAt(OffsetDateTime.now())
                .build());

        syncAdjustmentsToPayslip(staff.getId(), monthKey);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PAYROLL_ADJUSTMENT_LOGGED")
                .targetType("STAFF_PAYROLL_ADJUSTMENT")
                .targetId(saved.getId())
                .actorId(actorId)
                .reason("Ghi nhận " + categoryLabelVi(category) + " cho " + staff.getFullName()
                        + " (" + workDate + "): " + request.amountVnd() + " VND — " + reason)
                .metadata("{\"month\":\"" + monthKey + "\",\"category\":\"" + category
                        + "\",\"amountVnd\":" + request.amountVnd() + "}")
                .createdAt(Instant.now())
                .build());

        return toAdjustmentDto(saved, staff);
    }

    @Transactional
    public void deleteAdjustment(UUID adjustmentId, UUID actorId) {
        StaffPayrollAdjustmentEntity entity = adjustmentRepository.findById(adjustmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bản ghi thưởng/phạt."));
        assertMonthNotLocked(entity.getMonthKey());

        UUID staffId = entity.getStaffId();
        String monthKey = entity.getMonthKey();
        adjustmentRepository.delete(entity);
        adjustmentRepository.flush();

        syncAdjustmentsToPayslip(staffId, monthKey);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PAYROLL_ADJUSTMENT_DELETED")
                .targetType("STAFF_PAYROLL_ADJUSTMENT")
                .targetId(adjustmentId)
                .actorId(actorId)
                .reason("Xóa bản ghi " + categoryLabelVi(entity.getCategory()) + " ngày " + entity.getWorkDate()
                        + " (" + entity.getAmountVnd() + " VND)")
                .metadata("{\"month\":\"" + monthKey + "\"}")
                .createdAt(Instant.now())
                .build());
    }

    private void assertMonthNotLocked(String monthKey) {
        List<PayslipEntity> monthPayslips = payslipRepository.findByMonthOrderByStaffNameAsc(monthKey);
        if (monthPayslips.stream().anyMatch(p -> "FINAL".equalsIgnoreCase(p.getStatus()))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bảng lương tháng " + monthKey + " đã chốt FINAL, không thể thêm hoặc xóa ghi nhận thưởng/phạt.");
        }
    }

    private void syncAdjustmentsToPayslip(UUID staffId, String monthKey) {
        List<PayslipEntity> monthPayslips = payslipRepository.findByMonthOrderByStaffNameAsc(monthKey);
        PayslipEntity payslip = monthPayslips.stream()
                .filter(p -> Objects.equals(p.getStaffId(), staffId) && !"FINAL".equalsIgnoreCase(p.getStatus()))
                .findFirst()
                .orElse(null);
        if (payslip == null) {
            return;
        }
        List<StaffPayrollAdjustmentEntity> staffLogs = adjustmentRepository
                .findByMonthKeyAndStaffIdOrderByWorkDateAscCreatedAtAsc(monthKey, staffId);
        long bonus = sumByCategories(staffLogs, Set.of("BONUS"));
        long deductions = sumByCategories(staffLogs, Set.of("LATE_PENALTY", "VIOLATION"));
        long advance = sumByCategories(staffLogs, Set.of("ADVANCE"));
        String summaryNote = staffLogs.isEmpty() ? null : buildAdjustmentSummaryNote(staffLogs);

        long netSalary = Math.max(
                0L,
                safeLong(payslip.getBaseSalary())
                        + safeLong(payslip.getAllowance())
                        + bonus
                        + safeLong(payslip.getTipAmount())
                        - safeLong(payslip.getBhxhAmount())
                        - deductions
                        - advance
        );
        payslip.setBonus(bonus);
        payslip.setDeductions(deductions);
        payslip.setAdvanceAmount(advance);
        payslip.setPaymentNote(summaryNote);
        payslip.setNetSalary(netSalary);
        payslip.setUpdatedAt(OffsetDateTime.now());
        payslipRepository.save(payslip);
    }

    private long sumByCategories(List<StaffPayrollAdjustmentEntity> items, Set<String> categories) {
        return items.stream()
                .filter(e -> e.getCategory() != null && categories.contains(e.getCategory().toUpperCase(Locale.ROOT)))
                .mapToLong(e -> safeLong(e.getAmountVnd()))
                .sum();
    }

    private String buildAdjustmentSummaryNote(List<StaffPayrollAdjustmentEntity> items) {
        return items.stream()
                .sorted(Comparator.comparing(StaffPayrollAdjustmentEntity::getWorkDate)
                        .thenComparing(StaffPayrollAdjustmentEntity::getCreatedAt))
                .map(e -> {
                    String dateStr = String.format("%02d/%02d", e.getWorkDate().getDayOfMonth(), e.getWorkDate().getMonthValue());
                    String sign = "BONUS".equalsIgnoreCase(e.getCategory()) ? "+" : "-";
                    return dateStr + " · " + categoryLabelVi(e.getCategory()) + " (" + sign
                            + String.format(Locale.US, "%,d", safeLong(e.getAmountVnd())).replace(',', '.') + "đ): "
                            + e.getReason();
                })
                .collect(Collectors.joining("\n"));
    }

    private String categoryLabelVi(String category) {
        return switch (category != null ? category.toUpperCase(Locale.ROOT) : "") {
            case "LATE_PENALTY" -> "Phạt đi trễ";
            case "VIOLATION" -> "Phạt vi phạm";
            case "BONUS" -> "Thưởng nóng";
            case "ADVANCE" -> "Tạm ứng";
            default -> category;
        };
    }

    private AdminPayrollDtos.PayrollAdjustmentItemDto toAdjustmentDto(StaffPayrollAdjustmentEntity e, UserEntity user) {
        String staffName = user != null ? user.getFullName() : "Nhân viên";
        String empCode = user != null ? user.getEmployeeCode() : "—";
        String roleCode = (user != null && user.getRole() != null) ? user.getRole().getCode() : "STAFF";
        return new AdminPayrollDtos.PayrollAdjustmentItemDto(
                e.getId(),
                e.getStaffId(),
                staffName,
                empCode,
                roleCode,
                e.getWorkDate(),
                e.getMonthKey(),
                e.getCategory(),
                e.getAmountVnd(),
                e.getReason(),
                e.getCreatedBy(),
                e.getCreatedAt()
        );
    }

    /**
     * Thuật toán Largest-Remainder (Hamilton) chia quỹ Tip số nguyên VND đảm bảo SUM == tipPool tuyệt đối.
     */
    static Map<UUID, Long> distributeTipPoolLargestRemainder(Map<UUID, Integer> hoursByUser, long tipPool) {
        Map<UUID, Long> result = new LinkedHashMap<>();
        int totalHours = hoursByUser.values().stream().filter(h -> h != null && h > 0).mapToInt(Integer::intValue).sum();
        if (tipPool <= 0L || totalHours <= 0) {
            hoursByUser.keySet().forEach(id -> result.put(id, 0L));
            return result;
        }

        record SharePart(UUID staffId, long floorVnd, long remainderNum) {}
        List<SharePart> parts = new ArrayList<>();
        long sumFloor = 0L;

        for (Map.Entry<UUID, Integer> entry : hoursByUser.entrySet()) {
            int hrs = entry.getValue() != null ? Math.max(0, entry.getValue()) : 0;
            if (hrs == 0) {
                result.put(entry.getKey(), 0L);
                continue;
            }
            long numerator = Math.multiplyExact(tipPool, (long) hrs);
            long floor = numerator / totalHours;
            long rem = numerator % totalHours;
            sumFloor += floor;
            result.put(entry.getKey(), floor);
            parts.add(new SharePart(entry.getKey(), floor, rem));
        }

        long leftover = tipPool - sumFloor;
        parts.sort(Comparator.comparingLong(SharePart::remainderNum).reversed()
                .thenComparing(p -> p.staffId().toString()));
        for (int i = 0; i < leftover && i < parts.size(); i++) {
            UUID id = parts.get(i).staffId();
            result.put(id, result.get(id) + 1L);
        }
        return result;
    }

    private AdminPayrollDtos.PayrollEntryDto toEntryDto(PayslipEntity p, UserEntity user) {
        String roleCode = (user != null && user.getRole() != null) ? user.getRole().getCode() : "STAFF";
        String empCode = user != null ? user.getEmployeeCode() : "—";
        return new AdminPayrollDtos.PayrollEntryDto(
                p.getId(),
                p.getStaffId(),
                empCode,
                p.getStaffName(),
                roleCode,
                p.getMonth(),
                p.getStatus(),
                p.getPaymentStatus(),
                p.getWorkedHours(),
                p.getHourlyRate(),
                p.getBaseSalary(),
                p.getAllowance(),
                p.getBonus(),
                p.getTipAmount(),
                p.getDeductions(),
                p.getBhxhAmount(),
                p.getAdvanceAmount(),
                p.getNetSalary(),
                p.getPaidAt(),
                p.getPaymentNote()
        );
    }

    private String resolveMonth(String monthParam) {
        if (monthParam == null || monthParam.isBlank()) {
            return YearMonth.now(RESTAURANT_ZONE).toString();
        }
        String trimmed = monthParam.trim();
        if (!trimmed.matches("^\\d{4}-(0[1-9]|1[0-2])$")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Định dạng kỳ lương không hợp lệ (yêu cầu YYYY-MM, ví dụ 2026-12): " + monthParam);
        }
        return trimmed;
    }

    private UUID deterministicMonthUuid(String month) {
        return UUID.nameUUIDFromBytes(("PAYROLL:" + month).getBytes(StandardCharsets.UTF_8));
    }

    private String resolveKey(String h, String b) {
        if (h != null && !h.isBlank()) return h.trim();
        if (b != null && !b.isBlank()) return b.trim();
        return null;
    }

    static long calculateBhxhVnd(long baseSalaryVnd) {
        if (baseSalaryVnd <= 0L) return 0L;
        long cappedBase = Math.min(baseSalaryVnd, BHXH_STATUTORY_SALARY_CAP_VND);
        return Math.round(cappedBase * BHXH_EMPLOYEE_RATE);
    }

    private long defaultHourlyRate(String roleCode) {
        return switch (roleCode != null ? roleCode.toUpperCase(Locale.ROOT) : "") {
            case "MANAGER" -> DEFAULT_HOURLY_RATE_MANAGER_VND;
            case "CHEF" -> DEFAULT_HOURLY_RATE_CHEF_VND;
            case "CASHIER" -> DEFAULT_HOURLY_RATE_CASHIER_VND;
            default -> DEFAULT_HOURLY_RATE_STAFF_VND;
        };
    }

    private long defaultAllowance(String roleCode) {
        return switch (roleCode != null ? roleCode.toUpperCase(Locale.ROOT) : "") {
            case "MANAGER" -> DEFAULT_ALLOWANCE_MANAGER_VND;
            case "CHEF" -> DEFAULT_ALLOWANCE_CHEF_VND;
            default -> DEFAULT_ALLOWANCE_STAFF_VND;
        };
    }

    private long safeLong(Long val) {
        return val != null ? val : 0L;
    }
}
