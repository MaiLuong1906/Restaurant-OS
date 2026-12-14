package com.restaurantos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "operating_expenses")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OperatingExpenseEntity {

    @Id
    private UUID id;

    @Column(name = "period_month", nullable = false, length = 7)
    private String periodMonth;

    @Column(nullable = false, length = 50)
    private String category; // RENT, UTILITIES, MARKETING, OTHER

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "amount_vnd", nullable = false)
    private Long amountVnd;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
