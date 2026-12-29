package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.MerchantProduct;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.dto.AdminProductDTO;
import com.wegotcha.backend.repository.MerchantProductRepository;
import com.wegotcha.backend.service.AdminAuditService;
import com.wegotcha.backend.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/** Every store's products in one list. The admin can switch stock or remove an item; the store keeps its own names and prices. */
@RestController
@RequestMapping("/api/v1/admin/products")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminProductController {
    private final MerchantProductRepository products;
    private final NotificationService notifications;
    private final AdminAuditService audit;

    @GetMapping
    @Transactional(readOnly = true)
    public Page<AdminProductDTO> list(@RequestParam(required = false) String q,
                                      @RequestParam(required = false) Boolean inStock,
                                      @RequestParam(required = false) Long merchantId,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        return products.adminSearch(q, inStock, merchantId, PageRequest.of(page, Math.min(size, 100)))
            .map(AdminProductDTO::of);
    }

    @GetMapping("/counts")
    public Map<String, Long> counts() {
        return Map.of("inStock", products.countByInStock(true), "outOfStock", products.countByInStock(false));
    }

    @PutMapping("/{id}/stock")
    @Transactional
    public AdminProductDTO setStock(@PathVariable Long id, @RequestBody(required = false) Map<String, Boolean> body) {
        Boolean inStock = body == null ? null : body.get("inStock");
        if (inStock == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "inStock is required");
        MerchantProduct p = products.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This product no longer exists"));
        if (inStock.equals(p.getInStock())) return AdminProductDTO.of(p);
        p.setInStock(inStock);
        p.setUpdatedAt(ManilaTime.now());
        audit.record("PRODUCT_STOCK", "MERCHANT_PRODUCT", id, "inStock=" + inStock);
        if (!inStock) {
            notifications.notify(p.getMerchant().getOwner(), null, NotificationType.ORDER, "Item marked out of stock",
                p.getName() + " was marked out of stock by wegotcha. You can switch it back on in your store.",
                "/merchant-dashboard?tab=products", "product-stock:" + id + ":" + p.getUpdatedAt());
        }
        return AdminProductDTO.of(products.save(p));
    }

    /** For an item that breaks the rules. Old orders keep their own copy of the name and price. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void remove(@PathVariable Long id) {
        MerchantProduct p = products.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This product no longer exists"));
        audit.record("PRODUCT_REMOVED", "MERCHANT_PRODUCT", id, "store=" + p.getMerchant().getId() + " name=" + p.getName());
        notifications.notify(p.getMerchant().getOwner(), null, NotificationType.ORDER, "Item removed",
            p.getName() + " was removed from your store by wegotcha because it breaks the rules.",
            "/merchant-dashboard?tab=products", "product-removed:" + id);
        products.delete(p);
    }
}
