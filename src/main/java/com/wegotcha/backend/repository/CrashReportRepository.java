package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.CrashReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

public interface CrashReportRepository extends JpaRepository<CrashReport, Long> {
    boolean existsByFingerprint(String fingerprint);

    Page<CrashReport> findAllByOrderByLastSeenAtDesc(Pageable page);

    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO crash_reports (fingerprint, source, version, place, message, stack, seen_count, first_seen_at, last_seen_at)
        VALUES (:fingerprint, :source, :version, :place, :message, :stack, 1, :now, :now)
        ON CONFLICT (fingerprint) DO UPDATE SET seen_count = crash_reports.seen_count + 1,
            version = EXCLUDED.version, stack = EXCLUDED.stack, last_seen_at = EXCLUDED.last_seen_at""")
    void add(@Param("fingerprint") String fingerprint, @Param("source") String source, @Param("version") String version,
             @Param("place") String place, @Param("message") String message, @Param("stack") String stack, @Param("now") LocalDateTime now);

    @Transactional
    @Modifying
    @Query("DELETE FROM CrashReport c WHERE c.lastSeenAt < :before")
    void deleteNotSeenSince(@Param("before") LocalDateTime before);
}
