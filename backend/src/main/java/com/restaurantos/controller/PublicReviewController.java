package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.ReviewDtos;
import com.restaurantos.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reviews")
@RequiredArgsConstructor
@Tag(name = "Public Reviews", description = "Đánh giá công khai của thực khách (UC06)")
public class PublicReviewController {

    private final ReviewService reviewService;

    @GetMapping("/public")
    @Operation(summary = "Lấy điểm đánh giá trung bình và danh sách cảm nhận thực khách gần đây (công khai, ẩn SĐT)")
    public ResponseEntity<ApiResponse<ReviewDtos.PublicReviewsSummaryResponse>> getPublicReviews() {
        ReviewDtos.PublicReviewsSummaryResponse summary = reviewService.getPublicReviews();
        return ResponseEntity.ok(ApiResponse.success(summary));
    }
}
