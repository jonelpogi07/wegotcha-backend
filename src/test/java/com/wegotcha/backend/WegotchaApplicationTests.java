package com.wegotcha.backend;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class WegotchaApplicationTests {

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private com.wegotcha.backend.repository.JobPostRepository jobPostRepository;

	@Test
	void contextLoads() {
	}

	@Test
	void adminGigCoinFilterReturnsOnlyPositiveBalancesInDescendingOrder() {
		Page<User> holders = userRepository.searchAllForAdmin(
			"",
			false,
			Role.USER,
			false,
			true,
			"ALL",
			true,
			false,
			false,
			ManilaTime.now(),
			false,
			ManilaTime.now(),
			false,
			"000000.000000",
			false,
			"000000.000000",
			false,
			PageRequest.of(0, 100, Sort.by(Sort.Order.desc("gigCoins")))
		);

		assertEquals(userRepository.countByGigCoinsGreaterThan(0), holders.getTotalElements());
		assertTrue(holders.getContent().stream().allMatch(user -> user.getGigCoins() != null && user.getGigCoins() > 0));
		for (int index = 1; index < holders.getContent().size(); index++) {
			assertTrue(holders.getContent().get(index - 1).getGigCoins() >= holders.getContent().get(index).getGigCoins());
		}

		Page<User> zeroBalanceUsers = userRepository.searchAllForAdmin(
			"",
			false,
			Role.USER,
			false,
			true,
			"ALL",
			false,
			true,
			false,
			ManilaTime.now(),
			false,
			ManilaTime.now(),
			false,
			"000000.000000",
			false,
			"000000.000000",
			false,
			PageRequest.of(0, 100)
		);

		assertEquals(userRepository.countUsersWithZeroGigCoins(), zeroBalanceUsers.getTotalElements());
		assertTrue(zeroBalanceUsers.getContent().stream().allMatch(user -> user.getGigCoins() == null || user.getGigCoins() == 0));
	}

	@Test
	@Transactional
	void nearbyGigsterSearchSupportsAnyAndSpecificLocations() {
		String suffix = UUID.randomUUID().toString();
		User anupulGigster = userRepository.save(User.builder()
			.email("nearby-anupul-" + suffix + "@test.invalid")
			.password("test")
			.firstName("Anupul")
			.lastName("Gigster")
			.barangay("Anupul")
			.city("Bamban, Tarlac")
			.build());
		User sanNicolasGigster = userRepository.save(User.builder()
			.email("nearby-san-nicolas-" + suffix + "@test.invalid")
			.password("test")
			.firstName("San Nicolas")
			.lastName("Gigster")
			.barangay("San Nicolas")
			.city("Bamban, Tarlac")
			.build());

		var allLocations = userRepository.findNearbyByBarangayAndCity("", "", -1L, true);
		var anupulOnly = userRepository.findNearbyByBarangayAndCity("Anupul", "Bamban, Tarlac", -1L, false);

		assertTrue(allLocations.stream().anyMatch(user -> user.getId().equals(anupulGigster.getId())));
		assertTrue(allLocations.stream().anyMatch(user -> user.getId().equals(sanNicolasGigster.getId())));
		assertTrue(anupulOnly.stream().anyMatch(user -> user.getId().equals(anupulGigster.getId())));
		assertTrue(anupulOnly.stream().noneMatch(user -> user.getId().equals(sanNicolasGigster.getId())));

		// Deleted and turned-off accounts cannot be hired.
		anupulGigster.setEnabled(false);
		userRepository.saveAndFlush(anupulGigster);
		assertTrue(userRepository.findNearbyByBarangayAndCity("", "", -1L, true).stream().noneMatch(user -> user.getId().equals(anupulGigster.getId())));
		assertTrue(userRepository.findNearbyByBarangayAndCity("Anupul", "Bamban, Tarlac", -1L, false).stream().noneMatch(user -> user.getId().equals(anupulGigster.getId())));
	}

	@Test
	@Transactional
	void openGigSearchHidesOnlyPastDueScheduledGigs() {
		String suffix = UUID.randomUUID().toString();
		User poster = userRepository.save(User.builder()
			.email("past-due-" + suffix + "@test.invalid").password("test")
			.firstName("Past").lastName("Due").role(Role.USER).build());
		LocalDateTime now = ManilaTime.now();
		var noTiming = jobPostRepository.save(gig(poster, suffix + " no timing", null, now.minusDays(1)));
		var pastScheduled = jobPostRepository.save(gig(poster, suffix + " past", com.wegotcha.backend.domain.JobTiming.SCHEDULED, now.minusMinutes(1)));
		var futureScheduled = jobPostRepository.save(gig(poster, suffix + " future", com.wegotcha.backend.domain.JobTiming.SCHEDULED, now.plusDays(1)));

		var ids = jobPostRepository.searchOpenJobs(suffix, null, "", "", null, null, null, null, now, null, null, false, 0, 0, 1, com.wegotcha.backend.repository.JobPostRepository.ANYWHERE, null,
				PageRequest.of(0, 20)).map(com.wegotcha.backend.domain.JobPost::getId).getContent();

		assertTrue(ids.contains(noTiming.getId()), "a gig with no timing is not past due");
		assertTrue(ids.contains(futureScheduled.getId()));
		assertTrue(!ids.contains(pastScheduled.getId()), "a scheduled gig whose time passed is hidden");
	}

	@Autowired com.wegotcha.backend.repository.ServiceProviderRepository providers;
	@Autowired com.wegotcha.backend.repository.ServicePackageRepository packages;
	@Autowired com.wegotcha.backend.repository.ApplicationRepository applications;

	private User person(String suffix) {
		return userRepository.save(User.builder().email("fresh-" + UUID.randomUUID() + suffix + "@test.invalid").password("test")
			.firstName("Fresh").lastName("Gig").role(Role.USER).build());
	}

	@Test
	void feedShowsUrgentThenDatedThenFlexible() {
		String s = UUID.randomUUID().toString();
		User poster = person(s);
		LocalDateTime now = ManilaTime.now();
		var urgent = gig(poster, s + " urgent", com.wegotcha.backend.domain.JobTiming.URGENT, null);
		urgent.setCreatedAt(now.minusHours(9));
		urgent = jobPostRepository.save(urgent);
		var urgentNew = jobPostRepository.save(gig(poster, s + " urgent new", com.wegotcha.backend.domain.JobTiming.URGENT, null));
		var dated = jobPostRepository.save(gig(poster, s + " dated", com.wegotcha.backend.domain.JobTiming.SCHEDULED, now.plusDays(1)));
		var flexible = jobPostRepository.save(gig(poster, s + " flexible", com.wegotcha.backend.domain.JobTiming.FLEXIBLE, null));

		var ids = jobPostRepository.searchOpenJobs(s, null, "", "", null, null, null, null, now, null, null, false, 0, 0, 1, com.wegotcha.backend.repository.JobPostRepository.ANYWHERE, null,
				PageRequest.of(0, 20)).map(com.wegotcha.backend.domain.JobPost::getId).getContent();

		org.junit.jupiter.api.Assertions.assertEquals(List.of(urgentNew.getId(), urgent.getId(), dated.getId(), flexible.getId()), ids);
	}

	@Test
	void theOpenListLeavesOutTheViewersOwnGigs() {
		String s = UUID.randomUUID().toString();
		User me = person(s), other = person(s);
		var mine = jobPostRepository.save(gig(me, s + " mine", null, null));
		var theirs = jobPostRepository.save(gig(other, s + " theirs", null, null));
		java.util.function.Function<Long, org.springframework.data.domain.Page<com.wegotcha.backend.domain.JobPost>> feed = viewer ->
			jobPostRepository.searchOpenJobs(s, null, "", "", null, null, null, null, ManilaTime.now(), viewer, null, false, 0, 0, 1, com.wegotcha.backend.repository.JobPostRepository.ANYWHERE, null, PageRequest.of(0, 1));

		org.junit.jupiter.api.Assertions.assertEquals(2, feed.apply(null).getTotalElements(), "logged out sees both");
		org.junit.jupiter.api.Assertions.assertEquals(1, feed.apply(me.getId()).getTotalElements());
		org.junit.jupiter.api.Assertions.assertEquals(theirs.getId(), feed.apply(me.getId()).getContent().get(0).getId());
		org.junit.jupiter.api.Assertions.assertEquals(mine.getId(), feed.apply(other.getId()).getContent().get(0).getId());
	}

	@Test
	void providersWithNothingToBookAreNotListed() {
		String s = UUID.randomUUID().toString();
		var empty = providers.save(provider(person(s), s + " empty"));
		var off = providers.save(provider(person(s), s + " off"));
		packages.save(com.wegotcha.backend.domain.ServicePackage.builder().provider(off).name("Off").rate(100.0).isActive(false).build());
		var ready = providers.save(provider(person(s), s + " ready"));
		packages.save(com.wegotcha.backend.domain.ServicePackage.builder().provider(ready).name("On").rate(100.0).build());

		var ids = providers.search(s, null, "", "", null, List.of(-1L), null, PageRequest.of(0, 20))
			.map(com.wegotcha.backend.domain.ServiceProvider::getId).getContent();

		org.junit.jupiter.api.Assertions.assertEquals(List.of(ready.getId()), ids);
	}

	@Test
	void quietGigsLeaveOutBookingsAndPeopleBeingScreened() {
		String s = UUID.randomUUID().toString();
		User poster = person(s);
		var plain = jobPostRepository.save(gig(poster, s, com.wegotcha.backend.domain.JobTiming.URGENT, null));
		var direct = gig(poster, s, com.wegotcha.backend.domain.JobTiming.URGENT, null);
		direct.setVisibility(com.wegotcha.backend.domain.GigVisibility.DIRECT);
		direct = jobPostRepository.save(direct);
		var screening = jobPostRepository.save(gig(poster, s, com.wegotcha.backend.domain.JobTiming.URGENT, null));
		applications.save(com.wegotcha.backend.domain.Application.builder().job(screening).applicant(person(s))
			.status(com.wegotcha.backend.domain.ApplicationStatus.SCREENING).build());
		var countered = jobPostRepository.save(gig(poster, s, com.wegotcha.backend.domain.JobTiming.URGENT, null));
		applications.save(com.wegotcha.backend.domain.Application.builder().job(countered).applicant(person(s))
			.status(com.wegotcha.backend.domain.ApplicationStatus.PENDING)
			.offerStatus(com.wegotcha.backend.domain.OfferStatus.PENDING_APPLICANT).build());

		var ids = jobPostRepository.findQuietOpenGigIds(ManilaTime.now().plusMinutes(1));

		assertTrue(ids.contains(plain.getId()));
		assertTrue(!ids.contains(direct.getId()));
		assertTrue(!ids.contains(screening.getId()));
		assertTrue(!ids.contains(countered.getId()), "the poster's price is waiting for the gigster");

		// Screening someone answers "still need help?", so the gig is not closed the moment that person is turned down.
		plain.setStillOpenAskedAt(ManilaTime.now().minusDays(3));
		screening.setStillOpenAskedAt(ManilaTime.now().minusDays(3));
		countered.setStillOpenAskedAt(ManilaTime.now().minusDays(3));
		jobPostRepository.saveAll(List.of(plain, screening, countered));
		jobPostRepository.clearAnsweredAsks(ManilaTime.now());
		org.junit.jupiter.api.Assertions.assertNull(jobPostRepository.findById(screening.getId()).orElseThrow().getStillOpenAskedAt());
		org.junit.jupiter.api.Assertions.assertNull(jobPostRepository.findById(countered.getId()).orElseThrow().getStillOpenAskedAt());
		org.junit.jupiter.api.Assertions.assertNotNull(jobPostRepository.findById(plain.getId()).orElseThrow().getStillOpenAskedAt());
	}

	private static com.wegotcha.backend.domain.ServiceProvider provider(User owner, String name) {
		return com.wegotcha.backend.domain.ServiceProvider.builder().owner(owner).name(name)
			.category(com.wegotcha.backend.domain.ServiceCategory.CLEANING).barangay("Anupul").city("Bamban")
			.isVerified(true).isActive(true).isAvailable(true).build();
	}

	private static com.wegotcha.backend.domain.JobPost gig(User poster, String title,
			com.wegotcha.backend.domain.JobTiming timing, LocalDateTime scheduledAt) {
		return com.wegotcha.backend.domain.JobPost.builder()
			.title(title).description("QA past-due check").poster(poster)
			.category(com.wegotcha.backend.domain.JobCategory.CLEANING)
			.compensationType(com.wegotcha.backend.domain.CompensationType.FIXED).amount(100.0)
			.barangay("Anupul").city("Bamban").timing(timing).scheduledAt(scheduledAt)
			.status(com.wegotcha.backend.domain.JobStatus.OPEN)
			.visibility(com.wegotcha.backend.domain.GigVisibility.PUBLIC)
			.build();
	}
}
