package com.wegotcha.backend.controller;

import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.service.ArrivalCodeService;
import com.wegotcha.backend.service.MerchantOrderService;
import com.wegotcha.backend.service.OrderRouteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/merchant-orders")
@RequiredArgsConstructor
public class MerchantOrderController {
    private final MerchantOrderService orderService;
    private final OrderRouteService routeService;

    @PostMapping
    public MerchantOrderDTO place(@Valid @RequestBody CreateMerchantOrderRequest request) {
        return orderService.place(request);
    }

    @GetMapping("/mine")
    public Page<MerchantOrderDTO> mine(@RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return orderService.mine(page, size);
    }

    @GetMapping("/store")
    public Page<MerchantOrderDTO> store(@RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size,
                                        @RequestParam(required = false) Long merchantId) {
        return orderService.merchantOrders(page, size, merchantId);
    }

    @GetMapping("/{id}")
    public MerchantOrderDTO get(@PathVariable Long id) { return orderService.get(id); }

    @GetMapping("/{id}/route")
    public OrderRouteDTO route(@PathVariable Long id) { return routeService.route(id); }

    @PostMapping("/{id}/confirm")
    public MerchantOrderDTO confirm(@PathVariable Long id) { return orderService.confirm(id); }

    @PostMapping("/{id}/reject")
    public MerchantOrderDTO reject(@PathVariable Long id, @Valid @RequestBody DeclineMerchantOrderRequest request) {
        return orderService.reject(id, request.getReason());
    }

    @PostMapping("/{id}/cancel")
    public MerchantOrderDTO cancel(@PathVariable Long id) { return orderService.cancelByClient(id); }

    @PostMapping("/{id}/accept")
    public MerchantOrderDTO accept(@PathVariable Long id) { return orderService.accept(id); }

    @PostMapping("/{id}/drop")
    public MerchantOrderDTO drop(@PathVariable Long id) { return orderService.drop(id); }

    @PostMapping("/{id}/payment")
    public MerchantOrderDTO payment(@PathVariable Long id, @Valid @RequestBody SubmitPaymentRequest request) {
        return orderService.submitPayment(id, request);
    }

    @PostMapping("/{id}/confirm-payment")
    public MerchantOrderDTO confirmPayment(@PathVariable Long id) { return orderService.confirmPayment(id); }

    @PostMapping("/{id}/not-received")
    public MerchantOrderDTO notReceived(@PathVariable Long id) { return orderService.notReceived(id); }

    /** Merchant: the delivery fee was handed to the rider in cash. */
    @PostMapping("/{id}/rider-fee-paid")
    public MerchantOrderDTO riderFeePaid(@PathVariable Long id) { return orderService.riderFeePaid(id); }

    /** Rider: the store did not hand the delivery fee over. */
    @PostMapping("/{id}/rider-fee-report")
    public MerchantOrderDTO riderFeeReport(@PathVariable Long id) { return orderService.riderFeeReport(id); }

    @PostMapping("/{id}/replace-rider")
    public MerchantOrderDTO replaceRider(@PathVariable Long id) { return orderService.replaceRider(id); }

    @PostMapping("/{id}/ready")
    public MerchantOrderDTO ready(@PathVariable Long id) { return orderService.ready(id); }

    /** Older apps only: pickup and delivery now go through /arrival-codes. */
    @PostMapping("/{id}/picked-up")
    public MerchantOrderDTO pickedUp(@PathVariable Long id) { throw ArrivalCodeService.codeRequired(); }

    @PostMapping("/{id}/delivered")
    public MerchantOrderDTO delivered(@PathVariable Long id) { throw ArrivalCodeService.codeRequired(); }

    @PostMapping("/{id}/confirm-delivered")
    public MerchantOrderDTO confirmDelivered(@PathVariable Long id) { return orderService.confirmDelivered(id); }

    @PostMapping("/{id}/not-delivered")
    public MerchantOrderDTO notDelivered(@PathVariable Long id) { return orderService.reportNotDelivered(id); }

    /** Rider or store: the other person is not there. Goes to the admin queue. */
    @PostMapping("/{id}/not-there")
    public MerchantOrderDTO notThere(@PathVariable Long id, @Valid @RequestBody(required = false) NotThereRequest request) {
        return orderService.reportNotThere(id, request == null ? null : request.photoUrl());
    }

    /** Rider: what the items looked like when the store handed them over. */
    @PostMapping("/{id}/pickup-photo")
    public MerchantOrderDTO pickupPhoto(@PathVariable Long id, @Valid @RequestBody com.wegotcha.backend.dto.PickupPhotoRequest request) {
        return orderService.pickupPhoto(id, request.photoUrl());
    }

    /** Rider: at the client's pin and nobody answers. */
    @PostMapping("/{id}/wait")
    public MerchantOrderDTO startWait(@PathVariable Long id) { return orderService.startWait(id); }

    /** Rider: waited long enough, now bringing the order back. */
    @PostMapping("/{id}/return")
    public MerchantOrderDTO startReturn(@PathVariable Long id) { return orderService.startReturn(id); }

    /** Store: the items are back. */
    @PostMapping("/{id}/returned")
    public MerchantOrderDTO returned(@PathVariable Long id) { return orderService.returned(id); }

    @PostMapping("/{id}/store-cancel")
    public MerchantOrderDTO storeCancel(@PathVariable Long id, @Valid @RequestBody DeclineMerchantOrderRequest request) {
        return orderService.cancelByStore(id, request.getReason());
    }

    @PostMapping("/{id}/admin-cancel")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public MerchantOrderDTO adminCancel(@PathVariable Long id, @Valid @RequestBody DeclineMerchantOrderRequest request) {
        return orderService.cancelByAdmin(id, request.getReason());
    }

    /** Admin only: ends an order someone reported. */
    @PostMapping("/{id}/close-undelivered")
    public MerchantOrderDTO closeUndelivered(@PathVariable Long id) { return orderService.closeUndelivered(id); }
}
