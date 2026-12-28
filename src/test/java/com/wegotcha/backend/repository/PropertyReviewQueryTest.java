package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.support.LocalDbTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A property page lists its own guests' reviews: not the owner's review of a guest, nor another property's. */
class PropertyReviewQueryTest extends LocalDbTest {
    @Autowired EntityManager em;
    @Autowired ReviewRepository reviews;

    private User user(String name) {
        User u = User.builder().email(name + "@example.test").password("x").firstName(name).lastName("Test").gigCoins(0).build();
        em.persist(u);
        return u;
    }

    private StayBooking stay(Property p, User guest) {
        RoomType room = RoomType.builder().property(p).name("Room").pricePerNight(500.0).maxGuests(2).unitCount(1).isActive(true).build();
        em.persist(room);
        StayBooking b = StayBooking.builder().property(p).roomType(room).guest(guest).quantity(1).guests(1)
            .checkIn(LocalDate.of(2026, 12, 1)).checkOut(LocalDate.of(2026, 12, 2)).paymentMethod(PaymentMethod.CASH)
            .totalPrice(500.0).status(StayStatus.COMPLETED).build();
        em.persist(b);
        return b;
    }

    private void review(StayBooking b, User from, User to, String text) {
        em.persist(Review.builder().workType(Review.WorkType.STAY).workId(b.getId()).reviewer(from).revieweeId(to.getId()).rating(5).comment(text).build());
    }

    @Test
    void listsOnlyThisPropertysGuestReviews() {
        User host = user("Host"), guest = user("Guest");
        Property villa = Property.builder().owner(host).name("Villa").type(PropertyType.values()[0]).city("c").barangay("b").build();
        Property loft = Property.builder().owner(host).name("Loft").type(PropertyType.values()[0]).city("c").barangay("b").build();
        em.persist(villa);
        em.persist(loft);
        StayBooking inVilla = stay(villa, guest);
        review(inVilla, guest, host, "Lovely villa");
        review(inVilla, host, guest, "Tidy guest");
        review(stay(loft, guest), guest, host, "Nice loft");
        em.flush();

        assertEquals(List.of("Lovely villa"),
            reviews.findPropertyReviews(villa.getId(), PageRequest.of(0, 20)).map(Review::getComment).getContent());
    }
}
