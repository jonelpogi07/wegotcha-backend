package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.MerchantOrderStatus;
import com.wegotcha.backend.domain.RiderPaymentMethod;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs the rider history/summary JPQL against the real database (no rider has id -1, so everything is empty/zero). */
@SpringBootTest
@Transactional
class MerchantOrderRiderHistoryQueryTest {
    @Autowired MerchantOrderRepository repo;

    @Test
    void historyAndTotalsQueriesExecute() {
        var st = EnumSet.of(MerchantOrderStatus.DELIVERED, MerchantOrderStatus.CANCELLED);
        var from = LocalDateTime.of(1970, 1, 1, 0, 0);
        var to = LocalDateTime.of(2999, 1, 1, 0, 0);
        assertEquals(0, repo.findRiderHistory(-1L, st, true, RiderPaymentMethod.COD, from, to, "%x%",
                PageRequest.of(0, 20, Sort.by(Sort.Order.desc("deliveryFee")))).getTotalElements());
        var t = repo.riderTotals(-1L, st, false, RiderPaymentMethod.COD, from, to);
        assertEquals(0L, t.getDelivered().longValue());
        assertEquals(0.0, t.getEarnings().doubleValue());
        assertEquals(0.0, t.getKm().doubleValue());
        assertEquals(0L, t.getCancelled().longValue());
    }
}
