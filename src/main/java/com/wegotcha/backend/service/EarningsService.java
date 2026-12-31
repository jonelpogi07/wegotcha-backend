package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.dto.EarningsDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/** An earner's own money and schedule, over everything they do. Saved times are already Manila times. */
@Service
@RequiredArgsConstructor
public class EarningsService {
    private static final Set<String> KINDS = Set.of("STAY", "STORE", "DELIVERY", "SERVICE", "GIG");
    private static final LocalDate BEFORE_THE_APP = LocalDate.of(2000, 1, 1);

    /**
     * Everything of :me that ended from :from until :end, one row each; the totals and the ledger both read this.
     * Jobs are joined on the accepted application, so work booked directly and accepted counts once, and work never accepted not at all.
     * shortcut: stays and store orders use the saved fee, so a fee taken only partly (too few GigCoins) shows in full; read the transactions if that becomes common.
     */
    private static final String ENTRIES = """
        SELECT * FROM (
          SELECT 'STAY' AS kind, b.id, p.name || ' · ' || t.name AS title, concat_ws(' ', u.first_name, u.last_name) AS person,
                 CASE b.status WHEN 'COMPLETED' THEN b.completed_at WHEN 'CANCELLED' THEN b.cancelled_at ELSE b.updated_at END AS at,
                 CASE s.state WHEN 'DONE' THEN b.total_price + COALESCE(b.service_fee, 0) WHEN 'DOWNPAYMENT_KEPT' THEN b.downpayment_amount ELSE 0 END AS paid,
                 CASE s.state WHEN 'DONE' THEN COALESCE(b.service_fee, 0) ELSE 0 END AS fee,
                 CASE s.state WHEN 'REFUND_DUE' THEN b.downpayment_refund ELSE 0 END AS refund,
                 s.state, FALSE AS hourly
            FROM stay_bookings b JOIN properties p ON p.id = b.property_id JOIN room_types t ON t.id = b.room_type_id JOIN users u ON u.id = b.guest_id
            CROSS JOIN LATERAL (SELECT CASE
                WHEN b.status = 'COMPLETED' THEN 'DONE'
                WHEN b.downpayment_refund > 0 THEN 'REFUND_DUE'
                WHEN b.payment_confirmed_at IS NOT NULL AND b.downpayment_amount > 0 THEN 'DOWNPAYMENT_KEPT'
                WHEN b.payment_reference IS NOT NULL THEN 'DISPUTED'
                ELSE b.status END AS state) s
           WHERE p.owner_id = :me AND b.status IN ('COMPLETED', 'CANCELLED', 'NO_SHOW')
          UNION ALL
          SELECT 'STORE', o.id, 'Order #' || o.id, concat_ws(' ', u.first_name, u.last_name), COALESCE(o.delivered_at, o.status_changed_at),
                 CASE o.status WHEN 'DELIVERED' THEN o.item_subtotal + COALESCE(o.service_fee, 0) ELSE 0 END,
                 CASE o.status WHEN 'DELIVERED' THEN COALESCE(o.service_fee, 0) ELSE 0 END, 0,
                 CASE o.status WHEN 'DELIVERED' THEN 'DONE' ELSE 'CANCELLED' END, FALSE
            FROM merchant_orders o JOIN merchants m ON m.id = o.merchant_id JOIN users u ON u.id = o.client_id
           WHERE m.owner_id = :me AND o.status IN ('DELIVERED', 'CANCELLED', 'EXPIRED', 'REJECTED_BY_MERCHANT')
          UNION ALL
          SELECT 'DELIVERY', o.id, 'Order #' || o.id || ' · ' || m.name, concat_ws(' ', u.first_name, u.last_name), COALESCE(o.delivered_at, o.status_changed_at),
                 CASE o.status WHEN 'DELIVERED' THEN o.delivery_fee ELSE 0 END, 0, 0,
                 CASE o.status WHEN 'DELIVERED' THEN 'DONE' ELSE 'CANCELLED' END, FALSE
            FROM merchant_orders o JOIN partner_riders r ON r.id = o.rider_id JOIN merchants m ON m.id = o.merchant_id JOIN users u ON u.id = o.client_id
           WHERE r.user_id = :me AND o.status IN ('DELIVERED', 'CANCELLED', 'EXPIRED', 'REJECTED_BY_MERCHANT')
          UNION ALL
          SELECT CASE WHEN j.source_type = 'SERVICE' THEN 'SERVICE' ELSE 'GIG' END, j.id, j.title, concat_ws(' ', u.first_name, u.last_name),
                 COALESCE(j.completed_at, j.cancelled_at, j.updated_at),
                 CASE WHEN j.status <> 'COMPLETED' THEN 0 WHEN j.source_type = 'SERVICE' THEN j.amount + COALESCE(j.platform_fee, 0) ELSE COALESCE(j.amount, 0) * COALESCE(j.hours_worked, 1) END,
                 CASE WHEN j.status <> 'COMPLETED' THEN 0 WHEN j.source_type = 'SERVICE' THEN COALESCE(j.platform_fee, 0)
                      ELSE COALESCE((SELECT -SUM(t.amount) FROM gig_coin_transactions t
                             WHERE t.job_id = j.id AND t.user_id = :me AND t.type = 'COMPLETION_DEDUCTION_GIGSTER_BOOKING'), 0) END, 0,
                 CASE j.status WHEN 'COMPLETED' THEN 'DONE' ELSE 'CANCELLED' END, COALESCE(j.compensation_type = 'HOURLY' AND j.hours_worked IS NULL, FALSE)
            FROM applications a JOIN job_posts j ON j.accepted_application_id = a.id AND j.id = a.job_id JOIN users u ON u.id = j.poster_id
           WHERE a.applicant_id = :me AND j.status IN ('COMPLETED', 'CANCELLED')
        ) e WHERE at >= :from AND at < :end""";

