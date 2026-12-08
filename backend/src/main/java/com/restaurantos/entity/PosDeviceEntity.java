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
@Table(name = "pos_devices")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PosDeviceEntity {

    @Id
    private UUID id;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "device_type", nullable = false, length = 40)
    private String deviceType; // CASHIER_PRINTER, KITCHEN_PRINTER, KDS_TABLET, POS_TERMINAL

    @Column(length = 120)
    private String model;

    @Column(name = "ip_address", nullable = false, length = 64)
    private String ipAddress;

    @Builder.Default
    @Column(nullable = false)
    private Integer port = 9100;

    @Builder.Default
    @Column(nullable = false, length = 30)
    private String status = "ONLINE";

    @Builder.Default
    @Column(name = "paper_level_pct")
    private Integer paperLevelPct = 100;

    @Builder.Default
    @Column(name = "last_ping_ms")
    private Integer lastPingMs = 5;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
