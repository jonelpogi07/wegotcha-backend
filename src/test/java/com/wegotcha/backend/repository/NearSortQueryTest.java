package com.wegotcha.backend.repository;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.NearSort;
import com.wegotcha.backend.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Places near home come first, even on a one-row page. Real database, rolled back. */
@SpringBootTest
@Transactional
class NearSortQueryTest {
    private static final double BAMBAN = 15.2750, CEBU = 10.3157;
    private static final Sort BY_NAME = Sort.by(Sort.Order.asc("name"));
    @Autowired UserRepository users;
    @Autowired PropertyRepository properties;
    @Autowired MerchantRepository merchants;
    @Autowired ServiceProviderRepository providers;
    @Autowired ServicePackageRepository packages;
    @Autowired JobPostRepository jobs;

    private final String tag = "Zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    private final User viewer = User.builder().homeLat(BAMBAN).homeLng(120.565).build();

    private User owner() {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName("Ana").lastName("Cruz").gigCoins(0).build());
    }

    private void store(String name, Double lat, Double lng) {
        merchants.saveAndFlush(Merchant.builder().owner(owner()).name(tag + name).categories(new java.util.LinkedHashSet<>(Set.of(MerchantCategory.FOOD)))
            .barangay("b").city("c").lat(lat).lng(lng).isVerified(true).isActive(true).build());
    }

    private List<String> stores(User who, int size) {
        Pageable page = PageRequest.of(0, size, NearSort.byHome(who, "m.lat", "m.lng", BY_NAME));
        return merchants.search(tag, List.of(MerchantCategory.values()), false, "", "", null, List.of(-1L), null, page).map(m -> m.getName().substring(tag.length())).getContent();
    }

    @Test
    void theShopNextDoorIsOnTheFirstPageWhateverItsName() {
        store("A Cebu", CEBU, 123.8854);
        store("B no pin", null, null);
        store("Y Mabalacat", 15.2217, 120.5736);
        store("Z next door", 15.2755, 120.5652);
        assertEquals(List.of("Z next door"), stores(viewer, 1));
        assertEquals(List.of("Z next door", "Y Mabalacat", "A Cebu", "B no pin"), stores(viewer, 10));
        assertEquals(List.of("A Cebu", "B no pin", "Y Mabalacat", "Z next door"), stores(null, 10));
    }

    @Test
    void staysAndServicesSortTheSameWay() {
        for (double lat : new double[]{CEBU, BAMBAN}) {
            String name = tag + (lat == CEBU ? " A far" : " B near");
            properties.saveAndFlush(Property.builder().owner(owner()).name(name).type(PropertyType.HOTEL).barangay("b").city("c")
                .lat(lat).lng(120.565).isVerified(true).isActive(true).build());
            ServiceProvider p = providers.saveAndFlush(ServiceProvider.builder().owner(owner()).name(name).category(ServiceCategory.values()[0])
                .barangay("b").city("c").lat(lat).lng(120.565).startingRate(100.0).isVerified(true).isActive(true).build());
            packages.saveAndFlush(ServicePackage.builder().provider(p).name("On").rate(100.0).build());
        }
        assertEquals(List.of(tag + " B near", tag + " A far"), properties.search(tag, null, "", "", List.of(-1L), null,
            PageRequest.of(0, 10, NearSort.byHome(viewer, "p.lat", "p.lng", BY_NAME))).map(Property::getName).getContent());
        assertEquals(List.of(tag + " B near", tag + " A far"), providers.search(tag, null, "", "", null, List.of(-1L), null,
            PageRequest.of(0, 10, NearSort.byHome(viewer, NearSort.privatePin("p.lat"), NearSort.privatePin("p.lng"), BY_NAME)))
            .map(ServiceProvider::getName).getContent());
    }

    private void gig(User poster, String title, JobTiming timing, Double lat) {
        jobs.saveAndFlush(JobPost.builder().poster(poster).title(tag + title).description("d").category(JobCategory.values()[0])
            .compensationType(CompensationType.values()[0]).amount(100.0).barangay("b").city("c").landmark("l").status(JobStatus.OPEN)
            .timing(timing).locationLat(lat).locationLng(lat == null ? null : 120.565).build());
    }

    private List<String> gigs(double nearSq, int size) {
        return jobs.searchOpenJobs(tag, null, "", "", null, null, null, null, ManilaTime.now(), null, null, false,
            BAMBAN, 120.565, NearSort.lngScale(BAMBAN), nearSq, null, PageRequest.of(0, size)).map(j -> j.getTitle().substring(tag.length())).getContent();
    }

    @Test
    void gigsNearHomeKeepUrgentFirstThenTheRestByDistance() {
        User poster = owner();
        gig(poster, "far urgent", JobTiming.URGENT, CEBU);
        gig(poster, "Manila urgent", JobTiming.URGENT, 14.6);
        gig(poster, "no place urgent", JobTiming.URGENT, null);
        gig(poster, "2 km flexible", JobTiming.FLEXIBLE, 15.293);
        gig(poster, "8 km urgent", JobTiming.URGENT, 15.347);
        assertEquals(List.of("8 km urgent", "2 km flexible", "Manila urgent", "far urgent", "no place urgent"), gigs(NearSort.squaredDegrees(NearSort.LOCAL_KM), 10));
        assertEquals(List.of("8 km urgent"), gigs(NearSort.squaredDegrees(NearSort.LOCAL_KM), 1));
        assertEquals("2 km flexible", gigs(-1, 10).get(0)); // Nearest first
        assertEquals("2 km flexible", gigs(JobPostRepository.ANYWHERE, 10).get(4)); // no home pin: only the usual order
    }
}