    /** Open work of :me. A confirmed stay gives a check-in and a check-out. */
    private static final String SCHEDULE = """
        SELECT * FROM (
          SELECT 'STAY' AS kind, b.id, x.event, x.event IN ('STAY_REQUEST', 'DOWNPAYMENT_CHECK') AS needs_answer,
                 CASE x.event WHEN 'CHECK_OUT' THEN b.check_out ELSE b.check_in END AS day,
                 CASE x.event WHEN 'CHECK_IN' THEN p.check_in_time WHEN 'CHECK_OUT' THEN p.check_out_time END AS time,
                 p.name AS title, concat_ws(' ', u.first_name, u.last_name) AS person,
                 CASE WHEN b.quantity > 1 THEN b.quantity || ' × ' ELSE '' END || t.name || ' · ' || (b.check_out - b.check_in)
                     || CASE WHEN b.check_out - b.check_in = 1 THEN ' night' ELSE ' nights' END AS detail,
                 CASE WHEN x.event IN ('DOWNPAYMENT_CHECK', 'DOWNPAYMENT_WAIT') THEN b.downpayment_amount
                      WHEN b.status = 'PENDING' AND b.counter_total IS NOT NULL THEN b.counter_total
                      ELSE b.total_price + COALESCE(b.service_fee, 0) END AS amount,
                 CASE WHEN b.payment_confirmed_at IS NULL THEN 0 ELSE b.downpayment_amount END AS prepaid
            FROM stay_bookings b JOIN properties p ON p.id = b.property_id JOIN room_types t ON t.id = b.room_type_id JOIN users u ON u.id = b.guest_id
            CROSS JOIN LATERAL unnest(CASE
                WHEN b.status = 'PENDING' AND b.counter_party = 'OWNER' THEN ARRAY['STAY_WAIT']
                WHEN b.status = 'PENDING' THEN ARRAY['STAY_REQUEST']
                WHEN b.status = 'AWAITING_PAYMENT' AND b.payment_submitted_at IS NOT NULL THEN ARRAY['DOWNPAYMENT_CHECK']
                WHEN b.status = 'AWAITING_PAYMENT' THEN ARRAY['DOWNPAYMENT_WAIT']
                WHEN b.status = 'CONFIRMED' THEN ARRAY['CHECK_IN', 'CHECK_OUT']
                ELSE ARRAY['CHECK_OUT'] END) AS x(event)
           WHERE p.owner_id = :me AND b.status IN ('PENDING', 'AWAITING_PAYMENT', 'CONFIRMED', 'CHECKED_IN')
          UNION ALL
          SELECT 'STORE', o.id, CASE WHEN o.status = 'PENDING_PAYMENT' AND o.payment_submitted_at IS NOT NULL THEN 'ORDER_PAYMENT_CHECK' ELSE 'ORDER_' || o.status END,
                 o.status = 'PENDING_MERCHANT' OR (o.status = 'PENDING_PAYMENT' AND o.payment_submitted_at IS NOT NULL), NULL, NULL,
                 'Order #' || o.id, concat_ws(' ', u.first_name, u.last_name), m.name, o.item_subtotal + COALESCE(o.service_fee, 0), 0
            FROM merchant_orders o JOIN merchants m ON m.id = o.merchant_id JOIN users u ON u.id = o.client_id
           WHERE m.owner_id = :me AND o.status IN ('PENDING_MERCHANT', 'SEARCHING_RIDER', 'PENDING_PAYMENT', 'PREPARING', 'READY_FOR_PICKUP', 'PICKED_UP')
          UNION ALL
          SELECT 'DELIVERY', o.id, 'DELIVERY_' || o.status, FALSE, NULL, NULL,
                 'Order #' || o.id, concat_ws(' ', u.first_name, u.last_name), concat_ws(' to ', m.name, COALESCE(NULLIF(o.landmark, ''), NULLIF(o.barangay, ''))), o.delivery_fee, 0
            FROM merchant_orders o JOIN partner_riders r ON r.id = o.rider_id JOIN merchants m ON m.id = o.merchant_id JOIN users u ON u.id = o.client_id
           WHERE r.user_id = :me AND o.status IN ('PENDING_PAYMENT', 'PREPARING', 'READY_FOR_PICKUP', 'PICKED_UP')
          UNION ALL
          SELECT CASE WHEN j.source_type = 'SERVICE' THEN 'SERVICE' ELSE 'GIG' END, j.id, x.event, x.event = 'JOB_REQUEST',
                 CAST(j.scheduled_at AS date), CAST(j.scheduled_at AS time), j.title, concat_ws(' ', u.first_name, u.last_name), NULL,
                 CASE WHEN x.event <> 'JOB_BOOKED' AND a.offer_status LIKE 'PENDING_%' AND a.quote_amount IS NOT NULL THEN a.quote_amount
                      WHEN j.source_type = 'SERVICE' THEN j.amount + COALESCE(j.platform_fee, 0) ELSE COALESCE(j.amount, 0) END, 0
            FROM applications a JOIN job_posts j ON j.id = a.job_id JOIN users u ON u.id = j.poster_id
            CROSS JOIN LATERAL (SELECT CASE
                WHEN j.status = 'IN_PROGRESS' AND j.accepted_application_id = a.id THEN 'JOB_BOOKED'
                WHEN j.status = 'OPEN' AND a.status IN ('INVITED', 'OFFERED') AND a.offer_status = 'PENDING_POSTER' THEN 'JOB_WAIT'
                WHEN j.status = 'OPEN' AND (a.status IN ('INVITED', 'OFFERED')
                    OR a.status IN ('PENDING', 'SCREENING') AND a.offer_status = 'PENDING_APPLICANT') THEN 'JOB_REQUEST' END AS event) x
           WHERE a.applicant_id = :me AND j.status IN ('OPEN', 'IN_PROGRESS') AND x.event IS NOT NULL
        ) s ORDER BY needs_answer DESC, day NULLS FIRST, time NULLS LAST, kind, id, event""";

