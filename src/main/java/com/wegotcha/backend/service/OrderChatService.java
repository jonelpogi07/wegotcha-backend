package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Resolves order chat threads. An order has three: its client with the rider, its client with the store, and its rider with the store. */
@Service
@RequiredArgsConstructor
public class OrderChatService {
    private static final long OPEN_AFTER_END_HOURS = 24;
    // shortcut: a user's thread list shows the latest 50 orders; page it if someone legitimately has more.
    private static final PageRequest RECENT = PageRequest.of(0, 50);

    /** {@code client} is the rider in the thread between the rider and the store;
     *  {@code partner} is the rider (null once they dropped) or the store's owner; {@code storeId} is set only for the store's threads;
     *  {@code open} = partner attached and not ended more than 24 h ago;
     *  {@code endedAt} starts the 6 h inbox auto-close (null while active). */
    public record OrderThread(long threadId, String title, User client, User partner, Long storeId, boolean open,
                              LocalDateTime createdAt, LocalDateTime endedAt) {
        public boolean isParticipant(Long userId) {
            return client.getId().equals(userId) || (partner != null && partner.getId().equals(userId));
        }
        public User other(Long userId) { return client.getId().equals(userId) ? partner : client; }
    }

    private final MerchantOrderRepository merchantRepo;

    public Optional<OrderThread> find(long threadId) {
        if (ChatNotificationService.isDeliveryThread(threadId)) {
            return merchantRepo.findById(-threadId - ChatNotificationService.DELIVERY_THREAD_BASE).map(this::of);
        }
        if (ChatNotificationService.isStoreThread(threadId)) {
            return merchantRepo.findById(-threadId - ChatNotificationService.STORE_THREAD_BASE).map(this::ofStore);
        }
        if (ChatNotificationService.isPickupThread(threadId)) {
            return merchantRepo.findById(-threadId - ChatNotificationService.PICKUP_THREAD_BASE).filter(o -> o.getRider() != null).map(this::ofPickup);
        }
        return Optional.empty();
    }

    public List<OrderThread> forUser(Long userId) {
        List<OrderThread> out = new ArrayList<>();
        merchantRepo.findByClientIdAndRiderIsNotNullOrderByCreatedAtDesc(userId, RECENT).forEach(o -> out.add(of(o)));
        merchantRepo.findByRiderUserIdOrderByCreatedAtDesc(userId, RECENT).forEach(o -> {
            out.add(of(o));
            out.add(ofPickup(o));
        });
        merchantRepo.findByClientIdOrderByCreatedAtDesc(userId, RECENT).forEach(o -> out.add(ofStore(o)));
        merchantRepo.findByMerchantOwnerIdOrderByCreatedAtDesc(userId, RECENT).forEach(o -> out.addAll(storeSide(o)));
        return out;
    }

    /** The customers and riders of one store, for its staff. */
    public List<OrderThread> forStore(Long merchantId) {
        return merchantRepo.findByMerchantIdOrderByCreatedAtDesc(merchantId, RECENT).stream().flatMap(o -> storeSide(o).stream()).toList();
    }

    private List<OrderThread> storeSide(MerchantOrder o) {
        return o.getRider() == null ? List.of(ofStore(o)) : List.of(ofStore(o), ofPickup(o));
    }

    // shortcut: the thread belongs to the order, so a new rider sees what the last one wrote; the client's thread does the same.
    private OrderThread ofPickup(MerchantOrder o) {
        LocalDateTime endedAt = ChatClosure.endedAt(o);
        return new OrderThread(ChatNotificationService.pickupThreadId(o.getId()), "Delivery · " + o.getMerchant().getName(),
                o.getRider().getUser(), o.getMerchant().getOwner(), o.getMerchant().getId(),
                ChatClosure.closedAt(endedAt, ManilaTime.now()) == null, o.getCreatedAt(), endedAt);
    }

    private OrderThread ofStore(MerchantOrder o) {
        LocalDateTime endedAt = ChatClosure.endedAt(o);
        return new OrderThread(ChatNotificationService.storeThreadId(o.getId()), "Store · " + o.getMerchant().getName() + " · Order #" + o.getId(),
                o.getClient(), o.getMerchant().getOwner(), o.getMerchant().getId(),
                ChatClosure.closedAt(endedAt, ManilaTime.now()) == null, o.getCreatedAt(), endedAt);
    }

    private OrderThread of(MerchantOrder o) {
        boolean ended = switch (o.getStatus()) {
            case DELIVERED, REJECTED_BY_MERCHANT, CANCELLED, EXPIRED -> true;
            default -> false;
        };
        return new OrderThread(ChatNotificationService.deliveryThreadId(o.getId()),
                "Delivery · " + o.getMerchant().getName(), o.getClient(),
                o.getRider() == null ? null : o.getRider().getUser(), null,
                open(o.getRider(), ended, o.getStatusChangedAt(), o.getUpdatedAt()), o.getCreatedAt(),
                ChatClosure.endedAt(o));
    }

    private static boolean open(PartnerRider rider, boolean ended, LocalDateTime changedAt, LocalDateTime updatedAt) {
        if (rider == null) return false;
        if (!ended) return true;
        LocalDateTime since = changedAt != null ? changedAt : updatedAt;
        return since != null && since.plusHours(OPEN_AFTER_END_HOURS).isAfter(ManilaTime.now());
    }
}
