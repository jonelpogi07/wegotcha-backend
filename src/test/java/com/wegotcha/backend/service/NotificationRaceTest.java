package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/** Two actions that send the same message at once. Before, the second one was undone completely. */
@SpringBootTest
class NotificationRaceTest {
    @Autowired UserRepository users;
    @Autowired NotificationRepository rows;
    @Autowired NotificationService notifications;
    @Autowired TransactionTemplate tx;

    @Test
    void theSecondActionIsKeptAndTheMessageIsSentOnce() throws Exception {
        User u = users.save(User.builder().email(UUID.randomUUID() + "@race.test").password("x").firstName("R").lastName("T").role(Role.USER).build());
        CountDownLatch sent = new CountDownLatch(1);
        Callable<Void> first = () -> { tx.executeWithoutResult(s -> { send(u); sent.countDown(); pause(600); }); return null; };
        Callable<Void> second = () -> { sent.await(5, TimeUnit.SECONDS); tx.executeWithoutResult(s -> send(u)); return null; };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<Void> a = pool.submit(first), b = pool.submit(second);
        a.get(20, TimeUnit.SECONDS);
        b.get(20, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(1, rows.countByUserIdAndReadAtIsNull(u.getId()));
    }

    private void send(User u) { notifications.notify(u, null, NotificationType.ACCOUNT, "t", "b", "/x", "race:1"); }

    private static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
}
