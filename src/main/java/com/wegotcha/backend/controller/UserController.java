package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.common.ContactHandle;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.LegalConstants;
import com.wegotcha.backend.service.AccountDeletionService;
import com.wegotcha.backend.service.AccountExportService;
import org.springframework.http.ResponseEntity;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.GigsterService;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.domain.Review;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.GigsterServiceMapper;
import com.wegotcha.backend.mapper.UserMapper;
import com.wegotcha.backend.repository.GigsterServiceRepository;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.repository.ReviewRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {
    /** Besides the main picture. */
    static final int MAX_WORK_PHOTOS = 5;

    private final com.wegotcha.backend.service.OpenFees openFees;
    private final CurrentUser currentUser;
    private final UserRepository userRepository;
    private final ReviewRepository reviewRepository;
    private final GigsterServiceRepository gigsterServiceRepository;
    private final AccountExportService accountExportService;
    private final AccountDeletionService accountDeletionService;
    private final com.wegotcha.backend.service.BlockService blockService;
    private final com.wegotcha.backend.service.NotificationService notifications;
    private final com.wegotcha.backend.service.EmailSender emails;
    private final org.springframework.context.ApplicationEventPublisher publisher;

    @GetMapping("/me")
    public UserDTO me() { return toMeDto(currentUser.get()); }

    @PutMapping("/me/location")
    public UserDTO updateMyLocation(@RequestBody UpdateLocationRequest req) {
        GeoUtil.requireValidPin(req.getLat(), req.getLng(), true);
        User u = currentUser.get();
        u.setHomeLat(req.getLat());
        u.setHomeLng(req.getLng());
        userRepository.save(u);
        return toMeDto(u);
    }

    @PutMapping("/me")
    public UserDTO update(@RequestBody UpdateUserRequest req) {
        User u = currentUser.get();
        if (u.getIdVerifiedAt() != null && (nameChanged(req.getFirstName(), u.getFirstName()) || nameChanged(req.getLastName(), u.getLastName()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Your name was checked against your ID. Contact support to change it.");
        }
        for (String s : new String[]{req.getFirstName(), req.getLastName(), req.getBarangay(), req.getCity()}) {
            if (s != null && s.length() > 100) throw badRequest("Names and places must be 100 characters or fewer");
        }
        if (req.getBio() != null && req.getBio().length() > 2000) throw badRequest("About me must be 2,000 characters or fewer");
        if (req.getFirstName() != null) {
            String trimmed = req.getFirstName().trim();
            if (trimmed.isEmpty()) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "First name is required");
            }
            u.setFirstName(trimmed);
        }
        if (req.getLastName() != null) u.setLastName(req.getLastName().trim());
        // phone is immutable after registration
        String oldImage = u.getProfileImage();
        if (req.getBarangay() != null) u.setBarangay(req.getBarangay());
        if (req.getCity() != null) u.setCity(req.getCity());
        if (req.getProfileImage() != null) {
            if (req.getProfileImage().startsWith("data:image/")) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Base64 images not allowed");
            }
            UploadUrl.requireUploadUrl(req.getProfileImage(), false);
            u.setProfileImage(req.getProfileImage());
        }
        if (req.getBio() != null) u.setBio(req.getBio());
        if (req.getViberNumber() != null) u.setViberNumber(ContactHandle.mobile(req.getViberNumber(), "Viber"));
        if (req.getWhatsappNumber() != null) u.setWhatsappNumber(ContactHandle.mobile(req.getWhatsappNumber(), "WhatsApp"));
        if (req.getMessengerUsername() != null) u.setMessengerUsername(ContactHandle.messenger(req.getMessengerUsername()));
        if (req.getTelegram() != null) u.setTelegram(ContactHandle.telegram(req.getTelegram()));
        // Skills are derived from the gigster's services; the legacy request field is ignored.
        if (req.getAvailableDays() != null) u.setAvailableDays(req.getAvailableDays());
        if (req.getRateType() != null) u.setRateType(req.getRateType());
        if (req.getIsNegotiable() != null) u.setIsNegotiable(req.getIsNegotiable());
        if (req.getShowActive() != null) u.setShowActive(req.getShowActive());
        userRepository.save(u);
        if (!java.util.Objects.equals(oldImage, u.getProfileImage())) {
            publisher.publishEvent(new com.wegotcha.backend.service.PhotosReplacedEvent(u.getId(),
                com.wegotcha.backend.domain.PhotoUpload.Kind.PROFILE, oldImage == null ? List.of() : List.of(oldImage)));
        }
        return toMeDto(u);
    }

    /** One GCash account for every way this person earns. It can be replaced but not removed, so a payer always has one to use. */
    @PutMapping("/me/gcash")
    public UserDTO updateGcash(@RequestBody UpdateGcashRequest req) {
        User u = currentUser.requireNonAdmin();
        String name = req.getAccountName() == null ? "" : req.getAccountName().trim();
        String number = (req.getNumber() == null ? "" : req.getNumber()).replaceAll("[\\s()-]", "").replaceFirst("^\\+?63", "0");
        if (name.isEmpty() || name.length() > 100) throw badRequest("Enter the name on your GCash account");
        if (!number.matches("09\\d{9}")) throw badRequest("Enter an 11-digit GCash number that starts with 09");
        if (req.getQrUrl() == null || req.getQrUrl().isBlank()) throw badRequest("Add your GCash QR code");
        UploadUrl.requireUploadUrl(req.getQrUrl(), true);
        u.setGcashAccountName(name);
        boolean changed = u.getGcashNumber() != null && !(u.getGcashNumber().equals(number) && req.getQrUrl().equals(u.getGcashQrUrl()));
        u.setGcashNumber(number);
        u.setGcashQrUrl(req.getQrUrl());
        userRepository.save(u);
        if (changed) { // someone else holding this login could send the payments to themselves
            String end = number.substring(7);
            notifications.notify(u, null, com.wegotcha.backend.domain.NotificationType.ACCOUNT, "Your GCash details were changed",
                "Payments to you now use the number ending in " + end + " and the QR code you saved. If this was not you, change your password now.", "/profile/gcash", null);
            emails.sendNotice(u.getEmail(), "Your wegotcha GCash details were changed",
                "Payments to you now use the GCash number ending in " + end + " and the QR code saved with it.\n\nIf this was not you, open wegotcha, change your password and put your own number and QR code back.");
        }
        return toMeDto(u);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    /** Accents, spaces and capital letters may still be fixed. */
    private static boolean nameChanged(String next, String current) {
        return next != null && !com.wegotcha.backend.service.IdCheckService.letters(next).equals(com.wegotcha.backend.service.IdCheckService.letters(current));
    }

    /** Records the user's acceptance of the current Terms and Privacy version. */
    @PostMapping("/me/accept-terms")
    public UserDTO acceptTerms(@RequestBody AcceptTermsRequest req) {
        if (req == null || !LegalConstants.CURRENT_LEGAL_VERSION.equals(req.getVersion())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "You must accept the current Terms and Privacy Policy");
        }
        User u = currentUser.get();
        u.setAcceptedTermsVersion(LegalConstants.CURRENT_LEGAL_VERSION);
        u.setAcceptedTermsAt(ManilaTime.now());
        userRepository.save(u);
        return toMeDto(u);
    }

    /** Download of everything the account holds, as a JSON attachment. */
    @GetMapping("/me/export")
    public ResponseEntity<java.util.Map<String, Object>> exportMyData() {
        return ResponseEntity.ok()
            .header("Content-Disposition", "attachment; filename=\"my-data.json\"")
            .body(accountExportService.export(currentUser.get()));
    }

    /** Irreversible: anonymizes the account and signs out every device. */
    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMyAccount(@RequestBody DeleteAccountRequest req) {
        if (req != null && req.getGoogleIdToken() != null) {
            accountDeletionService.deleteWithGoogle(currentUser.get(), req.getGoogleIdToken(), req.isForfeitGigCoins());
            return;
        }
        accountDeletionService.delete(currentUser.get(), req != null ? req.getPassword() : null,
            req != null && req.isForfeitGigCoins());
    }

    @GetMapping("/me/gigster-services")
    public List<GigsterServiceDTO> myGigsterServices() {
        return gigsterServiceRepository.findByOwnerIdOrderBySortOrderAscIdAsc(currentUser.requireNonAdmin().getId())
            .stream().map(GigsterServiceMapper::toDto).toList();
    }

    @PostMapping("/me/gigster-services")
    @Transactional
    public GigsterServiceDTO addGigsterService(@Valid @RequestBody GigsterServiceRequest req) {
        User owner = currentUser.requireNonAdmin();
        CurrentUser.requireIdVerified(owner);
        if (req.getSkill() == com.wegotcha.backend.domain.JobCategory.ERRANDS_DELIVERY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, JobController.ERRANDS_MSG);
        }
        UploadUrl.requireUploadUrl(req.getImage(), false);
        GigsterService service = GigsterService.builder()
            .owner(owner)
            .name(req.getName().trim())
            .skill(req.getSkill())
            .description(req.getDescription())
            .image(req.getImage())
            .photos(UploadUrl.requirePhotos(req.getPhotos(), MAX_WORK_PHOTOS))
            .rate(req.getRate())
            .estimatedDuration(req.getEstimatedDuration())
            .isActive(req.getIsActive() != null ? req.getIsActive() : true)
            .sortOrder(req.getSortOrder() != null ? req.getSortOrder() : 0)
            .build();
        return GigsterServiceMapper.toDto(gigsterServiceRepository.save(service));
    }

    @PutMapping("/me/gigster-services/{id}")
    @Transactional
    public GigsterServiceDTO updateGigsterService(@PathVariable Long id, @Valid @RequestBody GigsterServiceRequest req) {
        User owner = currentUser.requireNonAdmin();
        if (req.getSkill() == com.wegotcha.backend.domain.JobCategory.ERRANDS_DELIVERY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, JobController.ERRANDS_MSG);
        }
        GigsterService service = gigsterServiceRepository
            .findByIdAndOwnerId(id, owner.getId()).orElseThrow();
        service.setName(req.getName().trim());
        service.setSkill(req.getSkill());
        service.setDescription(req.getDescription());
        UploadUrl.requireUploadUrl(req.getImage(), false);
        service.setImage(req.getImage());
        List<String> photos = UploadUrl.requirePhotos(req.getPhotos(), MAX_WORK_PHOTOS);
        if (photos != null) service.setPhotos(photos);
        service.setRate(req.getRate());
        service.setEstimatedDuration(req.getEstimatedDuration());
        if (req.getIsActive() != null) service.setIsActive(req.getIsActive());
        if (req.getSortOrder() != null) service.setSortOrder(req.getSortOrder());
        service.setUpdatedAt(ManilaTime.now());
        return GigsterServiceMapper.toDto(gigsterServiceRepository.save(service));
    }

    @DeleteMapping("/me/gigster-services/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGigsterService(@PathVariable Long id) {
        GigsterService service = gigsterServiceRepository
            .findByIdAndOwnerId(id, currentUser.requireNonAdmin().getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        gigsterServiceRepository.delete(service);
    }

    private UserDTO toDto(User u) {
        UserDTO dto = UserMapper.toDto(u);
        dto.setSkills(GigsterServiceMapper.skillNames(
            gigsterServiceRepository.findByOwnerIdOrderBySortOrderAscIdAsc(u.getId())));
        return dto;
    }

    // Home pin and GCash are private: only /me responses go through here.
    private UserDTO toMeDto(User u) {
        UserDTO dto = toDto(u);
        dto.setOwedGigCoins(openFees.owed(u.getId()));
        dto.setHomeLat(u.getHomeLat());
        dto.setHomeLng(u.getHomeLng());
        dto.setGcashAccountName(u.getGcashAccountName());
        dto.setGcashNumber(u.getGcashNumber());
        dto.setGcashQrUrl(u.getGcashQrUrl());
        return dto;
    }

    @GetMapping("/{id}")
    public Object byId(@PathVariable Long id) {
        User user = userRepository.findById(id).orElseThrow();
        User viewer = currentUser.getOrNull();
        blockService.hideIfBlocked(viewer, user.getId());
        boolean viewerIsAdmin = viewer != null && viewer.getRole() == com.wegotcha.backend.domain.Role.ADMIN;
        // Admin accounts have no public marketplace profile.
        if (user.getRole() == com.wegotcha.backend.domain.Role.ADMIN && !viewerIsAdmin) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        }
        boolean privileged = viewerIsAdmin || (viewer != null && viewer.getId().equals(user.getId()));
        // Contact details (email/phone/Viber/WhatsApp/Messenger/Telegram) are only for the owner and admins.
        return privileged ? toDto(user) : UserMapper.toSummary(user);
    }

    @GetMapping("/{id}/reviews")
    public Page<ReviewDTO> reviewsByUser(@PathVariable Long id,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size) {
        blockService.hideIfBlocked(currentUser.getOrNull(), id);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(size, 50));
        return reviewRepository.findPersonal(id, pageable).map(this::toReviewDto);
    }

    private ReviewDTO toReviewDto(Review r) {
        User u = r.getReviewer();
        UserSummaryDTO reviewer = UserMapper.toSummary(u);

        return ReviewDTO.builder().id(r.getId()).workType(r.getWorkType()).workId(r.getWorkId()).reviewer(reviewer)
            .revieweeId(r.getRevieweeId()).rating(r.getRating()).comment(r.getComment()).photos(r.getPhotos()).createdAt(r.getCreatedAt()).build();
    }
}
