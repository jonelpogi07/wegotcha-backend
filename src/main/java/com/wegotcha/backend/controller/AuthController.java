package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.UserMapper;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.security.JwtService;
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
    private final com.wegotcha.backend.common.LoginThrottle loginThrottle;
    private final com.wegotcha.backend.service.EmailCodeService emailCodes;
    private final com.wegotcha.backend.service.PasswordService passwords;
    private final com.wegotcha.backend.service.GoogleLoginService google;

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        loginThrottle.checkAllowed(req.getEmail());
        User u = userRepository.findFirstByEmailIgnoreCase(req.getEmail()).orElse(null);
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

    @PostMapping("/email-code")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void emailCode(@Valid @RequestBody EmailCodeRequest req) {
        emailCodes.request(req.email());
    }

    @PostMapping("/register")
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        if (userRepository.existsByEmailIgnoreCase(req.getEmail())) throw new ResponseStatusException(HttpStatus.CONFLICT, "email exists");
        // Older apps still send it here; newer ones ask at the first order.
        String phone = com.wegotcha.backend.service.PhoneCheckService.normalize(req.getPhone());
        if (phone != null && userRepository.existsByPhone(phone)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Phone number is already registered");
        com.wegotcha.backend.common.LegalConstants.requireAccepted(req.getAcceptedTermsVersion());
        if (req.getBirthDate() == null && !Boolean.TRUE.equals(req.getAdult())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Confirm that you are 18 or older.");
        }
        if (req.getBirthDate() != null && req.getBirthDate().isAfter(com.wegotcha.backend.common.ManilaTime.today().minusYears(18))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You must be 18 or older to use wegotcha.");
        }
        com.wegotcha.backend.common.EasyPasswords.require(req.getPassword(), req.getFirstName(), req.getLastName(),
            req.getFirstName() + " " + req.getLastName(), req.getEmail());
        emailCodes.consume(req.getEmail(), req.getEmailCode()); // last, so another mistake does not use up the code
        User u = User.builder().email(req.getEmail()).password(passwordEncoder.encode(req.getPassword()))
            .firstName(req.getFirstName()).lastName(req.getLastName()).phone(phone)
            .barangay(req.getBarangay()).city(req.getCity())
            .acceptedTermsVersion(req.getAcceptedTermsVersion())
            .acceptedTermsAt(com.wegotcha.backend.common.ManilaTime.now())
            .gigCoins(0).build(); // free GigCoins come with the approved ID
        userRepository.save(u);
        return build(u);
    }

    @PostMapping("/google")
    public GoogleLoginResponse google(@Valid @RequestBody GoogleLoginRequest req) {
        var r = google.login(req);
        return new GoogleLoginResponse(r.status(), r.user() == null ? null : build(r.user()),
            r.google().email(), r.google().firstName(), r.google().lastName());
    }

    @PostMapping("/forgot-password")
    public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest req) {
        emailCodes.requestReset(req.getEmail());
    }

    @PostMapping("/reset-password")
    public AuthResponse resetPassword(@Valid @RequestBody ResetPasswordRequest req) {
        return build(passwords.resetByCode(req.email(), req.code(), req.password()));
    }

    private AuthResponse build(User u) {
        return AuthResponse.builder().accessToken(jwtService.issue(u)).tokenType("Bearer")
            .expiresIn(jwtService.getExpiryMs(u)).user(UserMapper.toDto(u)).build();
    }
}