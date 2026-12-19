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
@Table(name = "shift_swaps")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShiftSwapEntity {

    @Id
    private UUID id;

    @Column(name = "requester_id", nullable = false)
    private UUID requesterId;

    @Column(name = "requester_shift_id", nullable = false)
    private UUID requesterShiftId;

    @Column(name = "target_user_id", nullable = false)
    private UUID targetUserId;

    @Column(name = "target_shift_id", nullable = false)
    private UUID targetShiftId;

    @Builder.Default
    @Column(nullable = false, length = 30)
    private String status = "PENDING_MANAGER"; // PENDING_PEER, PENDING_MANAGER, APPROVED, REJECTED

    @Column(columnDefinition = "TEXT")
    private String reason;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
