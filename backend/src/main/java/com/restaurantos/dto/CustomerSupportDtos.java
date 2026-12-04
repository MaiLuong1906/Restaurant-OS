package com.restaurantos.dto;

import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CustomerSupportDtos {

    private CustomerSupportDtos() {}

    public record CallStaffRequest(
            @Size(max = 10, message = "Chỉ được chọn tối đa 10 nhu cầu hỗ trợ mỗi lần")
            List<@Size(max = 120, message = "Nội dung thẻ hỗ trợ không vượt quá 120 ký tự") String> tags,

            @Size(max = 300, message = "Ghi chú yêu cầu riêng không vượt quá 300 ký tự")
            String note,

            @Size(max = 100, message = "idempotencyKey không vượt quá 100 ký tự")
            String idempotencyKey
    ) {}

    public record CallStaffResponse(
            UUID tableId,
            String tableNumber,
            String summary,
            long cooldownSecondsLeft,
            Instant requestedAt,
            String message
    ) {}
}
