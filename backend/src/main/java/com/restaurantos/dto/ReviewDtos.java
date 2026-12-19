package com.restaurantos.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ReviewDtos {

    private ReviewDtos() {}

    public record CreateReviewRequest(
            @NotBlank(message = "orderId là bắt buộc")
            String orderId,

            @NotNull(message = "ratingStars là bắt buộc")
            @Min(value = 1, message = "Số sao đánh giá tối thiểu là 1")
            @Max(value = 5, message = "Số sao đánh giá tối đa là 5")
            Integer ratingStars,

            @Min(value = 1, message = "Điểm món ăn tối thiểu là 1")
            @Max(value = 5, message = "Điểm món ăn tối đa là 5")
            Integer foodQualityScore,

            @Min(value = 1, message = "Điểm phục vụ tối thiểu là 1")
            @Max(value = 5, message = "Điểm phục vụ tối đa là 5")
            Integer serviceScore,

            @Size(max = 1000, message = "Nhận xét không vượt quá 1000 ký tự")
            String comment,

            @Size(max = 100, message = "Tên khách hàng không vượt quá 100 ký tự")
            String customerName,

            @Size(max = 20, message = "Số điện thoại không vượt quá 20 ký tự")
            String customerPhone,

            @Size(max = 100, message = "idempotencyKey không vượt quá 100 ký tự")
            String idempotencyKey
    ) {}

    /**
     * Phản hồi sau khi khách gửi đánh giá — tuyệt đối không trả customerPhone.
     */
    public record ReviewResponse(
            UUID id,
            UUID orderId,
            int ratingStars,
            Integer foodQualityScore,
            Integer serviceScore,
            String comment,
            String customerName,
            String sentimentLabel,
            boolean alertTriggered,
            Instant createdAt,
            String message
    ) {}

    /**
     * Item đánh giá công khai — tuyệt đối không chứa trường customerPhone.
     */
    public record PublicReviewItemDto(
            UUID id,
            int ratingStars,
            Integer foodQualityScore,
            Integer serviceScore,
            String comment,
            String customerName,
            String sentimentLabel,
            String managerResponse,
            Instant createdAt
    ) {}

    public record PublicReviewsSummaryResponse(
            double averageRating,
            long totalReviews,
            List<PublicReviewItemDto> reviews
    ) {}
}
