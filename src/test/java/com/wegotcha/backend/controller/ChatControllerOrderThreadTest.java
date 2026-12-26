package com.wegotcha.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.SendMessageRequest;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.data.domain.Page;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ChatControllerOrderThreadTest {
    private final ChatMessageRepository msgRepo = mock(ChatMessageRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final StayBookingRepository stayRepo = mock(StayBookingRepository.class);
    private final MerchantOrderRepository merchantRepo = mock(MerchantOrderRepository.class);
    private final BlockService blocks = mock(BlockService.class);
    private final ChatController controller = new ChatController(msgRepo, mock(ApplicationRepository.class),
            mock(JobPostRepository.class), mock(ReportRepository.class), mock(AppealRepository.class), currentUser,
            mock(ReportService.class), new ObjectMapper(), stayRepo, mock(ApplicationAccessService.class),
            mock(org.springframework.context.ApplicationEventPublisher.class), blocks,
            new OrderChatService(merchantRepo), com.wegotcha.backend.support.TestStaff.none());

    private final User client = User.builder().id(1L).build();
    private final User riderUser = User.builder().id(2L).build();
    private final User stranger = User.builder().id(3L).build();
    private final User owner = User.builder().id(4L).build();
    private final long threadId = ChatNotificationService.deliveryThreadId(5L);
    private MerchantOrder order;

    @BeforeEach
    void setUp() {
        Merchant m = Merchant.builder().id(9L).name("Store").owner(owner).build();
        order = MerchantOrder.builder().id(5L).merchant(m).client(client)
                .rider(PartnerRider.builder().id(7L).user(riderUser).build())
                .status(MerchantOrderStatus.PREPARING).build();
        when(merchantRepo.findById(5L)).thenReturn(Optional.of(order));
        when(currentUser.requireNonAdmin()).thenReturn(client);
        when(merchantRepo.findByRiderUserIdOrderByCreatedAtDesc(any(), any())).thenReturn(Page.empty());
        when(merchantRepo.findByClientIdOrderByCreatedAtDesc(any(), any())).thenReturn(Page.empty());
        when(merchantRepo.findByMerchantOwnerIdOrderByCreatedAtDesc(any(), any())).thenReturn(Page.empty());
        when(msgRepo.save(any(ChatMessage.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void stayThreadStillResolvesToTheStayNotTheOrder() {
        long stay = ChatNotificationService.stayThreadId(5L);
        assertTrue(ChatNotificationService.isStayThread(stay));
        assertFalse(ChatNotificationService.isDeliveryThread(stay));
        assertTrue(ChatNotificationService.isDeliveryThread(threadId));
        assertFalse(ChatNotificationService.isStayThread(threadId));
    }

    @Test
    void theStoreThreadIsForTheClientAndTheStoreOnly() {
        long store = ChatNotificationService.storeThreadId(5L);
        assertFalse(ChatNotificationService.isDeliveryThread(store));
        assertFalse(ChatNotificationService.isStayThread(store));
        for (User u : new User[]{stranger, riderUser}) {
            when(currentUser.requireNonAdmin()).thenReturn(u);
            assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () -> controller.messages(store, null)).getStatusCode());
        }
        SendMessageRequest body = new SendMessageRequest();
        body.setBody("Is it spicy?");
        for (User u : new User[]{client, owner}) {
            when(currentUser.requireNonAdmin()).thenReturn(u);
            assertEquals(u.getId(), controller.send(store, body).getSenderId());
        }
        order.setStatus(MerchantOrderStatus.DELIVERED);
        order.setDeliveredAt(ManilaTime.now().minusHours(7));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () -> controller.send(store, body)).getStatusCode());
    }

    @Test
    void strangerAndMerchantOwnerAreForbidden() {
        for (User u : new User[]{stranger, owner}) {
            when(currentUser.requireNonAdmin()).thenReturn(u);
            ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                    () -> controller.messages(threadId, null));
            assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        }
    }

    @Test
    void clientAndRiderCanSend() {
        SendMessageRequest body = new SendMessageRequest();
        body.setBody("On my way");
        assertEquals(threadId, controller.send(threadId, body).getThreadId());
        when(currentUser.requireNonAdmin()).thenReturn(riderUser);
        assertEquals(threadId, controller.send(threadId, body).getThreadId());
        verify(stayRepo, never()).findById(any());
    }

    @Test
    void sendingIsClosedDayAfterDeliveryButStillReadable() {
        order.setStatus(MerchantOrderStatus.DELIVERED);
        order.setStatusChangedAt(ManilaTime.now().minusHours(25));
        SendMessageRequest body = new SendMessageRequest();
        body.setBody("hi");
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> controller.send(threadId, body)).getStatusCode());
        assertDoesNotThrow(() -> controller.messages(threadId, null));
    }

    @Test
    void sendingIsClosedWhenRiderDropped() {
        order.setRider(null);
        SendMessageRequest body = new SendMessageRequest();
        body.setBody("hi");
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> controller.send(threadId, body)).getStatusCode());
    }

    @Test
    void orderThreadsAppearInTheThreadList() {
        when(merchantRepo.findByClientIdAndRiderIsNotNullOrderByCreatedAtDesc(eq(1L), any()))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(order)));
        var t = controller.threads().stream().filter(x -> x.getId() == threadId).findFirst().orElseThrow();
        assertEquals(2L, t.getOtherUser().getId());
    }
}
