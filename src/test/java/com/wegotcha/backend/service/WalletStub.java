package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.UserRepository;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

/** Makes a mocked user table keep a balance, the way the database does. */
public final class WalletStub {
    private WalletStub() {}

    public static User withCoins(UserRepository users, User u) {
        int[] balance = {u.getGigCoins()};
        lenient().when(users.changeGigCoins(eq(u.getId()), anyInt())).thenAnswer(i -> {
            int next = balance[0] + i.<Integer>getArgument(1);
            if (next < 0) return 0;
            balance[0] = next;
            return 1;
        });
        lenient().when(users.gigCoinsOf(u.getId())).thenAnswer(i -> balance[0]);
        return u;
    }
}
