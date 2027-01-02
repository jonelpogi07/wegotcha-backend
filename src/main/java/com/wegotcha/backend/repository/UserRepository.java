package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;

public interface UserRepository extends JpaRepository<User, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :userId")
    Optional<User> findByIdForUpdate(@Param("userId") Long userId);

    /** Adds to the balance in one step, so two changes at once are both kept. 0 when the balance would go below zero. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query("UPDATE User u SET u.gigCoins = COALESCE(u.gigCoins, 0) + :change WHERE u.id = :userId AND COALESCE(u.gigCoins, 0) + :change >= 0")
    int changeGigCoins(@Param("userId") Long userId, @Param("change") int change);

    /** The balance in the database; an already loaded User may hold an older one. */
    @Query("SELECT COALESCE(u.gigCoins, 0) FROM User u WHERE u.id = :userId")
    int gigCoinsOf(@Param("userId") Long userId);

    Optional<User> findByEmail(String email);
    Optional<User> findFirstByEmailIgnoreCase(String email);
    Optional<User> findByGoogleSub(String googleSub);
    boolean existsByPhone(String phone);
    boolean existsByPhoneAndIdNot(String phone, Long id);
    boolean existsByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);

    List<User> findByRole(Role role);

    long countByEnabledTrue();
    long countByEnabledFalse();
    long countByGigCoinsGreaterThan(Integer gigCoins);

    @Query("SELECT COUNT(u) FROM User u WHERE COALESCE(u.gigCoins, 0) = 0")
    long countUsersWithZeroGigCoins();

    @Query("SELECT COALESCE(SUM(u.gigCoins), 0) FROM User u")
    Long sumGigCoins();

    @Query("SELECT u.barangay, u.city, COUNT(u) FROM User u " +
           "WHERE u.barangay IS NOT NULL AND u.barangay <> '' " +
           "GROUP BY u.barangay, u.city ORDER BY COUNT(u) DESC")
    List<Object[]> topBarangayUserCounts();

    @Query("SELECT u FROM User u WHERE " +
           "(:q = '' OR LOCATE(LOWER(:q), LOWER(u.email)) > 0 " +
           "  OR LOCATE(LOWER(:q), LOWER(CONCAT(COALESCE(u.firstName, ''), ' ', COALESCE(u.lastName, '')))) > 0 " +
           "  OR LOCATE(LOWER(:q), LOWER(TRIM(u.barangay))) > 0 " +
           "  OR LOCATE(LOWER(:q), LOWER(TRIM(u.city))) > 0) " +
           "AND (:hasRole = false OR u.role = :role) " +
           "AND (:hasEnabled = false OR u.enabled = :enabled) " +
           "AND (:activity = 'ALL' " +
           "  OR (:activity = 'CLIENTS' AND u.role = com.wegotcha.backend.domain.Role.USER " +
           "      AND EXISTS (SELECT j.id FROM JobPost j WHERE j.poster.id = u.id)) " +
           "  OR (:activity = 'GIGSTERS' AND u.role = com.wegotcha.backend.domain.Role.USER " +
           "      AND (EXISTS (SELECT a.id FROM Application a WHERE a.applicant.id = u.id) " +
           "      OR COALESCE(u.completedGigs, 0) > 0))) " +
           "AND (:hasGigCoins = false OR u.gigCoins > 0) " +
           "AND (:zeroGigCoins = false OR COALESCE(u.gigCoins, 0) = 0) " +
           "AND (:hasStartDate = false OR u.createdAt >= :startDate) " +
           "AND (:hasEndDate = false OR u.createdAt < :endDate) " +
           "AND (:hasTimeStart = false OR function('to_char', u.createdAt, 'HH24MISS.US') >= :timeStartKey) " +
           "AND (:hasTimeEnd = false OR " +
           "  (:timeEndInclusive = true AND function('to_char', u.createdAt, 'HH24MISS.US') <= :timeEndKey) " +
           "  OR (:timeEndInclusive = false AND function('to_char', u.createdAt, 'HH24MISS.US') < :timeEndKey))")
    Page<User> searchAllForAdmin(@Param("q") String q,
                                 @Param("hasRole") boolean hasRole,
                                 @Param("role") Role role,
                                 @Param("hasEnabled") boolean hasEnabled,
                                 @Param("enabled") Boolean enabled,
                                 @Param("activity") String activity,
                                 @Param("hasGigCoins") boolean hasGigCoins,
                                 @Param("zeroGigCoins") boolean zeroGigCoins,
                                 @Param("hasStartDate") boolean hasStartDate,
                                 @Param("startDate") LocalDateTime startDate,
                                 @Param("hasEndDate") boolean hasEndDate,
                                 @Param("endDate") LocalDateTime endDate,
                                 @Param("hasTimeStart") boolean hasTimeStart,
                                 @Param("timeStartKey") String timeStartKey,
                                 @Param("hasTimeEnd") boolean hasTimeEnd,
                                 @Param("timeEndKey") String timeEndKey,
                                 @Param("timeEndInclusive") boolean timeEndInclusive,
                                 Pageable pageable);

    @Query("SELECT u FROM User u WHERE (:anyLocation = true OR (" +
           "LOWER(TRIM(u.barangay)) = LOWER(TRIM(:barangay)) " +
           "AND (LOWER(TRIM(u.city)) = LOWER(TRIM(:city)) " +
           "     OR LOWER(TRIM(u.city)) LIKE CONCAT(LOWER(TRIM(:city)), '%') " +
           "     OR LOWER(TRIM(:city)) LIKE CONCAT(LOWER(TRIM(u.city)), '%')))) " +
           "AND u.id <> :currentUserId AND COALESCE(u.enabled, true) = true AND u.role <> com.wegotcha.backend.domain.Role.ADMIN " +
           // Store and partner-service owners belong in the Merchant and Services tabs.
           "AND NOT EXISTS (SELECT 1 FROM Merchant m WHERE m.owner = u) " +
           "AND NOT EXISTS (SELECT 1 FROM ServiceProvider p WHERE p.owner = u)")
    List<User> findNearbyByBarangayAndCity(@Param("barangay") String barangay,
                                           @Param("city") String city,
                                           @Param("currentUserId") Long currentUserId,
                                           @Param("anyLocation") boolean anyLocation);

    /** Enabled non-admins whose home pin is inside the box (nearby-gig prefilter). */
    @Query("SELECT u FROM User u WHERE u.homeLat BETWEEN :minLat AND :maxLat " +
           "AND u.homeLng BETWEEN :minLng AND :maxLng " +
           "AND (u.enabled IS NULL OR u.enabled = true) " +
           "AND u.role <> com.wegotcha.backend.domain.Role.ADMIN")
    List<User> findInBox(@Param("minLat") double minLat, @Param("maxLat") double maxLat,
                         @Param("minLng") double minLng, @Param("maxLng") double maxLng);

    /** Enabled non-admins without a home pin in the same barangay and city. */
    @Query("SELECT u FROM User u WHERE u.homeLat IS NULL " +
           "AND LOWER(TRIM(u.barangay)) = LOWER(TRIM(:barangay)) " +
           "AND LOWER(TRIM(u.city)) = LOWER(TRIM(:city)) " +
           "AND (u.enabled IS NULL OR u.enabled = true) " +
           "AND u.role <> com.wegotcha.backend.domain.Role.ADMIN")
    List<User> findByBarangayAndCityAndHomeLatIsNull(@Param("barangay") String barangay,
                                                     @Param("city") String city);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update User u set u.lastSeenAt = :at where u.id = :id")
    void saveLastSeen(@org.springframework.data.repository.query.Param("id") Long id, @org.springframework.data.repository.query.Param("at") java.time.LocalDateTime at);

    /** Deleted accounts whose 30 days are over. */
    @Query("SELECT u.id FROM User u WHERE u.deletedAt <= :before AND u.dataErasedAt IS NULL ORDER BY u.id")
    java.util.List<Long> findDeletedToErase(@Param("before") java.time.LocalDateTime before);
}
