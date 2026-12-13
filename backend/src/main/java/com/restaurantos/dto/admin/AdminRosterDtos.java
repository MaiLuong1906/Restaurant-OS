package com.restaurantos.dto.admin;

import com.restaurantos.common.dto.LeaveRequestDto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTOs cho Lịch phân ca tuần, Phê duyệt đổi ca / nghỉ phép & Tối ưu phân ca AI (UC_MGR_09, UC_OWN_09).
 */
public final class AdminRosterDtos {

    private AdminRosterDtos() {}

    public record WorkShiftCellDto(
            UUID shiftId,
            LocalDate shiftDate,
            String shiftType, // MORNING, AFTERNOON, NIGHT, SPLIT
            LocalTime startTime,
            LocalTime endTime,
            String roleInShift,
            String status,
            Boolean isPublished
    ) {}

    public record StaffRosterRowDto(
            UUID userId,
            String employeeCode,
            String fullName,
            String roleCode,
            String roleDisplayName,
            String department, // BOH, FOH, Cashier, Management
            Map<String, WorkShiftCellDto> shiftsByDate // key = yyyy-MM-dd
    ) {}

    public record ShiftSwapAdminDto(
            UUID id,
            UUID requesterId,
            String requesterName,
            LocalDate requesterShiftDate,
            String requesterShiftType,
            UUID targetUserId,
            String targetUserName,
            LocalDate targetShiftDate,
            String targetShiftType,
            String status,
            String reason,
            Instant createdAt
    ) {}

    public record WeeklyRosterResponse(
            LocalDate weekStart,
            LocalDate weekEnd,
            Boolean allPublished,
            Integer totalAssignedShifts,
            Integer pendingLeavesCount,
            Integer pendingSwapsCount,
            List<StaffRosterRowDto> staffRows,
            List<LeaveRequestDto> leaveRequests,
            List<ShiftSwapAdminDto> shiftSwaps
    ) {}

    public record UpsertWorkShiftRequest(
            @NotNull(message = "userId không được để trống")
            UUID userId,
            @NotNull(message = "shiftDate không được để trống")
            LocalDate shiftDate,
            @NotBlank(message = "shiftType không được để trống")
            String shiftType, // MORNING, AFTERNOON, NIGHT, SPLIT, OFF
            LocalTime startTime,
            LocalTime endTime,
            String roleInShift
    ) {}

    public record AiRosterSuggestionItem(
            UUID userId,
            String fullName,
            String roleCode,
            LocalDate shiftDate,
            String shiftType,
            String reason
    ) {}

    public record AiRosterSuggestionResponse(
            LocalDate weekStart,
            Long estimatedLaborSavingsVnd,
            String strategySummary,
            List<AiRosterSuggestionItem> suggestions
    ) {}

    public record PublishRosterResult(
            int publishedShifts,
            int skippedPastShifts,
            List<String> coverageWarnings
    ) {}
}
