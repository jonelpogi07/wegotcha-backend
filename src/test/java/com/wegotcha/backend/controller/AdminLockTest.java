package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Real logins through the real security rules: admins get in, others do not. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminLockTest {
    @Autowired MockMvc http;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;

    private int status(Role role, String path) throws Exception {
        User u = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@lock.test").password("x").firstName("A").lastName("B").role(role).build());
        return http.perform(get(path).header("Authorization", "Bearer " + jwt.issue(u))).andReturn().getResponse().getStatus();
    }

    @Test
    void onlyAdminsReachAdminAddresses() throws Exception {
        for (String path : new String[]{"/api/v1/admin/overview", "/api/v1/admin/settings", "/api/v1/admin/reports", "/api/v1/admin/topups"}) {
            assertEquals(200, status(Role.ADMIN, path), path);
            assertEquals(403, status(Role.USER, path), path);
        }
        assertEquals(403, status(Role.USER, "/api/v1/admin/not-there")); // the lock itself, not each method's own check
        assertEquals(200, status(Role.USER, "/api/v1/users/me"));
    }
}
