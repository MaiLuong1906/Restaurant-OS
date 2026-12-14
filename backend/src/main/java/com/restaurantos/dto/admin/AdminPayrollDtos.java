package com.restaurantos.dto.admin;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho Tính lương tự động & Phân bổ Quỹ Tip tập trung (UC_OWN_05).
 */
public final class AdminPayrollDtos {

    private AdminPayrollDtos() {}

    public record PayrollEntryDto(
            UUID id,
            UUID staffId,
            String employeeCode,
            String staffName,
            String roleCode,
            String month,
            String status, // PROVISIONAL, FINAL
            String paymentStatus, // EXPECTED, PAID
            Integer workedHours,
            Long hourlyRate,
            Long baseSalary,
            Long allowance,
            Long bonus,
            Long tipAmount,
            Long deductions,
            Long bhxhAmount,
            Long advanceAmount,
            Long netSalary,
            OffsetDateTime paidAt
    ) {}

    public record AdminPayrollSummaryResponse(
            String month,
            Boolean isLocked,
            Integer staffCount,
            Integer totalWorkedHours,
            Long totalBaseAndAllowance,
            Long totalTipPool,
            Long totalNetPayroll,
            List<PayrollEntryDto> entries
    ) {}

    public record GeneratePayrollRequest(
            @NotBlank(message = "Tháng kỳ lương (YYYY-MM) không được để trống")
            String month,
            @Min(value = 0, message = "Tổng quỹ Tip không được âm")
            Long tipPoolVnd,
            String idempotencyKey
    ) {}

    public record ApprovePayrollRequest(
            @NotBlank(message = "Tháng kỳ lương (YYYY-MM) không được để trống")
            String month,
            @NotBlank(message = "Bắt buộc nhập mã PIN Chủ quán/Quản lý để chốt bảng lương")
            String managerPin,
            String note
    ) {}

    public record MarkPayrollPaidRequest(
            @NotBlank(message = "Tháng kỳ lương (YYYY-MM) không được để trống")
            String month,
            String note
    ) {}
}
