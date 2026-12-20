package com.wegotcha.backend.seed;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import com.wegotcha.backend.service.SystemSettingsService;

@Component
@org.springframework.context.annotation.Profile("dev")
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DataSeeder.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SystemSettingsService systemSettingsService;

    @org.springframework.beans.factory.annotation.Value("${app.seed.admin-email:}")
    private String adminEmail;
    @org.springframework.beans.factory.annotation.Value("${app.seed.admin-password:}")
    private String adminPassword;

    @Override
    public void run(String... args) {
        systemSettingsService.getOrCreate();
        if (adminEmail.isBlank() || adminPassword.isBlank()) {
            log.info("No seed admin configured (app.seed.admin-email / app.seed.admin-password); skipping.");
            return;
        }
        if (userRepository.findByEmail(adminEmail).isPresent()) return; // never re-promote an existing account
        userRepository.save(User.builder()
            .email(adminEmail)
            .password(passwordEncoder.encode(adminPassword))
            .firstName("Admin")
            .lastName("User")
            .gigCoins(100)
            .role(Role.ADMIN)
            .enabled(true)
            .build());
    }
}