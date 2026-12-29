package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.MerchantProductRepository;
import com.wegotcha.backend.service.AdminAuditService;
import com.wegotcha.backend.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminProductControllerTest {
    private static final LocalDateTime OLD = LocalDateTime.of(2026, 1, 1, 8, 0);
    private final MerchantProductRepository products = mock(MerchantProductRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final AdminAuditService audit = mock(AdminAuditService.class);
    private final AdminProductController controller = new AdminProductController(products, notifications, audit);

    private final User owner = User.builder().id(5L).build();
    private final MerchantProduct pandesal = MerchantProduct.builder().id(7L).name("Pandesal").price(5.0).updatedAt(OLD)
        .merchant(Merchant.builder().id(1L).name("Anupul Bakery").owner(owner).build()).build();

    @BeforeEach
    void saved() {
        when(products.findById(7L)).thenReturn(Optional.of(pandesal));
        when(products.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void markingOutTellsTheStoreAndIsRecorded() {
        var dto = controller.setStock(7L, Map.of("inStock", false));
        assertFalse(dto.inStock());
        assertEquals("Anupul Bakery", dto.merchantName());
        assertTrue(dto.updatedAt().isAfter(OLD));
        verify(notifications).notify(eq(owner), isNull(), eq(NotificationType.ORDER), eq("Item marked out of stock"),
            eq("Pandesal was marked out of stock by wegotcha. You can switch it back on in your store."),
            eq("/merchant-dashboard?tab=products"), startsWith("product-stock:7:"));
        verify(audit).record("PRODUCT_STOCK", "MERCHANT_PRODUCT", 7L, "inStock=false");
    }

    @Test
    void markingItBackInTellsNobody() {
        pandesal.setInStock(false);
        assertTrue(controller.setStock(7L, Map.of("inStock", true)).inStock());
        verifyNoInteractions(notifications);
        verify(audit).record("PRODUCT_STOCK", "MERCHANT_PRODUCT", 7L, "inStock=true");
    }

    @Test
    void theSameValueAgainDoesNothing() {
        controller.setStock(7L, Map.of("inStock", true));
        assertEquals(OLD, pandesal.getUpdatedAt());
        verifyNoInteractions(notifications, audit);
    }

    @Test
    void aMissingValueIs400() {
        for (Map<String, Boolean> body : java.util.Arrays.<Map<String, Boolean>>asList(null, Map.of())) {
            var e = assertThrows(ResponseStatusException.class, () -> controller.setStock(7L, body));
            assertEquals(400, e.getStatusCode().value());
        }
    }

    @Test
    void removingTellsTheStoreAndIsRecorded() {
        controller.remove(7L);
        verify(products).delete(pandesal);
        String body = "Pandesal was removed from your store by wegotcha because it breaks the rules.";
        verify(notifications).notify(eq(owner), isNull(), eq(NotificationType.ORDER), eq("Item removed"), eq(body),
            eq("/merchant-dashboard?tab=products"), eq("product-removed:7"));
        assertNotEquals(body, com.wegotcha.backend.service.NotificationTl.tl(body));
        verify(audit).record("PRODUCT_REMOVED", "MERCHANT_PRODUCT", 7L, "store=1 name=Pandesal");
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> controller.remove(99L)).getStatusCode().value());
    }

    @Test
    void anUnknownProductIs404() {
        var e = assertThrows(ResponseStatusException.class, () -> controller.setStock(99L, Map.of("inStock", false)));
        assertEquals(404, e.getStatusCode().value());
    }
}
