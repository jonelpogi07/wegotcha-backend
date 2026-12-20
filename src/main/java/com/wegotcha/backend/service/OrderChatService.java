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

/** Resolves delivery order chat threads: the participants are the order's client and its rider. */
@Service
@RequiredArgsConstructor
public class OrderChatService {
    private static final long OPEN_AFTER_END_HOURS = 24;
    // shortcut: a user's thread list shows the latest 50 orders; page it if someone legitimately has more.
    private static final PageRequest RECENT = PageRequest.of(0, 50);

    /** {@code rider} is null once the rider dropped; {@code open} = rider attached and not ended more than 24 h ago;
     *  {@code endedAt} starts the 6 h inbox auto-close (null while active). */
    public record OrderThread(long threadId, String title, User client, User rider, boolean open, LocalDateTime createdAt,
                              LocalDateTime endedAt) {
        public boolean isParticipant(Long userId) {
            return client.getId().equals(userId) || (rider != null && rider.getId().equals(userId));
        }
        public User other(Long userId) { return client.getId().equals(userId) ? rider : client; }
    }

    private final MerchantOrderRepository merchantRepo;

    public Optional<OrderThread> find(long threadId) {
        if (ChatNotificationService.isDeliveryThread(threadId)) {
            return merchantRepo.findById(-threadId - ChatNotificationService.DELIVERY_THREAD_BASE).map(this::of);
        }
        return Optional.empty();
    }

    public List<OrderThread> forUser(Long userId) {
        List<OrderThread> out = new ArrayList<>();
        merchantRepo.findByClientIdAndRiderIsNotNullOrderByCreatedAtDesc(userId, RECENT).forEach(o -> out.add(of(o)));
        merchantRepo.findByRiderUserIdOrderByCreatedAtDesc(userId, RECENT).forEach(o -> out.add(of(o)));
        return out;
    }

    private OrderThread of(MerchantOrder o) {
        boolean ended = switch (o.getStatus()) {
            case DELIVERED, REJECTED_BY_MERCHANT, CANCELLED, EXPIRED -> true;
            default -> false;
        };
        return new OrderThread(ChatNotificationService.deliveryThreadId(o.getId()),
                "Delivery · " + o.getMerchant().getName(), o.getClient(),
                o.getRider() == null ? null : o.getRider().getUser(),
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
