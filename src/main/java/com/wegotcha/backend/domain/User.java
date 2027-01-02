package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Entity
@org.hibernate.annotations.DynamicUpdate // a profile save must not write an old GigCoin balance back
@Table(name = "users", indexes = {
        @Index(name = "idx_user_location", columnList = "barangay,city")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(unique = true, nullable = false)
    private String email;
    @Column(nullable = false)
    private String password;
    /** False for someone who joined with Google and never chose a password. */
    @Column(nullable = false)
    @Builder.Default
    private Boolean hasPassword = true;
    /** Google's own id for this person; it stays the same when their email changes. */
    @Column(unique = true)
    private String googleSub;
    private String firstName;
    private String lastName;
    @Column(unique = true)
    private String phone;
    private String barangay;
    private String city;
    private Double homeLat;
    private Double homeLng;
    /** Where people pay this person. Private: shown only to someone who has to pay them now. */
    @Column(length = 100)
    private String gcashAccountName;
    @Column(length = 20)
    private String gcashNumber;
    @Column(length = 1000)
    private String gcashQrUrl;
    @Column(columnDefinition = "TEXT")
    private String profileImage;
    private String bio;
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private Role role = Role.USER;
    @Builder.Default
    private Boolean enabled = true;
    @Builder.Default
    private Integer gigCoins = 0;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();

    private String viberNumber;
    private String whatsappNumber;
    private String messengerUsername;
    /** A username, or a mobile number that starts with 09. */
    private String telegram;

    @Enumerated(EnumType.STRING)
    private GigsterRateType rateType;

    @ElementCollection
    @CollectionTable(name = "user_available_days", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "day")
    @org.hibernate.annotations.BatchSize(size = 100)
    private List<String> availableDays;

    @Builder.Default
    private Integer completedGigs = 0;
    private Boolean isNegotiable;
    private Boolean phoneVerified;
    /** Off = nobody sees that this person is active. */
    @Column(nullable = false)
    @Builder.Default
    private Boolean showActive = true;
    /** Written at most every 10 minutes; the exact time is in Presence while the server runs. */
    private LocalDateTime lastSeenAt;
    /** Two confirmed no-shows: no new work, posts, bookings or orders until then. Running work goes on. */
    private LocalDateTime pausedUntil;
    /** When they deleted the account; the rest of their data is erased 30 days later. */
    private LocalDateTime deletedAt;
    private LocalDateTime dataErasedAt;
    /** When an admin approved their ID; null means they cannot earn yet. */
    private LocalDateTime idVerifiedAt;

    @Builder.Default
    private Double ratingAverage = 0.0;
    @Builder.Default
    private Integer ratingCount = 0;

    /** Bumped to invalidate every JWT already issued to this user. */
    @Builder.Default
    private Integer tokenVersion = 0;
    private LocalDateTime passwordChangedAt;

    /** Terms/Privacy version the user accepted; null for accounts created before consent tracking. */
    private String acceptedTermsVersion;
    private LocalDateTime acceptedTermsAt;

    public boolean hasGcash() {
        return gcashAccountName != null && gcashNumber != null && gcashQrUrl != null;
    }
}