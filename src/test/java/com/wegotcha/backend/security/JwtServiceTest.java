package com.wegotcha.backend.security;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JwtServiceTest {
    @Test
    void peopleStayLoggedInForAMonthAndAdminsForADay() {
        JwtService jwt = new JwtService();
        ReflectionTestUtils.setField(jwt, "expiryMs", 2_592_000_000L);
        assertEquals(2_592_000_000L, jwt.getExpiryMs(User.builder().role(Role.USER).build()));
        assertEquals(86_400_000L, jwt.getExpiryMs(User.builder().role(Role.ADMIN).build()));
    }
}
