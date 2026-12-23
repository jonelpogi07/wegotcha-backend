package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.ArrivalCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ArrivalCodeRepository extends JpaRepository<ArrivalCode, Long> {
    /** Two screens opening the code at once must end up with the same PIN. */
    @Modifying
    @Query(value = "INSERT INTO arrival_codes (kind, ref_id, pin) VALUES (:kind, :refId, :pin) ON CONFLICT (kind, ref_id) DO NOTHING",
            nativeQuery = true)
    void createIfMissing(@Param("kind") String kind, @Param("refId") Long refId, @Param("pin") String pin);

    Optional<ArrivalCode> findByKindAndRefId(ArrivalCode.Kind kind, Long refId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ArrivalCode c WHERE c.kind = :kind AND c.refId = :refId")
    Optional<ArrivalCode> findForUpdate(@Param("kind") ArrivalCode.Kind kind, @Param("refId") Long refId);
}
