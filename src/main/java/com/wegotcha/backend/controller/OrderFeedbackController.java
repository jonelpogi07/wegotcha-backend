package com.wegotcha.backend.controller;

import com.wegotcha.backend.dto.CreateReviewRequest;
import com.wegotcha.backend.dto.CreateTargetReportRequest;
import com.wegotcha.backend.dto.ReportDTO;
import com.wegotcha.backend.dto.ReviewDTO;
import com.wegotcha.backend.service.OrderFeedbackService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** Client-side rating and reporting of the rider on delivery orders. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class OrderFeedbackController {
    private final OrderFeedbackService feedback;

    @PostMapping("/merchant-orders/{id}/rating")
    public ReviewDTO rateDelivery(@PathVariable Long id, @Valid @RequestBody CreateReviewRequest req) {
        return feedback.rateRider(id, req);
    }

    @PostMapping("/merchant-orders/{id}/store-rating")
    public ReviewDTO rateStore(@PathVariable Long id, @Valid @RequestBody CreateReviewRequest req) {
        return feedback.rateStore(id, req);
    }

    @PostMapping("/merchant-orders/{id}/report")
    public ReportDTO reportDelivery(@PathVariable Long id, @Valid @RequestBody CreateTargetReportRequest req) {
        return feedback.reportRider(id, req);
    }
}
