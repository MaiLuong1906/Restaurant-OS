package com.restaurantos.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reviews")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewEntity {

    @Id
    private UUID id;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "rating_stars", nullable = false)
    private Integer ratingStars;

    @Column(name = "food_quality_score")
    private Integer foodQualityScore;

    @Column(name = "service_score")
    private Integer serviceScore;

    @Column(columnDefinition = "TEXT")
    private String comment;

    @Column(name = "customer_name", length = 100)
    private String customerName;

    @Column(name = "customer_phone", length = 20)
    private String customerPhone;

    @Column(name = "sentiment_label", length = 30)
    private String sentimentLabel;

    @Column(name = "manager_response", columnDefinition = "TEXT")
    private String managerResponse;

    @Column(name = "responded_by")
    private UUID respondedBy;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "ai_topics_json", columnDefinition = "jsonb")
    @Builder.Default
    private String aiTopicsJson = "[]";

    @Builder.Default
    @Column(name = "is_red_alert", nullable = false)
    private Boolean isRedAlert = false;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
