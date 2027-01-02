package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.SystemSettings;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import com.wegotcha.backend.repository.OwedFeeRepository;
import com.wegotcha.backend.repository.StayBookingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** The system fees one person will still pay for all their open work. One wallet pays for their store, stays, services and gigs. */
@Service
@RequiredArgsConstructor
public class OpenFees {
    private final MerchantOrderRepository orders;
    private final StayBookingRepository stays;
    private final JobPostRepository jobs;
    private final SystemSettingsService settings;
    private final OwedFeeRepository owedFees;

    /** exceptJobId leaves out the booking being accepted right now (0 for none). */
    public long of(Long userId, Long exceptJobId) {
        long sum = owed(userId) + orders.sumOpenFeesByOwner(userId);
        for (Object[] stay : stays.findOpenFeeBasesByOwner(userId)) {
            sum += stay[0] == null ? 0 : ServiceFee.amount((Double) stay[0], (Integer) stay[1]);
        }
        for (Object[] booking : jobs.findOpenServiceFees(userId)) {
            double saved = booking[0] == null ? 0 : (Double) booking[0];
            sum += saved > 0 ? (long) saved : booking[1] == null ? 0 : ServiceFee.amount((Double) booking[1], (Integer) booking[2]);
        }
        SystemSettings s = settings.getOrCreate();
        for (JobPost gig : jobs.findOpenGigsWithFee(userId, exceptJobId)) sum += ServiceFee.gigster(gig, s);
        return sum;
    }

    public long owed(Long userId) { return owedFees.sumByUserId(userId); }

    /** Accepting work is new paid work, even when it was asked for before the fee was missed. */
    public void requireNothingOwed(Long userId) {
        if (owed(userId) > 0) throw new ResponseStatusException(HttpStatus.CONFLICT,
            "You owe GigCoins for system fees. Top up to pay them, then you can take new work.");
    }
}
