package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** The sweep as the scheduler runs it: no open transaction or session, so lazy fields would fail here. */
@SpringBootTest
class ChatPhotoSweepTest {
    @Autowired ChatPhotoCleanup cleanup;
    @Autowired ChatPhotoRepository photos;
    @Autowired ChatMessageRepository messages;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @MockBean CloudinaryService cloudinary;
    @MockBean PushService push;

    @BeforeEach
    @AfterEach
    void empty() { photos.deleteAll(); }

    private <T> T save(T o) { em.persist(o); return o; }

    private ChatPhoto photo(long threadId, LocalDateTime sent) {
        ChatMessage m = messages.save(ChatMessage.builder().threadId(threadId).type("photo").body("Photo").data("{\"url\":\"x\"}").build());
        return photos.save(ChatPhoto.builder().threadId(threadId).userId(1L).clientKey(UUID.randomUUID().toString())
                .publicId("gig-marketplace/chat/" + UUID.randomUUID()).messageId(m.getId()).createdAt(sent).build());
    }

    private User user() {
        return save(User.builder().email(UUID.randomUUID() + "@sweep.test").password("x").firstName("A").lastName("B").build());
    }

    @Test
    void endedGigStayAndOrderPhotosGoAndAMissingChatDoesNotStopTheRest() {
        LocalDateTime ended = ManilaTime.now().minusDays(20);
        long[] threads = tx.execute(s -> {
            User owner = user(), client = user();
            JobPost job = save(JobPost.builder().title("Wash").poster(owner).status(JobStatus.COMPLETED).updatedAt(ended).build());
            Application a = save(Application.builder().job(job).applicant(client).status(ApplicationStatus.ACCEPTED).build());
            Property inn = save(Property.builder().owner(owner).name("Inn").type(PropertyType.values()[0]).city("C").barangay("B").build());
            RoomType room = save(RoomType.builder().property(inn).name("Room").pricePerNight(500.0).maxGuests(2).unitCount(1).build());
            StayBooking stay = save(StayBooking.builder().guests(1).quantity(1).totalPrice(500.0).paymentMethod(PaymentMethod.values()[0]).guest(client).property(inn).roomType(room).status(StayStatus.CANCELLED)
                    .checkIn(LocalDate.now()).checkOut(LocalDate.now().plusDays(1)).cancelledAt(ended).build());
            Merchant store = save(Merchant.builder().owner(owner).name("Store").barangay("B").city("C").build());
            MerchantOrder order = save(MerchantOrder.builder().merchant(store).client(client).status(MerchantOrderStatus.DELIVERED)
                    .itemSubtotal(200.0).deliveryFee(39).paymentMethod(RiderPaymentMethod.COD).dropoffLat(15.2).dropoffLng(120.5)
                    .dropoffLabel("Home").deliveredAt(ended).build());
            return new long[]{a.getId(), ChatNotificationService.stayThreadId(stay.getId()),
                    ChatNotificationService.storeThreadId(order.getId())};
        });
        ChatPhoto[] gone = new ChatPhoto[threads.length];
        for (int i = 0; i < threads.length; i++) gone[i] = photo(threads[i], ended);
        long missing = ChatNotificationService.stayThreadId(987_654L);
        ChatPhoto kept = photo(missing, ended);
        ChatPhoto old = photo(missing, ManilaTime.now().minusDays(91));

        ChatPhoto unsent = photos.save(ChatPhoto.builder().threadId(missing).userId(1L).clientKey(UUID.randomUUID().toString())
                .publicId("gig-marketplace/chat/" + UUID.randomUUID()).createdAt(ManilaTime.now().minusHours(2)).build());

        cleanup.sweep();

        assertTrue(photos.findById(unsent.getId()).isEmpty());

        for (ChatPhoto p : gone) {
            ChatPhoto now = photos.findById(p.getId()).orElseThrow();
            assertNotNull(now.getDeletedAt(), "thread " + p.getThreadId());
            assertEquals("{\"expired\":true}", messages.findById(p.getMessageId()).orElseThrow().getData());
        }
        assertNull(photos.findById(kept.getId()).orElseThrow().getDeletedAt());
        assertNotNull(photos.findById(old.getId()).orElseThrow().getDeletedAt());
    }
}
