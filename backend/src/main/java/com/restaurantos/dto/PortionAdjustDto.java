package com.restaurantos.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** Bếp chỉnh trực tiếp số phần còn lại của món (tăng hoặc giảm). */
public class PortionAdjustDto {

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Request {
        @NotNull(message = "portions không được để trống")
        @Min(value = 0, message = "Số phần phải >= 0")
        @Max(value = 10000, message = "Số phần quá lớn")
        private Integer portions;
        private String reason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Result {
        private UUID dishId;
        private String dishName;
        private int oldPortions;
        private int newPortions;
        private String status;
        private boolean isAvailable;
    }

    /** Lịch sử chỉnh số phần cho quản lý: thời gian, món, cũ, mới, lý do. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class HistoryItem {
        private Instant adjustedAt;
        private String dishName;
        private int oldPortions;
        private int newPortions;
        private String reason;
    }
}
