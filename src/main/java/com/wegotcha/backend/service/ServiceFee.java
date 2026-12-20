package com.wegotcha.backend.service;

/** One rule for the platform service fee: ceil to a whole peso / GigCoin, 10% when unset. */
public final class ServiceFee {
    private ServiceFee() {}

    public static int percent(Integer percent) {
        return percent == null ? 10 : percent;
    }

    public static int amount(double base, Integer percent) {
        if (base <= 0) return 0;
        return (int) Math.ceil(base * percent(percent) / 100.0);
    }
}