    private final JdbcClient db;

    /** Both days are included; a missing day means no limit. Compared with the same number of days just before when both are given. */
    @Transactional(readOnly = true)
    public EarningsDTO summary(Long me, LocalDate from, LocalDate to) {
        requireOrder(from, to);
        // A period that is not over yet is compared up to today, not with days that have not happened.
        LocalDate last = to == null || to.isAfter(ManilaTime.today()) ? ManilaTime.today() : to;
        boolean compared = from != null && to != null && !from.isAfter(last);
        LocalDate first = first(from);
        LocalDate before = compared ? from.minusDays(ChronoUnit.DAYS.between(from, last) + 1) : first;
        List<EarningsDTO.Kind> kinds = db.sql("""
                SELECT kind, COUNT(*) FILTER (WHERE now AND state = 'DONE') AS jobs,
                       COALESCE(SUM(paid) FILTER (WHERE now), 0) AS paid, COALESCE(SUM(fee) FILTER (WHERE now), 0) AS fees,
                       COALESCE(SUM(paid - fee) FILTER (WHERE now), 0) AS kept, COUNT(*) FILTER (WHERE now AND state <> 'DONE') AS not_done,
                       COALESCE(SUM(refund) FILTER (WHERE now), 0) AS to_return, COALESCE(SUM(paid - fee) FILTER (WHERE NOT now), 0) AS previous_kept
                  FROM (SELECT z.*, at >= :first AS now FROM (%s) z) y GROUP BY kind ORDER BY kind""".formatted(ENTRIES))
            .param("me", me).param("first", first.atStartOfDay()).param("from", before.atStartOfDay()).param("end", end(to).atStartOfDay())
            .query(EarningsDTO.Kind.class).list();
        return new EarningsDTO(from, to, compared, kinds);
    }

