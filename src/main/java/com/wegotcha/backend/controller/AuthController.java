package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.UserMapper;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.security.JwtService;
import com.wegotcha.backend.service.GigCoinLedgerService;
import com.wegotcha.backend.service.SystemSettingsService;
import com.wegotcha.backend.domain.TransactionType;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final SystemSettingsService systemSettingsService;
    private final GigCoinLedgerService gigCoinLedgerService;
    private final com.wegotcha.backend.common.LoginThrottle loginThrottle;

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        loginThrottle.checkAllowed(req.getEmail());
        User u = userRepository.findByEmail(req.getEmail()).orElse(null);
        // A deleted or suspended account keeps its row but must never get a new token.
        if (u != null && Boolean.FALSE.equals(u.getEnabled())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "This account is not active");
        }
        if (u == null || !passwordEncoder.matches(req.getPassword(), u.getPassword())) {
            loginThrottle.recordFailure(req.getEmail());
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "invalid credentials");
        }
        loginThrottle.clear(req.getEmail());
        return build(u);
    }

    @PostMapping("/register")
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        if (userRepository.existsByEmail(req.getEmail())) throw new ResponseStatusException(HttpStatus.CONFLICT, "email exists");
        if (req.getPhone() != null && !req.getPhone().isBlank() && userRepository.existsByPhone(req.getPhone().trim())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Phone number is already registered");
        if (!com.wegotcha.backend.common.LegalConstants.CURRENT_LEGAL_VERSION.equals(req.getAcceptedTermsVersion())
                && !com.wegotcha.backend.common.LegalConstants.PREVIOUS_LEGAL_VERSION.equals(req.getAcceptedTermsVersion())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "You must accept the current Terms and Privacy Policy");
        }
        if (req.getBirthDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter your birth date. If you do not see it, update your app.");
        }
        if (req.getBirthDate().isAfter(com.wegotcha.backend.common.ManilaTime.today().minusYears(18))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You must be 18 or older to use wegotcha.");
        }
        int freeCoins = systemSettingsService.getNewAccountFreeGigCoins();
        User u = User.builder().email(req.getEmail()).password(passwordEncoder.encode(req.getPassword()))
            .firstName(req.getFirstName()).lastName(req.getLastName()).phone(req.getPhone())
            .barangay(req.getBarangay()).city(req.getCity())
            .acceptedTermsVersion(req.getAcceptedTermsVersion())
            .acceptedTermsAt(com.wegotcha.backend.common.ManilaTime.now())
            .gigCoins(freeCoins).build();
        userRepository.save(u);
        gigCoinLedgerService.creditUser(u, freeCoins, TransactionType.SIGNUP_BONUS,
            "Welcome bonus: " + freeCoins + " free GigCoins", null, "system");
        return build(u);
    }

    @PostMapping("/forgot-password")
    public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest req) {
        // No reset flow exists yet; 501 tells the client the truth instead of faking success.
        throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
            "Password reset is not available yet. Contact support to reset your password.");
    }

    private AuthResponse build(User u) {
        return AuthResponse.builder().accessToken(jwtService.issue(u)).tokenType("Bearer")
            .expiresIn(jwtService.getExpiryMs()).user(UserMapper.toDto(u)).build();
    }
}