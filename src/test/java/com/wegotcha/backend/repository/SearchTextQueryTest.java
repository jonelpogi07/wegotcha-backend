package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** What people type is searched as it is: "_" and "%" are letters like any other. Real database, rolled back. */
@SpringBootTest
@Transactional
class SearchTextQueryTest {
    private static final Pageable PAGE = PageRequest.of(0, 50);
    @Autowired UserRepository users;
    @Autowired PropertyRepository properties;
    @Autowired MerchantRepository merchants;
    @Autowired ServiceProviderRepository providers;
    @Autowired JobPostRepository jobs;
    @Autowired StayBookingRepository stays;

    private final String tag = "Zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);

    private User user(String first, String last) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(first).lastName(last).gigCoins(0).build());
    }

    private Property property(User owner, String name) {
        return properties.saveAndFlush(Property.builder().owner(owner).name(name).type(PropertyType.HOTEL)
            .barangay(tag + "brgy").city(tag + "city").isVerified(true).isActive(true).build());
    }

    private List<String> stayNames(String q) {
        return properties.search(q, null, "", "", List.of(-1L), null, PAGE).map(Property::getName).getContent();
    }

    @Test
    void underscoreAndPercentAreOrdinaryLetters() {
        User owner = user("Ana", tag);
        property(owner, tag + "_inn");
        property(owner, tag + " inn");
        assertEquals(List.of(tag + "_inn"), stayNames(tag + "_"));
        assertEquals(List.of(), stayNames(tag + "%"));
        assertEquals(2, stayNames(tag.toLowerCase()).size()); // capital letters never matter
    }

    @Test
    void staysAreFoundByPlace() {
        property(user("Ana", "Reyes"), "Beach house");
        assertEquals(List.of("Beach house"), stayNames(tag + "city"));
        assertEquals(List.of("Beach house"), stayNames(tag + "brgy"));
    }

    @Test
    void adminFindsAPersonByFullName() {
        User u = user("Ana" + tag, "Reyes");
        property(u, "Beach house");
        String full = "ana" + tag + " reyes";
        assertEquals(1, properties.adminSearch(full, null, null, PAGE).getTotalElements());
        assertEquals(1, users.searchAllForAdmin(full, false, Role.USER, false, true, "ALL", false, false, false, java.time.LocalDateTime.now(), false, java.time.LocalDateTime.now(), false, "", false, "", false, PAGE).getTotalElements());
    }

    /** A percent sign used to list everything on each of these. */
    @Test
    void percentNeverListsEverything() {
        property(user("Ana", "Reyes"), "Beach house");
        List<Function<String, Page<?>>> searches = List.of(
            q -> properties.adminSearch(q, null, null, PAGE),
            q -> merchants.adminSearch(q, null, null, PAGE),
            q -> providers.adminSearch(q, null, null, PAGE),
            q -> stays.adminSearch(null, null, null, null, q, PAGE));
        for (var search : searches) assertEquals(0, search.apply("%_%").getTotalElements());
        assertTrue(properties.adminSearch("", null, null, PAGE).getTotalElements() > 0);
    }
}
