package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "promotions")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromotionEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 60)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "campaign_type", nullable = false, length = 40)
    private String campaignType; // HAPPY_HOUR, CART_DISCOUNT, COMBO_DEAL

    @Column(name = "discount_type", nullable = false, length = 20)
    private String discountType; // PERCENT, FIXED_VND

    @Column(name = "discount_value", nullable = false)
    private Long discountValue;

    @Builder.Default
    @Column(name = "min_order_vnd", nullable = false)
    private Long minOrderVnd = 0L;

    @Column(name = "max_discount_vnd")
    private Long maxDiscountVnd;

    @Column(name = "budget_cap_vnd")
    private Long budgetCapVnd;

    @Builder.Default
    @Column(name = "budget_used_vnd", nullable = false)
    private Long budgetUsedVnd = 0L;

    @Column(name = "start_time")
    private LocalTime startTime;

    @Column(name = "end_time")
    private LocalTime endTime;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "active_days_json", nullable = false, columnDefinition = "jsonb")
    @Builder.Default
    private String activeDaysJson = "[\"MON\",\"TUE\",\"WED\",\"THU\",\"FRI\",\"SAT\",\"SUN\"]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_categories_json", nullable = false, columnDefinition = "jsonb")
    @Builder.Default
    private String targetCategoriesJson = "[]";

    @Column(name = "valid_from")
    private Instant validFrom;

    @Column(name = "valid_to")
    private Instant validTo;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
