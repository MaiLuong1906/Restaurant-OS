package com.restaurantos.service;

import com.restaurantos.common.dto.auth.VerifyManagerPinRequest;
import com.restaurantos.common.dto.auth.VerifyManagerPinResponse;
import com.restaurantos.common.enums.Permission;
import com.restaurantos.dto.admin.AdminPayrollDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.PayslipEntity;
import com.restaurantos.entity.TipRecordEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.entity.WorkShiftEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.PayslipRepository;
import com.restaurantos.repository.TipRecordRepository;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.repository.WorkShiftRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    private final PayslipRepository payslipRepository;
    private final TipRecordRepository tipRecordRepository;
    private final WorkShiftRepository workShiftRepository;
    private final UserRepository userRepository;
    private final AuthService authService;
    private final AdminAuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public AdminPayrollDtos.AdminPayrollSummaryResponse getPayrollByMonth(String monthParam) {
        String month = resolveMonth(monthParam);
        List<PayslipEntity> existing = payslipRepository.findByMonthOrderByStaffNameAsc(month);
        Map<UUID, UserEntity> userMap = userRepository.findAll().stream()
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
     */
    @Transactional
    public AdminPayrollDtos.AdminPayrollSummaryResponse generatePayroll(AdminPayrollDtos.GeneratePayrollRequest request) {
        String month = resolveMonth(request.month());
        YearMonth ym = YearMonth.parse(month);
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();

        List<PayslipEntity> existing = payslipRepository.findByMonthOrderByStaffNameAsc(month);
        if (!existing.isEmpty() && existing.stream().allMatch(p -> "FINAL".equalsIgnoreCase(p.getStatus()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bảng lương tháng " + month + " đã được khóa/phê duyệt.");
        }

        List<UserEntity> activeStaff = userRepository.findAll().stream()
                .filter(u -> u.getDeletedAt() == null && Boolean.TRUE.equals(u.getIsActive()))
                .filter(u -> u.getRole() == null || !"OWNER".equalsIgnoreCase(u.getRole().getCode()))
                .toList();

        List<WorkShiftEntity> monthShifts = workShiftRepository
                .findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(start, end);

        Map<UUID, Integer> hoursByUser = new LinkedHashMap<>();
        for (UserEntity u : activeStaff) {
            int shiftHours = monthShifts.stream()
                    .filter(ws -> ws.getUserId().equals(u.getId()) && !"ABSENT".equalsIgnoreCase(ws.getStatus()))
                    .mapToInt(ws -> {
                        if (ws.getStartTime() != null && ws.getEndTime() != null) {
                            long hrs = Duration.between(ws.getStartTime(), ws.getEndTime()).toHours();
                            return (int) Math.max(4L, hrs);
                        }
                        return 8;
                    })
                    .sum();
            // Nếu nhân sự chưa có dữ liệu ca trong tháng vẫn cho giờ công chuẩn cơ bản 160h (hoặc thực tế nếu >0)
            hoursByUser.put(u.getId(), shiftHours > 0 ? shiftHours : 160);
        }

        int totalHoursAll = Math.max(1, hoursByUser.values().stream().mapToInt(Integer::intValue).sum());
        long tipPool = request.tipPoolVnd() != null ? request.tipPoolVnd() : 0L;

        Map<UUID, PayslipEntity> existingByStaff = existing.stream()
                .collect(Collectors.toMap(PayslipEntity::getStaffId, p -> p, (a, b) -> a));

        List<PayslipEntity> toSave = new ArrayList<>();
        List<TipRecordEntity> tipsToSave = new ArrayList<>();
        OffsetDateTime now = OffsetDateTime.now();

        for (UserEntity staff : activeStaff) {
            String roleCode = staff.getRole() != null ? staff.getRole().getCode() : "STAFF";
            int hours = hoursByUser.getOrDefault(staff.getId(), 160);
            long hourlyRate = defaultHourlyRate(roleCode);
            long baseSalary = hourlyRate * hours;
            long allowance = defaultAllowance(roleCode);
            long tipShare = tipPool > 0 ? Math.round(((double) tipPool * hours) / totalHoursAll) : 0L;
            long bhxh = Math.round(baseSalary * 0.08);
            long netSalary = Math.max(0L, baseSalary + allowance + tipShare - bhxh);

            PayslipEntity entity = existingByStaff.getOrDefault(staff.getId(), new PayslipEntity());
            entity.setStaffId(staff.getId());
            entity.setStaffName(staff.getFullName());
            entity.setMonth(month);
            entity.setMonthLabel("Tháng " + ym.getMonthValue() + "/" + ym.getYear());
            entity.setStatus("PROVISIONAL");
            entity.setPaymentStatus("EXPECTED");
            entity.setPeriodLabel("01/" + String.format("%02d", ym.getMonthValue()) + " – " + end.getDayOfMonth() + "/" + String.format("%02d", ym.getMonthValue()) + "/" + ym.getYear());
            entity.setPaymentDateLabel("Ngày 05 tháng kế tiếp");
            entity.setBaseSalary(baseSalary);
            entity.setWorkedHours(hours);
            entity.setHourlyRate(hourlyRate);
            entity.setAllowance(allowance);
            entity.setBonus(0L);
            entity.setTipAmount(tipShare);
            entity.setDeductions(0L);
            entity.setBhxhAmount(bhxh);
            entity.setAdvanceAmount(0L);
            entity.setNetSalary(netSalary);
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
                tip.setNote("Phân bổ tự động theo " + hours + "/" + totalHoursAll + " giờ công");
                tipsToSave.add(tip);
            }
        }

        payslipRepository.saveAll(toSave);
        // Xóa các bản ghi tip UNPAID cũ của kỳ để tránh nhân đôi khi bấm tính lại lương
        tipRecordRepository.deleteByMonthKeyAndPaymentStatus(month, "UNPAID");
        if (!tipsToSave.isEmpty()) {
            tipRecordRepository.saveAll(tipsToSave);
        }

        return getPayrollByMonth(month);
    }

    /**
     * Phê duyệt & khóa bảng lương bằng mã PIN thật của Chủ quán (HR:PAYROLL_TIP_POOL:APPROVE).
     */
    @Transactional
    public AdminPayrollDtos.AdminPayrollSummaryResponse approveAndLockPayroll(
            AdminPayrollDtos.ApprovePayrollRequest request,
            UUID actorId
    ) {
        String month = resolveMonth(request.month());
        VerifyManagerPinResponse pin = authService.verifyManagerPin(new VerifyManagerPinRequest(
                request.managerPin(),
                Permission.HR_PAYROLL_TIP_POOL_APPROVE.getAuthority(),
                null
        ));

        List<PayslipEntity> payslips = payslipRepository.findByMonthOrderByStaffNameAsc(month);
        if (payslips.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chưa có dữ liệu bảng lương tháng " + month + " để phê duyệt.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        for (PayslipEntity p : payslips) {
            p.setStatus("FINAL");
            p.setPaymentStatus("PAID");
            p.setPaidAt(now);
            p.setPaymentNote(request.note() != null && !request.note().isBlank()
                    ? request.note().trim()
                    : "Đã phê duyệt bởi " + pin.approverName());
            p.setUpdatedAt(now);
        }
        payslipRepository.saveAll(payslips);

        List<TipRecordEntity> tips = tipRecordRepository.findByMonthKeyOrderByTipDateDesc(month);
        for (TipRecordEntity t : tips) {
            t.setPaymentStatus("PAID");
            t.setPaymentNote("Đã chi trả cùng lương tháng " + month);
        }
        tipRecordRepository.saveAll(tips);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PAYROLL_APPROVED")
                .targetType("PAYROLL_MONTH")
                .targetId(UUID.randomUUID())
                .actorId(actorId)
                .approverId(pin.approverId())
                .reason("Chốt & phát hành bảng lương tháng " + month + " (" + payslips.size() + " nhân sự)")
                .createdAt(Instant.now())
                .build());

        return getPayrollByMonth(month);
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
                p.getPaidAt()
        );
    }

    private String resolveMonth(String monthParam) {
        if (monthParam != null && monthParam.matches("\\d{4}-\\d{2}")) {
            return monthParam;
        }
        return YearMonth.now(RESTAURANT_ZONE).toString();
    }

    private long defaultHourlyRate(String roleCode) {
        return switch (roleCode != null ? roleCode.toUpperCase(Locale.ROOT) : "") {
            case "MANAGER" -> 85_000L;
            case "CHEF" -> 65_000L;
            case "CASHIER" -> 45_000L;
            default -> 38_000L;
        };
    }

    private long defaultAllowance(String roleCode) {
        return switch (roleCode != null ? roleCode.toUpperCase(Locale.ROOT) : "") {
            case "MANAGER" -> 2_000_000L;
            case "CHEF" -> 1_200_000L;
            default -> 600_000L;
        };
    }

    private long safeLong(Long val) {
        return val != null ? val : 0L;
    }
}
