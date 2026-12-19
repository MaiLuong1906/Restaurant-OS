package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Entity ánh xạ bảng restaurant_profile — đại diện chi nhánh/nhà hàng trong mạng lưới chuỗi (UC_OWN_01).
 */
@Entity
@Table(name = "restaurant_profile")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RestaurantBranchEntity {

    @Id
    private UUID id;

    @Column(name = "branch_code", length = 40)
    private String branchCode;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(name = "brand_slogan", length = 255)
    private String brandSlogan;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String address;

    @Column(nullable = false, length = 20)
    private String phone;

    @Column(length = 150)
    private String email;

    @Column(name = "vietqr_bank_id", length = 50)
    private String vietqrBankId;

    @Column(name = "vietqr_account_no", length = 50)
    private String vietqrAccountNo;

    @Column(name = "vietqr_account_name", length = 100)
    private String vietqrAccountName;

    @Builder.Default
    @Column(name = "default_vat_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal defaultVatRate = new BigDecimal("8.00");

    @Builder.Default
    @Column(name = "default_service_charge", nullable = false, precision = 5, scale = 2)
    private BigDecimal defaultServiceCharge = BigDecimal.ZERO;

    @Column(name = "wifi_ssid", length = 100)
    private String wifiSsid;

    @Column(name = "wifi_password", length = 100)
    private String wifiPassword;

    @Column(precision = 10, scale = 7)
    private BigDecimal latitude;

    @Column(precision = 10, scale = 7)
    private BigDecimal longitude;

    @Builder.Default
    @Column(name = "geofence_radius_meters", nullable = false)
    private Integer geofenceRadiusMeters = 50;

    @Builder.Default
    @Column(name = "max_tables", nullable = false)
    private Integer maxTables = 30;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
