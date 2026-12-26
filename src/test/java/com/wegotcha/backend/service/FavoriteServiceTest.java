package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.FavoriteDTO;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Runs against a real database. Everything is rolled back. */
@SpringBootTest
@Transactional
class FavoriteServiceTest {
    @Autowired EntityManager em;
    @Autowired FavoriteService favorites;
    @Autowired BlockService blocks;
    private User owner, me;
    private Merchant store;
    private Property inn;
    private ServiceProvider cleaner;

    private <T> T save(T o) { em.persist(o); return o; }

    private User user(String first) {
        return save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(first).lastName("T").role(Role.USER).gigCoins(0).build());
    }

    @BeforeEach
    void setUp() {
        owner = user("Owner");
        me = user("Me");
        store = save(Merchant.builder().owner(owner).name("Store").barangay("B").city("C").isVerified(true).isActive(true).isOpen(true).build());
        inn = save(Property.builder().owner(owner).name("Inn").type(PropertyType.values()[0]).barangay("B").city("C").isVerified(true).isActive(true).build());
        cleaner = save(ServiceProvider.builder().owner(owner).name("Cleaner").category(ServiceCategory.values()[0]).barangay("B").city("C").isVerified(true).isActive(true).build());
        em.flush();
    }

    private List<String> names() {
        em.flush();
        return favorites.list(me).stream().map(FavoriteDTO::name).toList();
    }

    @Test
    void savesEachKindOnceNewestFirstAndRemoves() {
        favorites.save(me, BusinessKind.MERCHANT, store.getId());
        favorites.save(me, BusinessKind.MERCHANT, store.getId());
        favorites.save(me, BusinessKind.PROPERTY, inn.getId());
        favorites.save(me, BusinessKind.SERVICE, cleaner.getId());
        assertEquals(List.of("Cleaner", "Inn", "Store"), names());
        assertTrue(favorites.list(owner).isEmpty());
        favorites.remove(me, BusinessKind.PROPERTY, inn.getId());
        assertEquals(List.of("Cleaner", "Store"), names());
    }

    @Test
    void aClosedDownOrBlockedPlaceIsHiddenAndCannotBeSaved() {
        favorites.save(me, BusinessKind.MERCHANT, store.getId());
        store.setIsActive(false);
        assertEquals(List.of(), names());
        assertThrows(ResponseStatusException.class, () -> favorites.save(me, BusinessKind.MERCHANT, store.getId()));
        store.setIsActive(true);
        assertEquals(List.of("Store"), names());
        blocks.block(owner, me.getId());
        assertEquals(List.of(), names());
    }
}
