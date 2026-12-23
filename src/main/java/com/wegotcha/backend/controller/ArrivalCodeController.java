package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.ArrivalCode;
import com.wegotcha.backend.service.ArrivalCodeService;
import com.wegotcha.backend.service.MerchantOrderService;
import com.wegotcha.backend.service.StayLifecycleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Not transactional on purpose: a wrong PIN must be saved even though the request fails. */
@RestController
@RequestMapping("/api/v1/arrival-codes")
@RequiredArgsConstructor
public class ArrivalCodeController {
    private final ArrivalCodeService codes;
    private final MerchantOrderService orders;
    private final StayLifecycleService stays;
    private final CurrentUser currentUser;

    @GetMapping("/{kind}/{id}")
    public Map<String, String> show(@PathVariable ArrivalCode.Kind kind, @PathVariable Long id) {
        return Map.of("pin", codes.show(kind, id));
    }

    @PostMapping("/{kind}/{id}")
    public void enter(@PathVariable ArrivalCode.Kind kind, @PathVariable Long id, @RequestBody Map<String, String> body) {
        codes.check(kind, id, body.get("pin"));
        switch (kind) {
            case GIG -> codes.arrive(id);
            case PICKUP -> orders.pickedUp(id);
            case DELIVERY -> orders.delivered(id);
            case STAY -> stays.checkIn(currentUser.requireNonAdmin(), id);
        }
    }
}
