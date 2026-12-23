package com.wegotcha.backend.repository;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Runs the ID check queries and unique indexes against a real database. Everything is rolled back. */
@SpringBootTest
@Transactional
class IdCheckRepositoryTest {
    @Autowired IdCheckRepository checks;
    @Autowired UserRepository users;
    @Autowired jakarta.persistence.EntityManager em;

    private User user() {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName("A").lastName("B").gigCoins(0).build());
    }

    private IdCheck check(User u, IdCheckStatus status, String idCode) {
        return checks.saveAndFlush(IdCheck.builder().user(u).status(status).idType(IdType.PASSPORT).idNumber("P1")
            .birthDate(LocalDate.of(1990, 1, 1)).idPhoto("a").selfiePhoto("b").idCode(idCode).personCode("p" + idCode).build());
    }

    @Test
    void oneLiveAccountPerIdButADeletedAccountFreesIt() {
        String code = UUID.randomUUID().toString();
        User first = user(), second = user();
        IdCheck approved = check(first, IdCheckStatus.APPROVED, code);
        assertTrue(checks.usedOnAnotherAccount(code, second.getId()));
        assertFalse(checks.usedOnAnotherAccount(code, first.getId()));

        approved.setAccountDeletedAt(ManilaTime.now());
        checks.saveAndFlush(approved);
        assertFalse(checks.usedOnAnotherAccount(code, second.getId()));
        assertEquals(1, checks.findMatches(second.getId(), code, "nobody").size()); // still recognised
        check(second, IdCheckStatus.APPROVED, code);
        User third = user();
        assertThrows(DataIntegrityViolationException.class, () -> check(third, IdCheckStatus.APPROVED, code));
    }

    @Test
    void onePendingCheckPerAccount() {
        User u = user();
        check(u, IdCheckStatus.PENDING, "x1");
        assertThrows(DataIntegrityViolationException.class, () -> check(u, IdCheckStatus.PENDING, "x2"));
    }

    @Test
    void expiringClearsThePersonalDataAndTheSweepQueriesRun() {
        IdCheck c = check(user(), IdCheckStatus.PENDING, "x3");
        assertEquals(1, checks.expire(c.getId(), "Too late"));
        assertEquals(0, checks.expire(c.getId(), "Too late"));
        em.clear();
        IdCheck after = checks.findById(c.getId()).orElseThrow();
        assertEquals(IdCheckStatus.REJECTED, after.getStatus());
        assertNull(after.getIdNumber());
        assertNull(after.getPersonCode());
        assertTrue(checks.findTop50ByStatusNotAndIdPhotoIsNotNull(IdCheckStatus.PENDING).stream().anyMatch(x -> x.getId().equals(c.getId())));
        checks.clearPhotos(c.getId());
        after.setAccountDeletedAt(ManilaTime.now().minusYears(2));
        checks.saveAndFlush(after);
        checks.clearPhotos(c.getId());
        assertEquals(1, checks.deleteOldRecords(ManilaTime.now().minusYears(1)));
        assertNotNull(checks.findByIdForUpdate(-1L));
        assertNotNull(checks.findTop50ByStatusAndCreatedAtBefore(IdCheckStatus.PENDING, ManilaTime.now()));
        assertNotNull(checks.findByStatus(IdCheckStatus.PENDING, org.springframework.data.domain.PageRequest.of(0, 1)));
    }
}
