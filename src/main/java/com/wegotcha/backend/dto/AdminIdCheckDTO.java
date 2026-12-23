package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.IdCheckStatus;
import com.wegotcha.backend.domain.IdType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record AdminIdCheckDTO(Long id, Long userId, String userName, IdCheckStatus status, IdType idType, String idNumber,
                              LocalDate birthDate, String reason, LocalDateTime createdAt, LocalDateTime reviewedAt,
                              boolean hasPhotos, List<Match> matches) {
    /** Another account that looks like the same person. */
    public record Match(Long userId, String userName, IdType idType, boolean sameId, boolean samePerson, boolean banned,
                        LocalDateTime accountDeletedAt, boolean bonusGiven) {}
}
