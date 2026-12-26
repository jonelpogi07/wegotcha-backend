package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.BusinessKind;
import com.wegotcha.backend.service.BusinessStaffService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Staff of a store, service or property. Every rule is in the service. */
@RestController
@RequestMapping("/api/v1/staff")
@RequiredArgsConstructor
public class BusinessStaffController {
    private final BusinessStaffService staff;

    @GetMapping("/mine")
    public List<BusinessStaffService.Workplace> mine() { return staff.mine(); }

    @PostMapping("/{staffId}/accept")
    public void accept(@PathVariable Long staffId) { staff.accept(staffId); }

    @DeleteMapping("/{staffId}")
    public void remove(@PathVariable Long staffId) { staff.remove(staffId); }

    @PutMapping("/{staffId}/payments")
    public BusinessStaffService.StaffRow payments(@PathVariable Long staffId, @RequestBody Map<String, Boolean> body) {
        return staff.allowPayments(staffId, Boolean.TRUE.equals(body.get("allowed")));
    }

    @GetMapping("/{kind}/{businessId}")
    public List<BusinessStaffService.StaffRow> list(@PathVariable BusinessKind kind, @PathVariable Long businessId) {
        return staff.list(kind, businessId);
    }

    @PostMapping("/{kind}/{businessId}")
    public BusinessStaffService.StaffRow add(@PathVariable BusinessKind kind, @PathVariable Long businessId, @RequestBody Map<String, String> body) {
        return staff.add(kind, businessId, body.get("email"));
    }

    @GetMapping("/{kind}/{businessId}/actions")
    public List<BusinessStaffService.ActionRow> actions(@PathVariable BusinessKind kind, @PathVariable Long businessId) {
        return staff.actions(kind, businessId);
    }

    @PutMapping("/stores/{merchantId}/open")
    public void open(@PathVariable Long merchantId, @RequestBody Map<String, Boolean> body) {
        staff.setOpen(merchantId, Boolean.TRUE.equals(body.get("open")));
    }
}
