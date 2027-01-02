package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.repository.PhotoUploadRepository;
import com.wegotcha.backend.repository.UserRepository;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Erases what a deleted account left behind, 30 days later, unless something is still open. Rows that others need
 * (orders, stays, payments, closed reports) stay without the person's words, places and photos.
 * Plain SQL only: a JPA row saved in the same transaction would write the erased text back.
 */
@Slf4j
@Service
public class AccountEraseService {
    static final int WAIT_DAYS = 30;

    /** Every photo of theirs that a row still points to. The profile photo and GCash QR were recorded at deletion. */
    private static final String PHOTOS = """
        SELECT i.images FROM job_post_images i JOIN job_posts j ON j.id = i.job_post_id WHERE j.poster_id = :u
        UNION SELECT unnest(photos) FROM reviews WHERE reviewer_id = :u
        UNION SELECT banner_image FROM merchants WHERE owner_id = :u
        UNION SELECT p.image FROM merchant_products p JOIN merchants m ON m.id = p.merchant_id WHERE m.owner_id = :u
        UNION SELECT thumbnail_image FROM service_providers WHERE owner_id = :u
        UNION SELECT k.image FROM service_packages k JOIN service_providers s ON s.id = k.provider_id WHERE s.owner_id = :u
        UNION SELECT image FROM gigster_services WHERE owner_id = :u
        UNION SELECT unnest(photos) FROM gigster_services WHERE owner_id = :u
        UNION SELECT thumbnail_image FROM properties WHERE owner_id = :u
        UNION SELECT h.photo_url FROM property_photos h JOIN properties p ON p.id = h.property_id WHERE p.owner_id = :u
        UNION SELECT h.photo_url FROM room_type_photos h JOIN room_types r ON r.id = h.room_type_id
              JOIN properties p ON p.id = r.property_id WHERE p.owner_id = :u
        UNION SELECT valid_id_url FROM partner_riders WHERE user_id = :u""";

    private static final String MY_ROOMS = "(SELECT r.id FROM room_types r JOIN properties p ON p.id = r.property_id WHERE p.owner_id = :u)";

    private static final List<String> ERASE = List.of(
        // Gigs: the title, price and dates stay for the worker's records. The gig page needs a description, so it is empty, not NULL.
        "DELETE FROM job_post_images WHERE job_post_id IN (SELECT id FROM job_posts WHERE poster_id = :u)",
        "UPDATE job_order_items SET notes = NULL WHERE job_id IN (SELECT id FROM job_posts WHERE poster_id = :u)",
        "UPDATE job_posts SET description = '', landmark = NULL, barangay = NULL, city = NULL, location_lat = NULL, location_lng = NULL WHERE poster_id = :u",
        "UPDATE applications SET pitch = NULL WHERE applicant_id = :u",
        offerNotes("applicant_id = :u", "APPLICANT"),
        offerNotes("job_id IN (SELECT id FROM job_posts WHERE poster_id = :u)", "POSTER"),
        "UPDATE reviews SET comment = NULL, photos = NULL WHERE reviewer_id = :u",
        "DELETE FROM chat_messages WHERE sender_id = :u",
        // "Accepted" and "Withdrew" lines of the chat hold the gigster's name.
        "UPDATE chat_messages SET data = regexp_replace(data, '\"gigsterName\":\"([^\"\\\\]|\\\\.)*\"', '\"gigsterName\":\"Deleted user\"') "
            + "WHERE type = 'marker' AND thread_id IN (SELECT id FROM applications WHERE applicant_id = :u)",
        // Orders and stays they made.
        "UPDATE merchant_order_items SET notes = NULL WHERE order_id IN (SELECT id FROM merchant_orders WHERE client_id = :u)",
        "UPDATE merchant_orders SET barangay = NULL, city = NULL, landmark = NULL, dropoff_lat = NULL, dropoff_lng = NULL, dropoff_label = NULL WHERE client_id = :u",
        "UPDATE stay_bookings SET cancel_reason = NULL WHERE cancelled_by_id = :u",
        // Their listings. Old orders, stays and payments point to these rows, so the rows stay, empty.
        "DELETE FROM merchant_products WHERE merchant_id IN (SELECT id FROM merchants WHERE owner_id = :u)",
        "UPDATE merchants SET name = 'Deleted store', tagline = NULL, banner_image = NULL, barangay = '', city = '', lat = NULL, lng = NULL WHERE owner_id = :u",
        "DELETE FROM service_packages WHERE provider_id IN (SELECT id FROM service_providers WHERE owner_id = :u)",
        "UPDATE service_providers SET name = 'Deleted service', bio = NULL, thumbnail_image = NULL, response_time_estimate = NULL, barangay = '', city = '', lat = NULL, lng = NULL WHERE owner_id = :u",
        "DELETE FROM gigster_services WHERE owner_id = :u",
        "DELETE FROM room_blocks WHERE room_type_id IN " + MY_ROOMS,
        "DELETE FROM room_type_photos WHERE room_type_id IN " + MY_ROOMS,
        "UPDATE room_types SET name = 'Deleted room', description = NULL WHERE id IN " + MY_ROOMS,
        "DELETE FROM property_photos WHERE property_id IN (SELECT id FROM properties WHERE owner_id = :u)",
        "UPDATE properties SET name = 'Deleted stay', description = NULL, thumbnail_image = NULL, barangay = '', city = '', lat = NULL, lng = NULL WHERE owner_id = :u",
        "UPDATE partner_riders SET valid_id_url = NULL, plate_number = NULL, last_lat = NULL, last_lng = NULL, location_updated_at = NULL, admin_note = NULL WHERE user_id = :u",
        // An alert about them can hold their name. Found by what it is about, never by the name: others can have the same one.
        "DELETE FROM notifications WHERE user_id = :u OR actor_id = :u",
        alerts("'remind-today', 'remind-tomorrow'", "job_posts j LEFT JOIN applications a ON a.id = j.accepted_application_id WHERE j.poster_id = :u OR a.applicant_id = :u", "j.id"),
        alerts("'remind-stay-today', 'remind-stay-tomorrow'", "stay_bookings WHERE guest_id = :u", "id"),
        alerts("'stay-check'", "stay_bookings WHERE guest_id = :u", "id"),
        alerts("'gig-check'", "job_posts WHERE poster_id = :u", "id"),
        alerts("'code-unused', 'no-guest', 'owed'", "users WHERE id = :u", "id"),
        "DELETE FROM owed_fees WHERE user_id = :u",
        "DELETE FROM rider_drops WHERE user_id = :u",
        alerts("'strike'", "reports WHERE target_user_id = :u", "id"),
        alerts("'report-new'", "reports WHERE reporter_id = :u", "id"),
        alerts("'appeal-new'", "appeals WHERE appellant_id = :u", "id"),
        alerts("'topup-new'", "gigcoin_topup_requests WHERE user_id = :u", "id"),
        alerts("'rider-new'", "partner_riders WHERE user_id = :u", "id"),
        alerts("'store-new'", "merchants WHERE owner_id = :u", "id"),
        alerts("'service-new'", "service_providers WHERE owner_id = :u", "id"),
        alerts("'property-new'", "properties WHERE owner_id = :u", "id"),
        "DELETE FROM user_blocks WHERE blocker_id = :u OR blocked_id = :u");

