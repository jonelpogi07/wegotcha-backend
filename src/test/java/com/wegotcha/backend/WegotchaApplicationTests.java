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

		var ids = jobPostRepository.searchOpenJobs(suffix, null, "", "", null, null, null, null, now, null, null, false,
				PageRequest.of(0, 20)).map(com.wegotcha.backend.domain.JobPost::getId).getContent();

		assertTrue(ids.contains(noTiming.getId()), "a gig with no timing is not past due");
		assertTrue(ids.contains(futureScheduled.getId()));
		assertTrue(!ids.contains(pastScheduled.getId()), "a scheduled gig whose time passed is hidden");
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
