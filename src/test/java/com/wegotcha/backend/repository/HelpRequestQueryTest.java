package com.wegotcha.backend.repository;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.Notification;
import com.wegotcha.backend.domain.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Runs the help request queries against a real database. Everything is rolled back. */
@SpringBootTest
@Transactional
class HelpRequestQueryTest {
    @Autowired NotificationRepository notifications;
    @Autowired UserRepository users;

    private User admin() {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName("A").lastName("B").gigCoins(0).build());
    }

    private Notification alert(User to, String key, String body, int minutesAgo) {
        return notifications.saveAndFlush(Notification.builder().user(to).type("ACCOUNT").title("Help request").body(body)
            .eventKey(key).createdAt(ManilaTime.now().minusMinutes(minutesAgo)).build());
    }

    private List<String> bodies() {
        return notifications.findHelpRequests(PageRequest.of(0, 20)).map(Notification::getBody).getContent();
    }

    @Test
    void twoAdminsSeeEachRequestOnceAndOneAnswerIsEnough() {
        long before = notifications.countOpenHelpRequests();
        User one = admin(), two = admin();
        String old = "help:" + UUID.randomUUID(), recent = "help:" + UUID.randomUUID();
        for (User a : List.of(one, two)) { alert(a, old, "old", 9); alert(a, recent, "recent", 1); }
        Notification other = alert(one, "topup-new:" + UUID.randomUUID(), "top-up", 0);
        assertEquals(before + 2, notifications.countOpenHelpRequests());
        assertEquals(List.of("recent", "old"), bodies().stream().filter(List.of("recent", "old", "top-up")::contains).toList());

        Long id = notifications.findHelpRequests(PageRequest.of(0, 20)).stream().filter(n -> recent.equals(n.getEventKey())).findFirst().orElseThrow().getId();
        assertEquals(2, notifications.answerHelpRequest(id, ManilaTime.now()));
        assertEquals(before + 1, notifications.countOpenHelpRequests());
        assertEquals(List.of("old", "recent"), bodies().stream().filter(List.of("recent", "old")::contains).toList()); // answered ones last
        assertEquals(0, notifications.answerHelpRequest(other.getId(), ManilaTime.now())); // not a help request
    }

    @Test
    void theListBringsThePersonBehindEachAlert() {
        User to = admin(), from = admin();
        notifications.saveAndFlush(Notification.builder().user(to).actor(from).type("OFFER").title("New offer").createdAt(ManilaTime.now()).build());
        alert(to, "x:" + UUID.randomUUID(), "from wegotcha", 5);

        var list = notifications.findByUserIdOrderByCreatedAtDescIdDesc(to.getId(), PageRequest.of(0, 20)).map(n -> com.wegotcha.backend.dto.NotificationDTO.from(n, false)).getContent();
        assertEquals("A B", list.get(0).actorName());
        assertEquals(from.getId(), list.get(0).actorId());
        assertNull(list.get(1).actorName());
    }
}
