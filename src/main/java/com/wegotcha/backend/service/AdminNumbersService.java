package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.dto.AdminNumbersDTO;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Business totals for the admin Numbers page. Saved times are already Manila times, so a plain date cast is the Manila day. */
@Service
@RequiredArgsConstructor
public class AdminNumbersService {
    private static final LocalDate BEFORE_THE_APP = LocalDate.of(2000, 1, 1);
    /** Admins and closed accounts are not users. */
    private static final String REAL_USER = "u.role <> 'ADMIN' AND u.email NOT LIKE 'deleted-%@deleted.invalid'";

    private static final String DAYS = """
        SELECT kind, day, COUNT(*), COALESCE(SUM(value), 0), COALESCE(SUM(delivery), 0) FROM (
          SELECT 'users' AS kind, CAST(u.created_at AS date) AS day, 0 AS value, 0 AS delivery
            FROM users u WHERE %s AND u.created_at >= :from AND u.created_at < :end
          UNION ALL
          SELECT CASE WHEN source_type = 'SERVICE' THEN 'services' ELSE 'gigs' END, CAST(completed_at AS date), amount, 0
            FROM job_posts WHERE status = 'COMPLETED' AND completed_at >= :from AND completed_at < :end
          UNION ALL
          SELECT 'orders', CAST(delivered_at AS date), item_subtotal, delivery_fee
            FROM merchant_orders WHERE status = 'DELIVERED' AND delivered_at >= :from AND delivered_at < :end
          UNION ALL
          SELECT 'stays', CAST(completed_at AS date), total_price, 0
            FROM stay_bookings WHERE status = 'COMPLETED' AND completed_at >= :from AND completed_at < :end
          UNION ALL
          SELECT 'fees', CAST(created_at AS date), -amount, 0
            FROM gig_coin_transactions WHERE type LIKE 'COMPLETION_DEDUCTION_%%' AND amount < 0
             AND created_at >= :from AND created_at < :end
          UNION ALL
          SELECT 'money', CAST(reviewed_at AS date), amount_php, 0
            FROM gigcoin_topup_requests WHERE status = 'APPROVED' AND reviewed_at >= :from AND reviewed_at < :end
        ) x GROUP BY kind, day ORDER BY day""".formatted(REAL_USER);

    private static final String TOTALS = """
        SELECT
          (SELECT COUNT(*) FROM users u WHERE %1$s AND u.created_at >= :floor AND u.created_at < :end),
          (SELECT COUNT(*) FROM users u WHERE %1$s AND u.created_at >= :floor AND u.id IN (
              SELECT poster_id FROM job_posts WHERE created_at >= :from AND created_at < :end
              UNION SELECT applicant_id FROM applications WHERE created_at >= :from AND created_at < :end
              UNION SELECT client_id FROM merchant_orders WHERE created_at >= :from AND created_at < :end
              UNION SELECT guest_id FROM stay_bookings WHERE created_at >= :from AND created_at < :end)),
          (SELECT COUNT(*) FROM job_posts WHERE status = 'CANCELLED' AND cancelled_at >= :from AND cancelled_at < :end)
          + (SELECT COUNT(*) FROM merchant_orders WHERE status IN ('REJECTED_BY_MERCHANT', 'CANCELLED', 'EXPIRED')
              AND status_changed_at >= :from AND status_changed_at < :end)
          + (SELECT COUNT(*) FROM stay_bookings WHERE status = 'CANCELLED' AND cancelled_at >= :from AND cancelled_at < :end)
          + (SELECT COUNT(*) FROM stay_bookings WHERE status = 'NO_SHOW' AND updated_at >= :from AND updated_at < :end),
          (SELECT AVG(rating) FROM reviews WHERE created_at >= :from AND created_at < :end),
          (SELECT COUNT(rating) FROM reviews WHERE created_at >= :from AND created_at < :end)""".formatted(REAL_USER);

    private static final String PARTNERS = """
        SELECT (SELECT COUNT(*) FROM merchants WHERE is_verified AND is_active),
               (SELECT COUNT(*) FROM service_providers WHERE is_verified AND is_active),
               (SELECT COUNT(*) FROM properties WHERE is_verified AND is_active),
               (SELECT COUNT(*) FROM partner_riders WHERE status = 'APPROVED')""";

    private static final String AREA_USERS = """
        SELECT u.barangay, u.city, COUNT(*) FROM users u
         WHERE %s AND u.created_at >= :floor AND u.created_at < :end GROUP BY u.barangay, u.city
         ORDER BY COUNT(*) DESC""".formatted(REAL_USER);

    /** Gigs, services and orders count where the customer lives: they have a pin, not a barangay. */
    private static final String AREA_COMPLETED = """
        SELECT barangay, city, COUNT(*) FROM (
          SELECT u.barangay, u.city FROM job_posts j JOIN users u ON u.id = j.poster_id
            WHERE j.status = 'COMPLETED' AND j.completed_at >= :from AND j.completed_at < :end
          UNION ALL
          SELECT u.barangay, u.city FROM merchant_orders o JOIN users u ON u.id = o.client_id
            WHERE o.status = 'DELIVERED' AND o.delivered_at >= :from AND o.delivered_at < :end
          UNION ALL
          SELECT p.barangay, p.city FROM stay_bookings b JOIN properties p ON p.id = b.property_id
            WHERE b.status = 'COMPLETED' AND b.completed_at >= :from AND b.completed_at < :end
        ) x GROUP BY barangay, city ORDER BY COUNT(*) DESC""";

