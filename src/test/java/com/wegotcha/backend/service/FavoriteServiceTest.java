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
    @Autowired com.wegotcha.backend.repository.JobPostRepository jobs;
    @Autowired com.wegotcha.backend.repository.MerchantRepository merchants;
    @Autowired com.wegotcha.backend.repository.ServiceProviderRepository providers;
    @Autowired com.wegotcha.backend.repository.PropertyRepository properties;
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
        favorites.save(me, SavedKind.MERCHANT, store.getId());
        favorites.save(me, SavedKind.MERCHANT, store.getId());
        favorites.save(me, SavedKind.PROPERTY, inn.getId());
        favorites.save(me, SavedKind.SERVICE, cleaner.getId());
        assertEquals(List.of("Cleaner", "Inn", "Store"), names());
        assertTrue(favorites.list(owner).isEmpty());
        favorites.remove(me, SavedKind.PROPERTY, inn.getId());
        assertEquals(List.of("Cleaner", "Store"), names());
    }

    @Test
    void aClosedDownOrBlockedPlaceIsHiddenAndCannotBeSaved() {
        favorites.save(me, SavedKind.MERCHANT, store.getId());
        store.setIsActive(false);
        assertEquals(List.of(), names());
        assertThrows(ResponseStatusException.class, () -> favorites.save(me, SavedKind.MERCHANT, store.getId()));
        store.setIsActive(true);
        assertEquals(List.of("Store"), names());
        blocks.block(owner, me.getId());
        assertEquals(List.of(), names());
    }

    private JobPost gig(String title, GigVisibility visibility, Double lat) {
        return save(JobPost.builder().poster(owner).title(title).description("d").category(JobCategory.values()[0])
            .compensationType(CompensationType.values()[0]).amount(100.0).barangay("b").city("c").landmark("l").status(JobStatus.OPEN)
            .timing(JobTiming.FLEXIBLE).visibility(visibility).locationLat(lat).locationLng(lat == null ? null : 120.565).build());
    }

    @Test
    void aSavedGigStaysInTheListAfterItIsTakenButCannotBeSavedAnymore() {
        JobPost gig = gig("Gig", GigVisibility.PUBLIC, null);
        favorites.save(me, SavedKind.GIG, gig.getId());
        assertTrue(favorites.list(me).get(0).open());
        gig.setStatus(JobStatus.IN_PROGRESS);
        assertEquals(List.of("Gig"), names());
        assertFalse(favorites.list(me).get(0).open());
        assertThrows(ResponseStatusException.class, () -> favorites.save(me, SavedKind.GIG, gig.getId()));
        gig.setStatus(JobStatus.OPEN);
        gig.setTiming(JobTiming.SCHEDULED);
        gig.setScheduledAt(com.wegotcha.backend.common.ManilaTime.now().minusHours(1));
        assertFalse(favorites.list(me).get(0).open());
    }

    @Test
    void aDirectBookingCannotBeSaved() {
        JobPost direct = gig("Private", GigVisibility.DIRECT, null);
        assertThrows(ResponseStatusException.class, () -> favorites.save(me, SavedKind.GIG, direct.getId()));
    }

    @Test
    void savesAGigsterUntilOneBlocksTheOther() {
        favorites.save(me, SavedKind.GIGSTER, owner.getId());
        assertEquals(List.of("Owner T"), names());
        blocks.block(owner, me.getId());
        assertEquals(List.of(), names());
    }

    @Test
    void savedOnlySearchFindsJustMySavedItemsHoweverFar() {
        JobPost far = gig("Far", GigVisibility.PUBLIC, 10.3);
        gig("Near", GigVisibility.PUBLIC, 15.28);
        save(ServicePackage.builder().provider(cleaner).name("On").rate(100.0).build());
        favorites.save(me, SavedKind.GIG, far.getId());
        favorites.save(me, SavedKind.MERCHANT, store.getId());
        favorites.save(me, SavedKind.SERVICE, cleaner.getId());
        favorites.save(me, SavedKind.PROPERTY, inn.getId());
        em.flush();
        var page = org.springframework.data.domain.PageRequest.of(0, 50);
        for (User viewer : new User[]{me, owner, null}) {
            Long by = FavoriteService.savedBy(true, viewer);
            boolean mine = viewer == me;
            assertEquals(mine ? List.of("Far") : List.of(), jobs.searchOpenJobs("", null, "", "", null, null, null, null, com.wegotcha.backend.common.ManilaTime.now(),
                viewer == null ? null : viewer.getId(), null, false, 15.28, 120.565, 1, 0.01, by, page).map(JobPost::getTitle).getContent());
            assertEquals(mine ? List.of("Store") : List.of(), merchants.search("", List.of(MerchantCategory.values()), false, "", "", null, List.of(-1L), by, page).map(Merchant::getName).getContent());
            assertEquals(mine ? List.of("Cleaner") : List.of(), providers.search("", null, "", "", null, List.of(-1L), by, page).map(ServiceProvider::getName).getContent());
            assertEquals(mine ? List.of("Inn") : List.of(), properties.search("", null, "", "", List.of(-1L), by, page).map(Property::getName).getContent());
        }
        assertNull(FavoriteService.savedBy(false, me));
    }

    @Test
    void olderAppsAreNotSentGigsAndGigsters() {
        favorites.save(me, SavedKind.GIGSTER, owner.getId());
        favorites.save(me, SavedKind.MERCHANT, store.getId());
        em.flush();
        var currentUser = org.mockito.Mockito.mock(com.wegotcha.backend.common.CurrentUser.class);
        org.mockito.Mockito.when(currentUser.requireNonAdmin()).thenReturn(me);
        var controller = new com.wegotcha.backend.controller.FavoriteController(favorites, currentUser);
        assertEquals(List.of("Store"), controller.list(false).stream().map(FavoriteDTO::name).toList());
        assertEquals(2, controller.list(true).size());
    }
}
