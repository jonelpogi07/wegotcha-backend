package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.MerchantOrderStatus;
import com.wegotcha.backend.domain.SystemSettings;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.CodStatusDTO;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class CodPolicy {
    private final MerchantOrderRepository merchantOrderRepo;
    private final SystemSettingsService settings;
    static final int LOST_MONTHS = 6;
    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.US);

    /** Computed, never stored, so it can't drift. */
    int deliveredCount(User client) {
        return (int) merchantOrderRepo.countByClientIdAndStatus(client.getId(), MerchantOrderStatus.DELIVERED);
    }

    public static String capMessage(int max) {
        return String.format(java.util.Locale.US, "COD is available for orders up to ₱%,d", max);
    }

    public CodStatusDTO status(User client, double orderTotal) {
        SystemSettings s = settings.getOrCreate();
        int delivered = deliveredCount(client);
        int unlockAt = s.getCodUnlockOrders();
        int max = s.getCodMaxOrderTotal();
        boolean unlocked = delivered >= unlockAt;
        boolean withinCap = orderTotal <= max;
        var lost = merchantOrderRepo.lastCashReturn(client.getId(), ManilaTime.now().minusMonths(LOST_MONTHS));
        String message = lost != null ? "Cash on delivery is off until " + lost.plusMonths(LOST_MONTHS).format(DAY)
                + " because you were not there for a cash order"
            : !unlocked ? "Complete " + (unlockAt - delivered) + " more paid orders to unlock COD"
            : !withinCap ? capMessage(max) : null;
        return CodStatusDTO.builder().deliveredCount(delivered).unlockAt(unlockAt).unlocked(unlocked && lost == null)
            .maxTotal(max).withinCap(withinCap).message(message).build();
    }

    public void requireAllowed(User client, double orderTotal) {
        CodStatusDTO st = status(client, orderTotal);
        if (st.getMessage() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, st.getMessage());
    }
}
