package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Invite;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InviteRepository extends JpaRepository<Invite, Long> {
    List<Invite> findByInviterId(Long inviterId);

    Optional<Invite> findByFriendId(Long friendId);

    /** Marks an invite as paid. 0 when another run already did, so its coins are never given twice. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Invite i SET i.paidAt = :now WHERE i.id = :id AND i.paidAt IS NULL")
    int claim(@Param("id") Long id, @Param("now") java.time.LocalDateTime now);

    /**
     * Unpaid invites that earned their coins: both people have an approved ID, the friend is not someone who had an account before,
     * and the friend finished an order, gig, service or stay with somebody other than the inviter.
     */
    @Query(nativeQuery = true, value = """
        SELECT i.* FROM invites i
          JOIN users f ON f.id = i.friend_id AND f.enabled AND f.id_verified_at IS NOT NULL
          JOIN users v ON v.id = i.inviter_id AND v.enabled AND v.id_verified_at IS NOT NULL
         WHERE i.paid_at IS NULL
           AND NOT EXISTS (SELECT 1 FROM id_checks a JOIN id_checks b ON b.user_id <> a.user_id AND b.status = 'APPROVED'
                              AND (b.id_code = a.id_code OR b.person_code = a.person_code)
                            WHERE a.user_id = f.id AND a.status = 'APPROVED')
           AND (EXISTS (SELECT 1 FROM merchant_orders o JOIN merchants m ON m.id = o.merchant_id LEFT JOIN partner_riders r ON r.id = o.rider_id
                         WHERE o.status = 'DELIVERED' AND f.id IN (o.client_id, m.owner_id, r.user_id)
                           AND i.inviter_id NOT IN (o.client_id, m.owner_id, COALESCE(r.user_id, 0)))
             OR EXISTS (SELECT 1 FROM stay_bookings b JOIN properties p ON p.id = b.property_id
                         WHERE b.status = 'COMPLETED' AND f.id IN (b.guest_id, p.owner_id) AND i.inviter_id NOT IN (b.guest_id, p.owner_id))
             OR EXISTS (SELECT 1 FROM job_posts j JOIN applications a ON a.id = j.accepted_application_id
                         WHERE j.status = 'COMPLETED' AND f.id IN (j.poster_id, a.applicant_id) AND i.inviter_id NOT IN (j.poster_id, a.applicant_id)))
         ORDER BY i.id LIMIT 50""")
    List<Invite> findEarned();

    /** The same person, by ID, already has or had another account. */
    @Query(nativeQuery = true, value = """
        SELECT EXISTS (SELECT 1 FROM id_checks a JOIN id_checks b ON b.user_id <> a.user_id AND b.status = 'APPROVED'
                          AND (b.id_code = a.id_code OR b.person_code = a.person_code)
                        WHERE a.user_id = :userId AND a.status = 'APPROVED')""")
    boolean hadAnotherAccount(@Param("userId") Long userId);
}