    /** Alert keys look like "kind:id" or "kind:id:more". */
    private static String alerts(String kinds, String from, String id) {
        return "DELETE FROM notifications WHERE split_part(event_key, ':', 1) IN (" + kinds + ") AND split_part(event_key, ':', 2) IN (SELECT CAST("
            + id + " AS text) FROM " + from + ")";
    }

    /** Takes the notes of one side out of the price talks; the prices stay. */
    private static String offerNotes(String where, String side) {
        return "UPDATE applications a SET offer_history = (SELECT jsonb_agg(CASE WHEN e ->> 'senderRole' = '" + side
            + "' THEN e - 'note' ELSE e END ORDER BY i) FROM jsonb_array_elements(a.offer_history) WITH ORDINALITY AS t(e, i)) WHERE " + where
            + " AND jsonb_typeof(a.offer_history) = 'array' AND a.offer_history <> CAST('[]' AS jsonb)";
    }

    private final UserRepository users;
    private final PhotoUploadRepository uploads;
    private final PhotoUploadService photos;
    private final AccountDeletionService accounts;
    private final EntityManager em;
    private final TransactionTemplate tx;

    public AccountEraseService(UserRepository users, PhotoUploadRepository uploads, PhotoUploadService photos,
                               AccountDeletionService accounts, EntityManager em, PlatformTransactionManager transactions) {
        this.users = users;
        this.uploads = uploads;
        this.photos = photos;
        this.accounts = accounts;
        this.em = em;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Also runs at start, because the free server sleeps. What fails is tried again the next time. */
    @Scheduled(fixedRate = 86_400_000)
    public void sweep() {
        for (Long id : users.findDeletedToErase(ManilaTime.now().minusDays(WAIT_DAYS))) {
            try {
                tx.executeWithoutResult(s -> erase(id));
            } catch (RuntimeException e) {
                log.warn("Could not erase the data of deleted account {}, will try again", id, e);
            }
        }
        // Files last, outside any transaction, and only once nothing of theirs points to them.
        for (Long id : uploads.findErasedAccountsWithPhotos()) photos.deleteAllOf(id);
    }

    private void erase(Long id) {
        // The lock makes a new report about them wait, so it cannot slip in between the check and the erasing.
        em.createNativeQuery("SELECT id FROM users WHERE id = :u FOR UPDATE").setParameter("u", id).getSingleResult();
        if (accounts.openMatter(id) != null) return;
        @SuppressWarnings("unchecked")
        List<String> urls = em.createNativeQuery(PHOTOS).setParameter("u", id).getResultList();
        urls.forEach(url -> photos.record(id, url));
        em.flush();
        for (String sql : ERASE) em.createNativeQuery(sql).setParameter("u", id).executeUpdate();
        em.createNativeQuery("UPDATE users SET data_erased_at = :now WHERE id = :u")
            .setParameter("now", ManilaTime.now()).setParameter("u", id).executeUpdate();
    }
}
