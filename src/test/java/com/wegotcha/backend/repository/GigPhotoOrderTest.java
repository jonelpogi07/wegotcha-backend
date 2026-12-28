package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The first photo is the cover, so photos come back in the order the poster left them. Real database, rolled back. */
@SpringBootTest
@Transactional
class GigPhotoOrderTest {
    @Autowired UserRepository users;
    @Autowired JobPostRepository jobs;
    @Autowired EntityManager em;

    @Test
    void photosAndColorSurviveEdits() {
        User poster = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName("Ana").lastName("Cruz").gigCoins(0).build());
        Long id = jobs.saveAndFlush(JobPost.builder().title("Paint a gate").poster(poster).cardColor(CardColor.PINK).cardDesign(CardDesign.HILLS)
            .images(new ArrayList<>(List.of("a", "b", "c", "d"))).build()).getId();
        for (List<String> next : List.of(List.of("c", "a", "d"), List.of("d", "c", "a", "b"))) {
            em.clear();
            JobPost gig = jobs.findById(id).orElseThrow();
            gig.setImages(new ArrayList<>(next));
            jobs.saveAndFlush(gig);
            em.clear();
            assertEquals(next, jobs.findById(id).orElseThrow().getImages());
        }
        assertEquals(CardColor.PINK, jobs.findById(id).orElseThrow().getCardColor());
        assertEquals(CardDesign.HILLS, jobs.findById(id).orElseThrow().getCardDesign());
    }
}