    private final EntityManager db;
    private final SystemSettingsService settings;

    /** Both days are included. No {@code from} means since the start; no {@code to} means today. */
    @Transactional(readOnly = true)
    public AdminNumbersDTO numbers(LocalDate from, LocalDate to) {
        LocalDate last = to == null ? ManilaTime.today() : to;
        if (from != null && from.isAfter(last)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The start date must be before the end date");
        }
        LocalDate countFrom = settings.getOrCreate().getCountFrom();
        LocalDate floor = countFrom == null ? BEFORE_THE_APP : countFrom;
        LocalDate first = from == null || from.isBefore(floor) ? floor : from;

        List<AdminNumbersDTO.Day> days = days(first, last);
        Object[] totals = rows(TOTALS, first, floor, last).get(0);
        Object[] partners = rows(PARTNERS, null, null, null).get(0);

        // All time starts at the first day with something in it, so its chart has no empty years.
        LocalDate shownFrom = from != null || countFrom != null ? first : days.isEmpty() ? last : days.get(0).day();
        return new AdminNumbersDTO(shownFrom.isAfter(last) ? last : shownFrom, last, countFrom, days,
            number(totals[0]), number(totals[1]), number(totals[2]),
            new AdminNumbersDTO.Partners(number(partners[0]), number(partners[1]), number(partners[2]), number(partners[3])),
            totals[3] == null ? null : ((Number) totals[3]).doubleValue(), number(totals[4]),
            areas(first, floor, last));
    }

    private List<AdminNumbersDTO.Day> days(LocalDate from, LocalDate to) {
        Map<LocalDate, Map<String, Object[]>> byDay = new LinkedHashMap<>();
        for (Object[] row : rows(DAYS, from, null, to)) {
            LocalDate day = row[1] instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) row[1];
            byDay.computeIfAbsent(day, k -> new HashMap<>()).put((String) row[0], row);
        }
        List<AdminNumbersDTO.Day> days = new ArrayList<>();
        byDay.forEach((day, kinds) -> days.add(new AdminNumbersDTO.Day(day,
            cell(kinds, "users", 2), cell(kinds, "gigs", 2), cell(kinds, "services", 2),
            cell(kinds, "orders", 2), cell(kinds, "stays", 2),
            decimal(kinds, "gigs") + decimal(kinds, "services") + decimal(kinds, "orders") + decimal(kinds, "stays"),
            cell(kinds, "orders", 4), cell(kinds, "fees", 3), cell(kinds, "money", 3))));
        return days;
    }

    private List<AdminNumbersDTO.Area> areas(LocalDate from, LocalDate floor, LocalDate to) {
        Map<String, AdminNumbersDTO.Area> byKey = new LinkedHashMap<>();
        for (Object[] row : rows(AREA_USERS, null, floor, to)) addArea(byKey, row, number(row[2]), 0);
        for (Object[] row : rows(AREA_COMPLETED, from, null, to)) addArea(byKey, row, 0, number(row[2]));
        return byKey.values().stream().sorted(Comparator.comparingLong(AdminNumbersDTO.Area::users)
            .thenComparingLong(AdminNumbersDTO.Area::completed).reversed()).toList();
    }

    /** "Poblacion, Tagum City" and " poblacion , tagum city, Davao del Norte" are one place, shown the way most people wrote it. */
    private static void addArea(Map<String, AdminNumbersDTO.Area> byKey, Object[] row, long users, long completed) {
        String barangay = row[0] == null ? "" : ((String) row[0]).trim();
        String city = barangay.isEmpty() || row[1] == null ? "" : ((String) row[1]).split(",", 2)[0].trim();
        byKey.merge(barangay.toLowerCase() + "|" + city.toLowerCase(),
            new AdminNumbersDTO.Area(barangay.isEmpty() ? "Not set yet" : barangay, city, users, completed),
            (a, b) -> new AdminNumbersDTO.Area(a.barangay(), a.city(), a.users() + b.users(), a.completed() + b.completed()));
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(String sql, LocalDate from, LocalDate floor, LocalDate to) {
        var query = db.createNativeQuery(sql);
        if (from != null) query.setParameter("from", from.atStartOfDay());
        if (floor != null) query.setParameter("floor", floor.atStartOfDay());
        if (to != null) query.setParameter("end", to.plusDays(1).atStartOfDay());
        return query.getResultList();
    }

    private static long number(Object value) {
        return value == null ? 0 : ((Number) value).longValue();
    }

    private static long cell(Map<String, Object[]> kinds, String kind, int column) {
        return kinds.containsKey(kind) ? number(kinds.get(kind)[column]) : 0;
    }

    private static double decimal(Map<String, Object[]> kinds, String kind) {
        return kinds.containsKey(kind) ? ((Number) kinds.get(kind)[3]).doubleValue() : 0;
    }
}
