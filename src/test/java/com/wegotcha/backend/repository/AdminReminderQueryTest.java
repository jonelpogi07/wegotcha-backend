package com.wegotcha.backend.repository;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.controller.AdminProductController;
import com.wegotcha.backend.domain.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Old report counts and removing one product, against a real database. Everything is rolled back. */
@SpringBootTest
@Transactional
class AdminReminderQueryTest {
    @Autowired ReportRepository reports;
    @Autowired UserRepository users;
    @Autowired MerchantRepository stores;
    @Autowired MerchantProductRepository products;
    @Autowired NotificationRepository notifications;
    @Autowired AdminProductController controller;
    @Autowired EntityManager em;

    private User user() {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName("A").lastName("B").gigCoins(0).build());
    }

    @Test
    void onlyOldReportsNobodyDecidedCount() {
        LocalDateTime now = ManilaTime.now();
        long before = reports.countWaitingSince(now.minusDays(3));
        User from = user(), about = user();
        for (ReportStatus status : new ReportStatus[]{ReportStatus.PENDING, ReportStatus.RESOLVED}) {
            for (int days : new int[]{1, 4}) {
                reports.saveAndFlush(Report.builder().reporter(from).targetUser(about).type(ReportType.USER_REPORT).reason("SCAM")
                    .status(status).reportedAt(now.minusDays(days)).build());
            }
        }
        assertEquals(before + 1, reports.countWaitingSince(now.minusDays(3)));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void removingOneProductKeepsTheStoreAndItsOtherProducts() {
        User owner = user();
        Merchant store = stores.save(Merchant.builder().owner(owner).name("Ana Store").barangay("B").city("C").lat(15.0).lng(120.0).build());
        Long bad = products.save(MerchantProduct.builder().merchant(store).name("Fireworks").price(20.0).build()).getId();
        Long good = products.save(MerchantProduct.builder().merchant(store).name("Rice").price(20.0).build()).getId();
        em.flush();
        em.clear();
        controller.remove(bad);
        em.flush();
        em.clear();
        assertFalse(products.existsById(bad));
        assertTrue(products.existsById(good));
        assertTrue(stores.existsById(store.getId()));
        assertTrue(notifications.existsByUserIdAndEventKey(owner.getId(), "product-removed:" + bad));
    }
}
