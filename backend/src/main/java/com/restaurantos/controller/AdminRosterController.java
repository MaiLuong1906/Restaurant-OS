package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.common.dto.OpenShiftDto;
import com.restaurantos.dto.admin.AdminRosterDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.AdminRosterService;
import com.restaurantos.service.StaffScheduleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/roster")
@RequiredArgsConstructor
@Tag(name = "Admin Roster & Shift Approvals", description = "Xếp lịch ca tuần, duyệt đổi ca & tối ưu phân ca AI (UC_MGR_09, UC_OWN_09)")
public class AdminRosterController {

    private final AdminRosterService adminRosterService;
    private final StaffScheduleService staffScheduleService;

    @GetMapping
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Lấy bảng phân ca tuần, đơn nghỉ phép và yêu cầu đổi ca")
    public ResponseEntity<ApiResponse<AdminRosterDtos.WeeklyRosterResponse>> getWeeklyRoster(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminRosterService.getWeeklyRoster(weekStart),
                "Lấy lịch phân ca tuần thành công"));
    }

    @PostMapping("/shifts")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Gán hoặc cập nhật ca làm việc của nhân sự trong tuần")
    public ResponseEntity<ApiResponse<AdminRosterDtos.WorkShiftCellDto>> upsertWorkShift(
            @Valid @RequestBody AdminRosterDtos.UpsertWorkShiftRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminRosterService.upsertWorkShift(request, currentUser != null ? currentUser.getId() : null),
                "Cập nhật ca làm việc thành công"));
    }

    @PutMapping("/shifts/day")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Cập nhật đồng bộ danh sách nhiều ca rời trong ngày của nhân sự (chống trùng giờ)")
    public ResponseEntity<ApiResponse<List<AdminRosterDtos.WorkShiftCellDto>>> setDayShifts(
            @Valid @RequestBody AdminRosterDtos.SetDayShiftsRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminRosterService.setDayShifts(request, currentUser != null ? currentUser.getId() : null),
                "Cập nhật lịch ca trong ngày thành công"));
    }

    @GetMapping("/open-shifts")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Lấy danh sách ca trống đang mở đăng ký trong tuần")
    public ResponseEntity<ApiResponse<List<OpenShiftDto>>> listOpenShiftsForWeek(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                staffScheduleService.listOpenShiftsForWeek(weekStart),
                "Lấy danh sách ca trống thành công"));
    }

    @PostMapping("/open-shifts")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Quản lý mở ca trống cho nhân viên đăng ký")
    public ResponseEntity<ApiResponse<OpenShiftDto>> createOpenShift(
            @RequestBody StaffScheduleService.CreateOpenShiftRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                staffScheduleService.createOpenShift(request, currentUser != null ? currentUser.getId() : null),
                "Đã mở ca trống cho nhân viên đăng ký"));
    }

    @DeleteMapping("/open-shifts/{id}")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Quản lý xóa ca trống chưa có nhân viên đăng ký")
    public ResponseEntity<ApiResponse<Void>> deleteOpenShift(@PathVariable UUID id) {
        staffScheduleService.deleteOpenShift(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Đã xóa ca trống thành công"));
    }

    @GetMapping("/shift-registrations")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Lấy danh sách đơn đăng ký ca trống của nhân viên trong tuần")
    public ResponseEntity<ApiResponse<List<StaffScheduleService.AdminShiftRegistrationDto>>> listShiftRegistrations(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                staffScheduleService.listShiftRegistrationsForWeek(weekStart),
                "Lấy danh sách đơn đăng ký ca trống thành công"));
    }

    @PatchMapping("/shift-registrations/{id}/approve")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Phê duyệt đơn đăng ký ca trống và tự động thêm vào lịch tuần")
    public ResponseEntity<ApiResponse<StaffScheduleService.AdminShiftRegistrationDto>> approveShiftRegistration(
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                staffScheduleService.approveShiftRegistration(id),
                "Đã phê duyệt đăng ký ca và cập nhật lên lịch tuần"));
    }

    @PatchMapping("/shift-registrations/{id}/reject")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Từ chối đơn đăng ký ca trống và hoàn trả chỗ trống")
    public ResponseEntity<ApiResponse<StaffScheduleService.AdminShiftRegistrationDto>> rejectShiftRegistration(
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                staffScheduleService.rejectShiftRegistration(id),
                "Đã từ chối đăng ký ca và hoàn trả chỗ trống"));
    }

    @PostMapping("/publish")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Ban hành lịch phân ca tuần tới toàn bộ nhân sự (chỉ ca từ hôm nay trở đi)")
    public ResponseEntity<ApiResponse<Map<String, Object>>> publishRoster(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        AdminRosterDtos.PublishRosterResult result = adminRosterService.publishWeeklyRoster(
                weekStart, currentUser != null ? currentUser.getId() : null);
        String msg = "Đã ban hành lịch phân ca tuần (" + result.publishedShifts() + " ca)"
                + (result.coverageWarnings().isEmpty() ? "" : " — lưu ý " + result.coverageWarnings().size() + " cảnh báo phủ ca");
        return ResponseEntity.ok(ApiResponse.success(
                Map.of(
                        "publishedShifts", result.publishedShifts(),
                        "skippedPastShifts", result.skippedPastShifts(),
                        "coverageWarnings", result.coverageWarnings()
                ),
                msg));
    }

    @PatchMapping("/shift-swaps/{id}/approve")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Phê duyệt yêu cầu đổi ca nội bộ giữa 2 nhân sự")
    public ResponseEntity<ApiResponse<AdminRosterDtos.ShiftSwapAdminDto>> approveShiftSwap(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminRosterService.approveShiftSwap(id, currentUser != null ? currentUser.getId() : null),
                "Phê duyệt đổi ca thành công"));
    }

    @PatchMapping("/shift-swaps/{id}/reject")
    @PreAuthorize("hasAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE')")
    @Operation(summary = "Từ chối yêu cầu đổi ca nội bộ")
    public ResponseEntity<ApiResponse<AdminRosterDtos.ShiftSwapAdminDto>> rejectShiftSwap(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminRosterService.rejectShiftSwap(id, currentUser != null ? currentUser.getId() : null),
                "Đã từ chối yêu cầu đổi ca"));
    }

    @PostMapping("/ai-suggest")
    @PreAuthorize("hasAnyAuthority('HR:ROSTER_SHIFT:CREATE_APPROVE', 'AI:VOICE_FORECAST_SENTIMENT:EXECUTE')")
    @Operation(summary = "Chạy thuật toán AI tối ưu lịch phân ca tuần (UC_OWN_09)")
    public ResponseEntity<ApiResponse<AdminRosterDtos.AiRosterSuggestionResponse>> suggestAiRoster(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
            @RequestParam(defaultValue = "false") boolean autoApply
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminRosterService.generateAiOptimalRoster(weekStart, autoApply),
                autoApply ? "Đã áp dụng lịch phân ca tối ưu AI" : "Đã tạo gợi ý phân ca tối ưu AI"));
    }
}
