package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.exception.InsufficientGigCoinsException;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/** GigCoins under real transactions. Not rolled back on purpose: the bugs here only show when a transaction commits. */
@SpringBootTest
class WalletDbTest {
    @Autowired UserRepository users;
    @Autowired MerchantRepository merchants;
    @Autowired JobPostRepository jobs;
    @Autowired GigCoinLedgerService ledger;
    @Autowired JobCompletionService completion;
    @Autowired TransactionTemplate tx;

    private User user(int coins) {
        return users.save(User.builder().email(UUID.randomUUID() + "@wallet.test").password("x").firstName("W").lastName("T")
            .role(Role.USER).gigCoins(coins).completedGigs(0).build());
    }

    private int coins(User u) { return users.findById(u.getId()).orElseThrow().getGigCoins(); }

    @Test
    void aShortBalanceTakesWhatIsThereAndStillSaves() {
        User u = user(3);
        tx.executeWithoutResult(s -> {
            User mine = users.findByIdForUpdate(u.getId()).orElseThrow();
            assertThrows(InsufficientGigCoinsException.class, () -> ledger.debitUser(mine, 10, TransactionType.ADMIN_ADJUSTMENT, "fee", null, "test"));
            ledger.debitUser(mine, 3, TransactionType.ADMIN_ADJUSTMENT, "fee", null, "test", "/x");
        });
        assertEquals(0, coins(u));
    }

    @Test
    void aStoreWithTooFewGigCoinsCanStillFinishAGig() {
        User owner = user(1), client = user(0);
        Merchant store = merchants.save(Merchant.builder().owner(owner).name("S").barangay("a").city("b").completionGigCoinsDeduction(5).build());
        JobPost gig = jobs.save(JobPost.builder().poster(client).title("t").description("d").barangay("a").city("b").amount(100.0)
            .status(JobStatus.IN_PROGRESS).arrivedAt(ManilaTime.now()).sourceType(GigSourceType.MERCHANT).targetProviderId(store.getId()).build());
        tx.executeWithoutResult(s -> completion.complete(jobs.findByIdForUpdate(gig.getId()).orElseThrow(), null));
        assertEquals(JobStatus.COMPLETED, jobs.findById(gig.getId()).orElseThrow().getStatus());
        assertEquals(0, coins(owner));
    }

    @Test
    void creditsAtTheSameTimeAreAllKept() throws Exception {
        User u = user(0);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier together = new CyclicBarrier(2);
        Callable<Void> add = () -> {
            for (int i = 0; i < 10; i++) tx.executeWithoutResult(s -> {
                User mine = users.findById(u.getId()).orElseThrow(); // read without a lock, as some callers do
                try { together.await(5, TimeUnit.SECONDS); } catch (Exception e) { throw new IllegalStateException(e); }
                ledger.creditUser(mine, 1, TransactionType.ADMIN_ADJUSTMENT, "add", null, "test");
            });
            return null;
        };
        Future<Void> a = pool.submit(add), b = pool.submit(add);
        a.get(30, TimeUnit.SECONDS);
        b.get(30, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(20, coins(u));
    }

    @Test
    void savingAProfileDoesNotPutAnOldBalanceBack() {
        User u = user(0);
        tx.executeWithoutResult(s -> {
            User mine = users.findById(u.getId()).orElseThrow();
            CompletableFuture.runAsync(() -> tx.executeWithoutResult(x ->
                ledger.creditUser(users.findById(u.getId()).orElseThrow(), 7, TransactionType.ADMIN_ADJUSTMENT, "add", null, "test"))).join();
            mine.setBio("new");
            users.save(mine);
        });
        assertEquals(7, coins(u));
        assertEquals("new", users.findById(u.getId()).orElseThrow().getBio());
    }

    @Test
    void otherChangesMadeBeforeAPaymentAreKept() {
        User u = user(5);
        tx.executeWithoutResult(s -> {
            User mine = users.findById(u.getId()).orElseThrow();
            mine.setCompletedGigs(4);
            assertEquals(8, ledger.creditUser(mine, 3, TransactionType.ADMIN_ADJUSTMENT, "add", null, "test"));
            assertEquals(8, mine.getGigCoins());
        });
        assertEquals(8, coins(u));
        assertEquals(4, users.findById(u.getId()).orElseThrow().getCompletedGigs());
    }
}
