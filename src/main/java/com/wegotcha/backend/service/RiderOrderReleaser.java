package com.wegotcha.backend.service;

/** Lets rider accounts release a rider's not-yet-paid orders without depending on order code. */
public interface RiderOrderReleaser {
    void releasePrePayment(Long riderId);

    /** The rider's phone sent a new position: keeps, stops or restarts the wait at a client's door. */
    void trackWait(Long riderId, double lat, double lng);
}
