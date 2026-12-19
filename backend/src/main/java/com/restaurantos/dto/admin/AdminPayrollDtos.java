package com.restaurantos.dto.admin;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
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
            OffsetDateTime paidAt,
            String paymentNote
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

    public record UpdatePayslipAdjustmentRequest(
            @Min(value = 0, message = "Tiền thưởng không được âm")
            Long bonus,
            @Min(value = 0, message = "Tiền trừ phạt / khấu trừ không được âm")
            Long deductions,
            @Min(value = 0, message = "Tiền tạm ứng không được âm")
            Long advanceAmount,
            String note
    ) {}

    public record PayrollAdjustmentItemDto(
            UUID id,
            UUID staffId,
            String staffName,
            String employeeCode,
            String roleCode,
            LocalDate workDate,
            String monthKey,
            String category, // LATE_PENALTY, VIOLATION, BONUS, ADVANCE
            Long amountVnd,
            String reason,
            UUID createdBy,
            OffsetDateTime createdAt
    ) {}

    public record CreatePayrollAdjustmentRequest(
            @NotNull(message = "Vui lòng chọn nhân sự")
            UUID staffId,
            @NotNull(message = "Vui lòng chọn ngày ghi nhận")
            LocalDate workDate,
            @NotBlank(message = "Vui lòng chọn loại ghi nhận")
            String category,
            @NotNull(message = "Số tiền không được để trống")
            @Min(value = 1000, message = "Số tiền tối thiểu 1.000 VND")
            Long amountVnd,
            @NotBlank(message = "Vui lòng nhập lý do ghi nhận")
            String reason
    ) {}
}
