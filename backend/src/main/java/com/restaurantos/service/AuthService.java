package com.restaurantos.service;

import com.restaurantos.common.dto.auth.*;
import com.restaurantos.common.dto.user.UserResponseDto;
import com.restaurantos.common.enums.Permission;
import com.restaurantos.common.enums.UserRole;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthService {

    private static final List<String> KDS_PIN_ROLES = List.of("CHEF", "MANAGER", "OWNER");
    private static final List<String> MANAGER_PIN_ROLES = List.of("MANAGER", "OWNER");

    private static final int STAFF_MAX_FAILED_ATTEMPTS = 5;
    private static final long STAFF_ATTEMPT_WINDOW_SECONDS = 900; // 15 phút
    private static final long STAFF_LOCKOUT_SECONDS = 300; // 5 phút

    private static final int KDS_MAX_FAILED_ATTEMPTS = 5;
    private static final long KDS_ATTEMPT_WINDOW_SECONDS = 300; // 5 phút
    private static final long KDS_LOCKOUT_SECONDS = 60; // 1 phút

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;

    private final ConcurrentHashMap<String, AttemptTracker> staffAttemptTrackers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AttemptTracker> kdsAttemptTrackers = new ConcurrentHashMap<>();

    private record AttemptTracker(int failedCount, Instant windowStart, Instant lockedUntil) {}

    /**
     * Đăng nhập tài khoản nhân sự bằng Số điện thoại / Username / Mã nhân viên + Mật khẩu.
     */
    @Transactional(readOnly = true)
    public LoginResponse loginStaff(LoginRequest request) {
        String identifier = request.identifier().trim();
        String phoneLookup = normalizePhoneCandidate(identifier);
        String rateLimitKey = phoneLookup.toLowerCase(Locale.ROOT);

        ensureNotLocked(staffAttemptTrackers, rateLimitKey,
                "Tài khoản tạm khóa do đăng nhập sai quá nhiều lần. Vui lòng thử lại sau ");

        UserEntity user = userRepository.findByPhoneAndDeletedAtIsNull(phoneLookup)
                .or(() -> userRepository.findByUsernameAndDeletedAtIsNull(identifier))
                .or(() -> userRepository.findByEmployeeCodeIgnoreCaseAndDeletedAtIsNull(identifier))
                .orElse(null);

        if (user == null) {
            recordFailure(staffAttemptTrackers, rateLimitKey,
                    STAFF_MAX_FAILED_ATTEMPTS, STAFF_ATTEMPT_WINDOW_SECONDS, STAFF_LOCKOUT_SECONDS);
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Thông tin đăng nhập không chính xác");
        }

        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Tài khoản đang bị tạm khóa. Vui lòng liên hệ Quản lý.");
        }

        if (user.getPasswordHash() == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            recordFailure(staffAttemptTrackers, rateLimitKey,
                    STAFF_MAX_FAILED_ATTEMPTS, STAFF_ATTEMPT_WINDOW_SECONDS, STAFF_LOCKOUT_SECONDS);
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Thông tin đăng nhập không chính xác");
        }

        staffAttemptTrackers.remove(rateLimitKey);

        UserRole role = resolveUserRole(user);
        String token = jwtTokenProvider.generateStaffToken(user, role);
        Set<String> permissions = role.getPermissions().stream()
                .map(Permission::getAuthority)
                .collect(Collectors.toUnmodifiableSet());

        log.info("Đăng nhập nhân sự thành công: username={}, role={}", user.getUsername(), role.name());
        return new LoginResponse(
                token,
                "Bearer",
                jwtTokenProvider.getStaffExpirationSeconds(),
                UserResponseDto.fromEntity(user),
                permissions
        );
    }

    /**
     * Đăng nhập trạm KDS bằng mã PIN cá nhân (lọc sẵn tại DB chỉ lấy user active có PIN và thuộc nhóm role KDS).
     */
    @Transactional(readOnly = true)
    public KdsSessionResponse loginKdsPin(KdsPinLoginRequest request) {
        String tabletId = (request.tabletId() != null && !request.tabletId().isBlank())
                ? request.tabletId().trim()
                : "tablet-main-kitchen";
        String rateLimitKey = tabletId.toLowerCase(Locale.ROOT);

        ensureNotLocked(kdsAttemptTrackers, rateLimitKey,
                "Trạm KDS tạm khóa do nhập sai mã PIN quá nhiều lần. Vui lòng thử lại sau ");

        List<UserEntity> candidates = userRepository.findActiveUsersWithPinByRoleCodes(KDS_PIN_ROLES);

        UserEntity matchedUser = candidates.stream()
                .filter(u -> resolveUserRole(u).hasPermission(Permission.AUTH_KDS_PIN_EXECUTE))
                .filter(u -> matchesPin(request.pin(), u.getPinCodeHash()))
                .findFirst()
                .orElse(null);

        if (matchedUser == null) {
            recordFailure(kdsAttemptTrackers, rateLimitKey,
                    KDS_MAX_FAILED_ATTEMPTS, KDS_ATTEMPT_WINDOW_SECONDS, KDS_LOCKOUT_SECONDS);
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Mã PIN KDS không đúng hoặc tài khoản không có quyền vào bếp");
        }

        kdsAttemptTrackers.remove(rateLimitKey);

        UserRole role = resolveUserRole(matchedUser);

        String token = jwtTokenProvider.generateKdsToken(matchedUser, role, tabletId);
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(jwtTokenProvider.getKdsExpirationSeconds());

        log.info("Đăng nhập KDS PIN thành công: employeeCode={}, role={}, tabletId={}",
                matchedUser.getEmployeeCode(), role.name(), tabletId);

        return new KdsSessionResponse(
                token,
                "Bearer",
                jwtTokenProvider.getKdsExpirationSeconds(),
                tabletId,
                matchedUser.getId(),
                matchedUser.getEmployeeCode(),
                matchedUser.getFullName(),
                role.name(),
                JwtTokenProvider.KDS_TABLET_AUTHORITIES,
                now,
                expiresAt
        );
    }

    /**
     * Xác thực mã PIN Quản lý / Chủ quán để phê duyệt ngoại lệ (hủy món, hoàn bill, chiết khấu vượt trần).
     */
    @Transactional(readOnly = true)
    public VerifyManagerPinResponse verifyManagerPin(VerifyManagerPinRequest request) {
        Permission requiredPerm;
        if (request.requiredPermission() == null || request.requiredPermission().isBlank()) {
            requiredPerm = Permission.AUTH_MANAGER_PIN_APPROVE;
        } else {
            requiredPerm = Permission.fromAuthority(request.requiredPermission())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Mã quyền yêu cầu không hợp lệ: " + request.requiredPermission()));
        }

        List<UserEntity> candidates = userRepository.findActiveUsersWithPinByRoleCodes(MANAGER_PIN_ROLES);

        UserEntity approver = candidates.stream()
                .filter(u -> resolveUserRole(u).hasPermission(Permission.AUTH_MANAGER_PIN_APPROVE))
                .filter(u -> matchesPin(request.pin(), u.getPinCodeHash()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Mã PIN Quản lý không đúng hoặc không có thẩm quyền phê duyệt"));

        UserRole approverRole = resolveUserRole(approver);

        if (!approverRole.hasPermission(requiredPerm)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Tài khoản " + approverRole.getDisplayName() + " không có quyền phê duyệt: " + requiredPerm.getAuthority());
        }

        if (request.requestedDiscountPercent() != null
                && request.requestedDiscountPercent() > approverRole.getDefaultDiscountCeiling()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Mức giảm giá " + request.requestedDiscountPercent() + "% vượt quá trần cho phép ("
                            + approverRole.getDefaultDiscountCeiling() + "%) của " + approverRole.getDisplayName()
                            + ". Vui lòng yêu cầu Chủ nhà hàng duyệt.");
        }

        String approvalToken = jwtTokenProvider.generateManagerApprovalToken(
                approver, approverRole, requiredPerm, request.requestedDiscountPercent());
        log.info("Xác thực PIN duyệt ngoại lệ thành công: approver={}, role={}, perm={}",
                approver.getUsername(), approverRole.name(), requiredPerm.getAuthority());

        return new VerifyManagerPinResponse(
                true,
                approver.getId(),
                approver.getEmployeeCode(),
                approver.getFullName(),
                approverRole.name(),
                approverRole.getDefaultDiscountCeiling(),
                approvalToken,
                jwtTokenProvider.getApprovalExpirationSeconds()
        );
    }

    /**
     * Lấy thông tin người dùng hiện tại từ phiên đăng nhập JWT.
     * Trả về đúng tập quyền thực tế của phiên hiện hành (ví dụ phiên KDS_TABLET chỉ trả về quyền KDS, không lộ quyền OWNER/MANAGER).
     */
    public LoginResponse getCurrentSessionInfo(UserEntity currentUser, Authentication authentication) {
        if (currentUser == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Chưa đăng nhập");
        }
        Set<String> permissions;
        if (authentication != null && authentication.getAuthorities() != null && !authentication.getAuthorities().isEmpty()) {
            permissions = authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .filter(a -> !a.startsWith("ROLE_"))
                    .collect(Collectors.toUnmodifiableSet());
        } else {
            UserRole role = resolveUserRole(currentUser);
            permissions = role.getPermissions().stream()
                    .map(Permission::getAuthority)
                    .collect(Collectors.toUnmodifiableSet());
        }
        return new LoginResponse(
                null,
                "Bearer",
                0,
                UserResponseDto.fromEntity(currentUser),
                permissions
        );
    }

    private UserRole resolveUserRole(UserEntity user) {
        String code = user.getRole() != null ? user.getRole().getCode() : "STAFF";
        return UserRole.fromCode(code).orElse(UserRole.STAFF);
    }

    /**
     * Chuẩn hóa chuỗi SĐT nếu người dùng nhập kèm khoảng trắng hoặc dấu gạch (VD: "0912 345 678" -> "0912345678").
     */
    private String normalizePhoneCandidate(String identifier) {
        if (identifier.matches("^[0-9\\s\\-.]+$")) {
            return identifier.replaceAll("[\\s\\-.]", "");
        }
        return identifier;
    }

    private void ensureNotLocked(
            ConcurrentHashMap<String, AttemptTracker> trackers,
            String key,
            String messagePrefix
    ) {
        AttemptTracker tracker = trackers.get(key);
        if (tracker == null || tracker.lockedUntil() == null) {
            return;
        }
        Instant now = Instant.now();
        if (tracker.lockedUntil().isAfter(now)) {
            long secondsLeft = Math.max(1, tracker.lockedUntil().getEpochSecond() - now.getEpochSecond());
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    messagePrefix + secondsLeft + " giây.");
        }
        trackers.remove(key);
    }

    private void recordFailure(
            ConcurrentHashMap<String, AttemptTracker> trackers,
            String key,
            int maxAttempts,
            long windowSeconds,
            long lockoutSeconds
    ) {
        Instant now = Instant.now();
        trackers.compute(key, (k, existing) -> {
            if (existing == null || existing.windowStart().plusSeconds(windowSeconds).isBefore(now)) {
                return new AttemptTracker(1, now, null);
            }
            int nextCount = existing.failedCount() + 1;
            Instant lockedUntil = nextCount >= maxAttempts ? now.plusSeconds(lockoutSeconds) : null;
            return new AttemptTracker(nextCount, existing.windowStart(), lockedUntil);
        });
    }

    /**
     * Hỗ trợ so khớp cả BCrypt (mã PIN tạo qua AdminUserController) và SHA-256 hex (seed data V2).
     */
    private boolean matchesPin(String rawPin, String storedHash) {
        if (rawPin == null || storedHash == null || storedHash.isBlank()) {
            return false;
        }
        if (storedHash.startsWith("$2a$") || storedHash.startsWith("$2b$") || storedHash.startsWith("$2y$")) {
            return passwordEncoder.matches(rawPin, storedHash);
        }
        if (storedHash.length() == 64) {
            return storedHash.equalsIgnoreCase(sha256Hex(rawPin));
        }
        return false;
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 không khả dụng", e);
        }
    }
}
