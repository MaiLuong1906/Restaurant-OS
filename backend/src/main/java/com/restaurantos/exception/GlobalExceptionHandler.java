package com.restaurantos.exception;

import com.restaurantos.common.dto.ApiResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    public record FieldValidationError(String field, String reason) {}

    /**
     * 1. Bắt lỗi kiểm tra tính hợp lệ dữ liệu (@Valid, @Pattern, @Email, @NotBlank...)
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidationException(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }

        String firstMessage = errors.values().stream().findFirst().orElse("Dữ liệu đầu vào không hợp lệ");
        log.warn("Validation thất bại: {}", errors);

        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error("VALIDATION_ERROR", firstMessage, errors));
    }

    /**
     * 2. Bắt lỗi nghiệp vụ đặt bàn & domain (BusinessException / ResourceNotFoundException)
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException ex) {
        log.warn("Ngoại lệ nghiệp vụ [{}]: {}", ex.getErrorCode(), ex.getMessage());
        return ResponseEntity.status(ex.getStatus())
                .body(ApiResponse.error(ex.getErrorCode(), ex.getMessage(), ex.getDetails()));
    }

    /**
     * 3. Bắt lỗi nghiệp vụ ném qua ResponseStatusException (400, 404, 409...)
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Void>> handleResponseStatusException(ResponseStatusException ex) {
        String reason = ex.getReason() != null ? ex.getReason() : ex.getStatusCode().toString();
        String errorCode = "BUSINESS_ERROR";
        if (ex.getStatusCode() == HttpStatus.CONFLICT) {
            errorCode = "CONFLICT";
        } else if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
            errorCode = "NOT_FOUND";
        } else if (ex.getStatusCode() == HttpStatus.BAD_REQUEST) {
            errorCode = "BAD_REQUEST";
        } else if (ex.getStatusCode() == HttpStatus.FORBIDDEN) {
            errorCode = "FORBIDDEN";
        } else if (ex.getStatusCode() == HttpStatus.UNAUTHORIZED) {
            errorCode = "UNAUTHORIZED";
        }

        log.warn("Ngoại lệ nghiệp vụ: status={}, reason={}", ex.getStatusCode(), reason);
        return ResponseEntity.status(ex.getStatusCode())
                .body(ApiResponse.error(errorCode, reason, null));
    }

    /**
     * 4. Bắt lỗi vi phạm toàn vẹn dữ liệu Database (Unique key / FK)
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        log.warn("Vi phạm toàn vẹn dữ liệu DB: {}", ex.getMessage());
        String msg = "Dữ liệu bị trùng lặp hoặc vi phạm ràng buộc hệ thống";
        String detail = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : ex.getMessage();
        if (detail != null && detail.contains("category_id")) {
            msg = "Thiếu danh mục hoặc danh mục không tồn tại trong hệ thống (category_id)";
        } else if (ex.getMessage() != null && ex.getMessage().contains("users_username_key")) {
            msg = "Tên đăng nhập đã tồn tại trong hệ thống";
        } else if (ex.getMessage() != null && ex.getMessage().contains("users_email_key")) {
            msg = "Email đã tồn tại trong hệ thống";
        } else if (ex.getMessage() != null && ex.getMessage().contains("employee_code")) {
            msg = "Mã nhân viên đã tồn tại trong hệ thống";
        } else if (detail != null && (detail.contains("uq_active_table_assignment") || detail.contains("uq_order_table_pair"))) {
            msg = "Xung đột thao tác gộp/tách bàn đồng thời. Vui lòng tải lại sơ đồ bàn và thử lại.";
        } else if (detail != null && detail.contains("uq_pos_table_operations_idempotency_key")) {
            msg = "Khóa chống trùng lặp (idempotencyKey) đang được xử lý hoặc đã sử dụng cho thao tác khác.";
        } else if (detail != null && detail.contains("payments_idempotency_key_key")) {
            msg = "Giao dịch thanh toán với khóa chống trùng lặp này đang được xử lý hoặc đã hoàn tất.";
        } else if (detail != null && detail.contains("bills_bill_code_key")) {
            msg = "Xung đột mã hóa đơn đồng thời. Vui lòng thử lại.";
        } else if (detail != null && detail.contains("uq_cash_shifts_single_open")) {
            msg = "Đã có một ca thu ngân đang mở. Vui lòng chốt ca hiện tại trước khi mở ca mới.";
        } else if (detail != null && detail.contains("cash_shift_payouts_idempotency_key_key")) {
            msg = "Phiếu chi nội bộ với khóa chống trùng lặp này đang được xử lý hoặc đã tồn tại.";
        } else if (detail != null && detail.contains("chk_cash_shifts_closing_cash_non_negative")) {
            msg = "Số tiền chi vượt quá số dư tiền mặt khả dụng trong két.";
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.error("CONFLICT", msg, detail));
    }

    /**
     * 5. Bắt lỗi vi phạm ràng buộc ConstraintViolation
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        log.warn("Vi phạm ràng buộc dữ liệu: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error("VALIDATION_ERROR", ex.getMessage(), null));
    }

    /**
     * 6. Bắt lỗi thiếu query param, sai kiểu tham số hoặc JSON lỗi
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParam(MissingServletRequestParameterException ex) {
        FieldValidationError detail = new FieldValidationError(ex.getParameterName(), "Tham số bắt buộc bị thiếu");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error("MISSING_PARAMETER", "Thiếu tham số bắt buộc: " + ex.getParameterName(), List.of(detail)));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        FieldValidationError detail = new FieldValidationError(ex.getName(), "Giá trị không đúng định dạng yêu cầu");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error("INVALID_PARAMETER", "Tham số '" + ex.getName() + "' không hợp lệ", List.of(detail)));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        log.warn("Invalid JSON payload: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error("INVALID_REQUEST_BODY", "Nội dung JSON gửi lên không hợp lệ hoặc sai định dạng kiểu dữ liệu", null));
    }

    /**
     * 7. Bắt lỗi tham số phương thức không hợp lệ (IllegalArgumentException)
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException ex) {
        log.warn("Tham số không hợp lệ: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error("INVALID_ARGUMENT", ex.getMessage(), null));
    }

    /**
     * 7b. Bắt lỗi phân quyền RBAC (403 Forbidden) và xác thực (401 Unauthorized)
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        log.warn("Truy cập bị từ chối (403 Forbidden): {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiResponse.error("FORBIDDEN", "Bạn không có quyền thực hiện thao tác này.", null));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthenticationException(AuthenticationException ex) {
        log.warn("Xác thực thất bại (401 Unauthorized): {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error("UNAUTHORIZED", "Phiên đăng nhập không hợp lệ hoặc đã hết hạn.", null));
    }

    /**
     * 8. Bắt tất cả lỗi hệ thống chưa được định nghĩa (Fallback 500)
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGenericException(Exception ex) {
        log.error("Sự cố hệ thống chưa xử lý: ", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("INTERNAL_SERVER_ERROR", "Đã xảy ra sự cố hệ thống, vui lòng thử lại sau.", null));
    }
}