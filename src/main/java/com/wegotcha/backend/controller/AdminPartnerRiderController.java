package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.MerchantOrderStatus;
import com.wegotcha.backend.domain.PartnerRiderStatus;
import com.wegotcha.backend.dto.FlaggedRiderOrdersDTO;
import com.wegotcha.backend.dto.MerchantOrderDTO;
import com.wegotcha.backend.service.MerchantOrderService;
import com.wegotcha.backend.dto.PartnerRiderDTO;
import com.wegotcha.backend.dto.RiderModerationRequest;
import com.wegotcha.backend.service.AdminAuditService;
import com.wegotcha.backend.service.PartnerRiderService;
import com.wegotcha.backend.service.RiderOrderTimeoutService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminPartnerRiderController {
    private final PartnerRiderService riders;
    private final AdminAuditService audit;
    private final RiderOrderTimeoutService orders;
    private final MerchantOrderService merchantOrders;

    @GetMapping("/rider-orders/flagged")
    public FlaggedRiderOrdersDTO flagged() {
        return orders.flagged();
    }

    /** Online orders where the store has not handed the rider the delivery fee. */
    @GetMapping("/rider-orders/unpaid-fees")
    public List<MerchantOrderDTO> unpaidRiderFees() {
        return merchantOrders.unpaidRiderFees();
    }

    @PostMapping("/rider-orders/{id}/rider-fee-paid")
    public MerchantOrderDTO markRiderFeePaid(@PathVariable Long id) {
        MerchantOrderDTO d = merchantOrders.markRiderFeePaid(id);
        audit.record("RIDER_FEE_PAID", "MERCHANT_ORDER", id, "marked paid by admin");
        return d;
    }

    @GetMapping("/orders")
    public Page<MerchantOrderDTO> orders(@RequestParam(required = false) String q,
                                         @RequestParam(required = false) MerchantOrderStatus status,
                                         @RequestParam(required = false) String startDate,
                                         @RequestParam(required = false) String endDate,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        LocalDateTime start = AdminController.parseDate(startDate);
        LocalDateTime end = AdminController.parseDate(endDate);
        AdminController.validateDateRange(start, end);
        return merchantOrders.adminList(q, status, start, end, page, size);
    }

    @PostMapping("/orders/{id}/checked")
    public MerchantOrderDTO markChecked(@PathVariable Long id) {
        MerchantOrderDTO d = merchantOrders.markChecked(id);
        audit.record("ORDER_CHECKED", "MERCHANT_ORDER", id, "reason=" + d.getFlagReason());
        return d;
    }

    @GetMapping("/partner-riders")
    public Page<PartnerRiderDTO> list(@RequestParam(required = false) PartnerRiderStatus status,
                                      @RequestParam(defaultValue = "0") int page) {
        return riders.list(status, page);
    }

    @PostMapping("/partner-riders/{id}/moderate")
    public PartnerRiderDTO moderate(@PathVariable Long id, @Valid @RequestBody RiderModerationRequest req) {
        PartnerRiderDTO d = riders.moderate(id, req);
        audit.record("MODERATE_PARTNER_RIDER", "PARTNER_RIDER", id, "action=" + req.getAction());
        return d;
    }
}
