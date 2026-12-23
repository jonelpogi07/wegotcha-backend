package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** An ID and selfie sent for review before someone can earn. Photos are private Cloudinary ids, never links. */
@Entity
@Table(name = "id_checks")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class IdCheck {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    @Builder.Default
    private IdCheckStatus status = IdCheckStatus.PENDING;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IdType idType;
    @Column(length = 40)
    private String idNumber;
    private LocalDate birthDate;
    private String idPhoto;
    private String selfiePhoto;
    /** Keyed code of the ID number; the number itself is cleared after the decision. */
    @Column(length = 64)
    private String idCode;
    /** Keyed code of the name and birth date. */
    @Column(length = 64)
    private String personCode;
    @Column(length = 300)
    private String reason;
    @Builder.Default
    @Column(nullable = false)
    private Boolean bonusGiven = false;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    @Builder.Default
    @Column(nullable = false)
    private LocalDateTime createdAt = ManilaTime.now();
    private LocalDateTime accountDeletedAt;

    /** Drops what is only needed while an admin is looking. */
    public void clearPersonalData() {
        idNumber = null;
        birthDate = null;
    }
}