    /** Finished and cancelled work, newest first. */
    @Transactional(readOnly = true)
    public Page<EarningsDTO.Entry> ledger(Long me, LocalDate from, LocalDate to, String kind, int page, int size) {
        requireOrder(from, to);
        if (kind != null && !KINDS.contains(kind)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown kind of work");
        PageRequest at = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        String sql = "SELECT %s FROM (" + ENTRIES + ") z WHERE CAST(:kind AS varchar) IS NULL OR kind = :kind";
        // The kind and id settle ties, or paging could repeat one row and skip another.
        List<EarningsDTO.Entry> rows = filter(sql.formatted("*") + " ORDER BY at DESC, kind, id DESC LIMIT :size OFFSET :offset", me, from, to, kind)
            .param("size", at.getPageSize()).param("offset", at.getOffset()).query(EarningsDTO.Entry.class).list();
        long total = filter(sql.formatted("COUNT(*)"), me, from, to, kind).query(Long.class).single();
        return new PageImpl<>(rows, at, total);
    }

    /** What is open now: things to answer first, then work without a date, then by day. */
    @Transactional(readOnly = true)
    public List<EarningsDTO.Event> schedule(Long me) {
        return db.sql(SCHEDULE).param("me", me).query(EarningsDTO.Event.class).list();
    }

    private JdbcClient.StatementSpec filter(String sql, Long me, LocalDate from, LocalDate to, String kind) {
        return db.sql(sql).param("me", me).param("from", first(from).atStartOfDay()).param("end", end(to).atStartOfDay()).param("kind", kind);
    }

    private static LocalDate first(LocalDate from) {
        return from == null ? BEFORE_THE_APP : from;
    }

    /** The first day after the period. */
    private static LocalDate end(LocalDate to) {
        return (to == null ? ManilaTime.today() : to).plusDays(1);
    }

    private static void requireOrder(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The start date must be before the end date");
        }
    }
}
