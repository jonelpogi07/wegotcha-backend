package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.MerchantOrder;
import com.wegotcha.backend.domain.RiderDrop;
import com.wegotcha.backend.repository.RiderDropRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** A rider who hands an order back cannot take it again, and after 3 in 7 days gets no new orders for 24 hours. */
@Service
@RequiredArgsConstructor
public class RiderDropRules {
    static final int MAX_DROPS = 3, DAYS = 7, REST_HOURS = 24;
    private final RiderDropRepository drops;

    /** Only the rider's own tap comes here. A closed store is not the rider's fault, so that one does not count. */
    @Transactional
    public void record(Long userId, MerchantOrder o) {
        LocalDateTime now = ManilaTime.now();
        boolean open = Boolean.TRUE.equals(o.getMerchant().getIsOpen()) && o.getMerchant().acceptsOrdersAt(now.toLocalTime());
        drops.save(RiderDrop.builder().userId(userId).orderId(o.getId()).counts(open).droppedAt(now).build());
    }

    /** Null when the rider may take new orders. */
    public LocalDateTime restsUntil(Long userId) {
        LocalDateTime now = ManilaTime.now();
        List<RiderDrop> last = drops.findByUserIdAndCountsTrueAndDroppedAtAfterOrderByDroppedAtDesc(userId, now.minusDays(DAYS).minusHours(REST_HOURS));
        if (last.size() < MAX_DROPS) return null;
        LocalDateTime newest = last.get(0).getDroppedAt(), until = newest.plusHours(REST_HOURS);
        return until.isAfter(now) && last.get(MAX_DROPS - 1).getDroppedAt().isAfter(newest.minusDays(DAYS)) ? until : null;
    }

    /** 403, not 409: the app reads a 409 here as "Another rider took this". */
    public void requireNotResting(Long userId) {
        if (restsUntil(userId) != null) throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "You handed back 3 orders in 7 days, so you can't take new orders for 24 hours.");
    }

    public void requireMayTake(Long userId, Long orderId) {
        if (drops.existsByUserIdAndOrderId(userId, orderId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You handed this order back, so you can't take it again");
        }
        requireNotResting(userId);
    }

    /** An order waits for a rider for hours at most, so a week back is enough. */
    public Set<Long> handedBack(Long userId) { return drops.orderIdsDroppedBy(userId, ManilaTime.now().minusDays(DAYS)); }

    public boolean mayBeOffered(Long userId, Set<Long> handedBackBy) {
        return !handedBackBy.contains(userId) && restsUntil(userId) == null;
    }

    public Set<Long> handedBackBy(Long orderId) { return drops.ridersWhoDropped(orderId); }
}
