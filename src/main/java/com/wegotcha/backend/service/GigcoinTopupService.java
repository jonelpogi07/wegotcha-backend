package com.wegotcha.backend.service;

import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.GigcoinTopupRequest;
import com.wegotcha.backend.domain.NotificationType;
import com.wegotcha.backend.domain.TopupStatus;
import com.wegotcha.backend.domain.TransactionType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.AdminTopupRequestDTO;
import com.wegotcha.backend.dto.CreateTopupRequest;
import com.wegotcha.backend.dto.TopupRequestDTO;
import com.wegotcha.backend.repository.GigcoinTopupRequestRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@Service
@RequiredArgsConstructor
public class GigcoinTopupService {
    private final GigcoinTopupRequestRepository topupRepo;
    private final UserRepository userRepo;
    private final GigCoinLedgerService ledger;
    private final SystemSettingsService settingsService;
    private final com.wegotcha.backend.common.CurrentUser currentUser;
    private final NotificationService notifications;
    @Transactional
    public TopupRequestDTO create(CreateTopupRequest request) {
        User user = currentUser.requireNonAdmin();
        // Numbers only, so the same payment typed with spaces or dashes is still the same payment.
        String referenceNumber = request.getReferenceNumber() != null ? request.getReferenceNumber().replaceAll("\\D", "") : "";
        if (referenceNumber.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the GCash reference number");

        // One GCash reference is one real payment; it must not fund a second account.
        boolean duplicate = topupRepo.existsByReferenceNumberAndStatusIn(
            referenceNumber, List.of(TopupStatus.PENDING, TopupStatus.APPROVED));
        if (duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "A top-up with reference number \"" + referenceNumber + "\" is already pending or approved.");
        }

        // The client sends amountPhp; the credited GigCoins are priced by the server.
        int gigcoinsAmount = Math.multiplyExact(request.getAmountPhp(), settingsService.getGcashGigCoinsPerPhp());
        UploadUrl.requireUploadUrl(request.getProofUrl(), false);
        GigcoinTopupRequest topup = GigcoinTopupRequest.builder()
            .user(user)
            .gigcoinsAmount(gigcoinsAmount)
            .amountPhp(request.getAmountPhp())
            .paymentMethod(GigcoinTopupRequest.DEFAULT_PAYMENT_METHOD)
            .referenceNumber(referenceNumber)
            .proofUrl(request.getProofUrl())
            .status(TopupStatus.PENDING)
            .build();
        topup = topupRepo.save(topup);
        return toDto(topup);
    }

    @Transactional(readOnly = true)
    public List<TopupRequestDTO> mine() {
        User user = currentUser.requireNonAdmin();
        return topupRepo.findByUserIdOrderByCreatedAtDesc(user.getId(), PageRequest.of(0, 50)).stream()
            .map(this::toDto)
            .toList();
    }

    @Transactional(readOnly = true)
    public Page<AdminTopupRequestDTO> adminList(String status, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        Page<GigcoinTopupRequest> pageResult;
        TopupStatus filter = parseStatus(status);
        if (filter == null) {
            pageResult = topupRepo.findAll(pageable);
        } else {
            pageResult = topupRepo.findByStatus(filter, pageable);
        }
        return pageResult.map(this::toAdminDto);
    }

    @Transactional
    public TopupRequestDTO approve(Long id) {
        User admin = currentUser.get();
        GigcoinTopupRequest topup = topupRepo.findByIdForUpdate(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Top-up request not found"));

        if (topup.getStatus() == TopupStatus.APPROVED) {
            return toDto(topup); // idempotent: never double-credit
        }
        if (topup.getStatus() == TopupStatus.REJECTED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Top-up request is already rejected and cannot be approved.");
        }

        topup.setStatus(TopupStatus.APPROVED);
        topup.setReviewedAt(ManilaTime.now());
        topup.setReviewedByUserId(admin.getId());

        User target = userRepo.findByIdForUpdate(topup.getUser().getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Top-up user not found"));
        ledger.creditUser(target, topup.getGigcoinsAmount(),
            TransactionType.GCASH_TOPUP,
            "GCash GigCoin top-up #" + topup.getId() + " (" + topup.getAmountPhp() + " PHP)",
            null, admin.getEmail());
        notifications.notify(target, null, NotificationType.WALLET, "Top-up approved",
            topup.getGigcoinsAmount() + " GigCoins were added to your wallet.", "/top-up", "topup-approved:" + topup.getId());
        return toDto(topupRepo.save(topup));
    }

    @Transactional
    public TopupRequestDTO reject(Long id, String note) {
        User admin = currentUser.get();
        GigcoinTopupRequest topup = topupRepo.findByIdForUpdate(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Top-up request not found"));

        if (topup.getStatus() != TopupStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Only pending top-up requests can be rejected (current: " + topup.getStatus() + ").");
        }

        topup.setStatus(TopupStatus.REJECTED);
        topup.setAdminNote(note != null && !note.isBlank() ? note.trim() : null);
        topup.setReviewedAt(ManilaTime.now());
        topup.setReviewedByUserId(admin.getId());
        notifications.notify(topup.getUser(), null, NotificationType.WALLET, "Top-up rejected",
            "Your top-up request was rejected." + (topup.getAdminNote() != null ? " Note: " + topup.getAdminNote() : ""),
            "/top-up", "topup-rejected:" + topup.getId());
        return toDto(topupRepo.save(topup));
    }

    private TopupRequestDTO toDto(GigcoinTopupRequest t) {
        return TopupRequestDTO.builder()
            .id(t.getId())
            .userId(t.getUser() != null ? t.getUser().getId() : null)
            .gigcoinsAmount(t.getGigcoinsAmount())
            .amountPhp(t.getAmountPhp())
            .paymentMethod(t.getPaymentMethod())
            .referenceNumber(t.getReferenceNumber())
            .proofUrl(t.getProofUrl())
            .status(t.getStatus())
            .adminNote(t.getAdminNote())
            .createdAt(t.getCreatedAt())
            .reviewedAt(t.getReviewedAt())
            .build();
    }

    private AdminTopupRequestDTO toAdminDto(GigcoinTopupRequest t) {
        User user = t.getUser();
        User reviewedBy = t.getReviewedBy();
        return AdminTopupRequestDTO.builder()
            .id(t.getId())
            .userId(user != null ? user.getId() : null)
            .userName(fullName(user))
            .userEmail(user != null ? user.getEmail() : null)
            .userPhone(user != null ? user.getPhone() : null)
            .gigcoinsAmount(t.getGigcoinsAmount())
            .amountPhp(t.getAmountPhp())
            .paymentMethod(t.getPaymentMethod())
            .referenceNumber(t.getReferenceNumber())
            .proofUrl(t.getProofUrl())
            .status(t.getStatus())
            .adminNote(t.getAdminNote())
            .reviewedByName(reviewedBy != null ? fullName(reviewedBy) : null)
            .createdAt(t.getCreatedAt())
            .reviewedAt(t.getReviewedAt())
            .build();
    }

    private static TopupStatus parseStatus(String status) {
        if (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status.trim())) {
            return null;
        }
        try {
            return TopupStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid top-up status");
        }
    }

    private static String fullName(User u) {
        if (u == null) return null;
        String first = u.getFirstName() != null ? u.getFirstName() : "";
        String last = u.getLastName() != null ? u.getLastName() : "";
        return (first + " " + last).trim();
    }
}
