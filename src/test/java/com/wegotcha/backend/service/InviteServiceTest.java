package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Runs against a real database. Everything is rolled back. */
@SpringBootTest
@Transactional
class InviteServiceTest {
    @Autowired EntityManager em;
    @Autowired InviteService invites;
    @Autowired com.wegotcha.backend.repository.InviteRepository repo;
    @Autowired SystemSettingsService settings;
    private User inviter, friend, seller;

    private <T> T save(T o) { em.persist(o); return o; }

    private User user(String first) {
        return save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(first).lastName("T").role(Role.USER).gigCoins(0).build());
    }

    private void amounts(int inviterCoins, int friendCoins) {
        settings.update(s -> { s.setInviteInviterCoins(inviterCoins); s.setInviteFriendCoins(friendCoins); return s; });
    }

    private void delivered(User storeOwner) {
        Merchant m = save(Merchant.builder().owner(storeOwner).name("Store").barangay("B").city("C").isVerified(true).isActive(true).isOpen(true).build());
        save(MerchantOrder.builder().merchant(m).client(friend).status(MerchantOrderStatus.DELIVERED).paymentMethod(RiderPaymentMethod.values()[0])
            .barangay("B").city("C").items(new ArrayList<>()).build());
    }

    private String refused(Runnable r) { return assertThrows(ResponseStatusException.class, r::run).getReason(); }

    private int coins(User u) { em.flush(); em.clear(); return em.find(User.class, u.getId()).getGigCoins(); }

    @BeforeEach
    void setUp() {
        inviter = user("Inviter"); friend = user("Friend"); seller = user("Seller");
        inviter.setIdVerifiedAt(ManilaTime.now());
        amounts(30, 20);
    }

    @AfterEach
    void off() { amounts(0, 0); }

    @Test
    void codesReadBackAndATypingMistakeDoesNot() {
        String code = InviteService.codeOf(438L);
        assertEquals(438L, InviteService.userOf(code).orElseThrow());
        assertTrue(InviteService.userOf(code.substring(0, code.length() - 1) + (code.endsWith("A") ? "B" : "A")).isEmpty());
        assertTrue(InviteService.userOf("ZZZZZZZZZZZZZZZZZZ").isEmpty());
    }

    @Test
    void paysBothOnceAfterTheIdAndTheFirstFinishedOrder() {
        invites.enter(friend, " " + InviteService.codeOf(inviter.getId()).toLowerCase() + " ");
        delivered(seller);
        em.flush();
        invites.payEarned();
        assertEquals(0, coins(inviter)); // the ID is not approved yet
        em.find(User.class, friend.getId()).setIdVerifiedAt(ManilaTime.now());
        amounts(5, 5); // a later change does not touch what was promised
        em.flush();
        invites.payEarned();
        invites.payEarned();
        assertEquals(30, coins(inviter));
        assertEquals(20, coins(friend));
        InviteDTO mine = invites.mine(inviter);
        assertEquals(1, mine.joined());
        assertEquals(30, mine.earned());
    }

    @Test
    void onlyOneOfTwoRunsCanPayAnInvite() {
        invites.enter(friend, InviteService.codeOf(inviter.getId()));
        em.flush();
        Long id = repo.findByFriendId(friend.getId()).orElseThrow().getId();
        assertEquals(1, repo.claim(id, ManilaTime.now()));
        assertEquals(0, repo.claim(id, ManilaTime.now()));
    }

    @Test
    void workBetweenTheTwoFriendsDoesNotCount() {
        invites.enter(friend, InviteService.codeOf(inviter.getId()));
        friend.setIdVerifiedAt(ManilaTime.now());
        delivered(inviter);
        em.flush();
        invites.payEarned();
        assertEquals(0, coins(inviter));
    }

    @Test
    void refusesOwnOldSecondAndClosedInvites() {
        String code = InviteService.codeOf(inviter.getId());
        assertTrue(refused(() -> invites.enter(inviter, code)).contains("your own code"));
        assertTrue(refused(() -> invites.enter(inviter, InviteService.codeOf(friend.getId()))).contains("new account"));
        invites.enter(friend, code);
        assertTrue(refused(() -> invites.enter(friend, code)).contains("already entered"));
        seller.setCreatedAt(ManilaTime.now().minusDays(31));
        assertTrue(refused(() -> invites.enter(seller, code)).contains("new account"));
        amounts(0, 0);
        assertFalse(invites.mine(inviter).on());
        assertTrue(refused(() -> invites.enter(user("Late"), code)).contains("closed"));
    }

    @Test
    void aPromoCodePaysOncePerPersonUntilItRunsOut() {
        invites.create(new PromoCodeRequest("fiesta2026", 15, 1, ManilaTime.today()));
        assertTrue(refused(() -> invites.create(new PromoCodeRequest("FIESTA2026", 5, 5, null))).contains("taken"));
        assertTrue(refused(() -> invites.enter(friend, "FIESTA2026")).contains("Verify your ID"));
        assertEquals("We added 15 GigCoins to your account.", invites.enter(inviter, "Fiesta2026"));
        assertTrue(refused(() -> invites.enter(inviter, "FIESTA2026")).contains("already used"));
        friend.setIdVerifiedAt(ManilaTime.now());
        assertTrue(refused(() -> invites.enter(friend, "FIESTA2026")).contains("ended"));
        assertEquals(15, coins(inviter));
    }
}
