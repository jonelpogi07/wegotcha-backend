package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.CrashReport;
import com.wegotcha.backend.dto.CrashReportRequest;
import com.wegotcha.backend.repository.CrashReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Runs against a real database. Everything is rolled back. */
@SpringBootTest
@Transactional
class CrashReportServiceTest {
    @Autowired CrashReportService service;
    @Autowired CrashReportRepository reports;

    private static CrashReportRequest crash(String message, String place) {
        return new CrashReportRequest("APP", "1.0.1", place, message, "at x (index.js:1:2)");
    }

    private List<CrashReport> all() { return reports.findAll(); }

    @Test
    void theSameProblemIsOneRowThatCounts() {
        reports.deleteAllInBatch();
        service.add(crash("Order 12 is undefined", "/orders/12"));
        service.add(crash("Order 98 is undefined", "/orders/98"));
        service.add(crash("Another thing", "/orders/98"));
        assertEquals(2, all().size());
        assertEquals(2, all().stream().filter(c -> c.getMessage().startsWith("Order")).findFirst().orElseThrow().getSeenCount());
    }

    @Test
    void privateDetailsAreTakenOut() {
        assertEquals("[email] [phone] [phone] [key]", CrashReportService.clean("ana.b+1@mail.example.com 09171234567 +63 917 123 4567".replace("+63 917", "+63917") + " eyJhbGciOi.eyJzdWIi.sig-1_a", 500));
        assertEquals("GET /x?... failed", CrashReportService.clean("GET /x?q=ana&token=abc failed", 500));
        assertEquals("key [key]", CrashReportService.clean("key 0123456789abcdef0123456789abcdef", 500));
        assertEquals("undefined is not a function", CrashReportService.clean("undefined is not a function", 500));
        assertEquals(10, CrashReportService.clean("a".repeat(5000), 10).length());
    }

    @Test
    void aFloodOfDifferentProblemsStopsAtTheCap() {
        CrashReportRepository full = mock(CrashReportRepository.class);
        when(full.count()).thenReturn((long) CrashReportService.MAX_DIFFERENT);
        new CrashReportService(full).add(crash("new", null));
        verify(full, never()).add(any(), any(), any(), any(), any(), any(), any());
        when(full.existsByFingerprint(any())).thenReturn(true);
        new CrashReportService(full).add(crash("known", null));
        verify(full).add(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void oldOnesGoAway() {
        reports.deleteAllInBatch();
        reports.add("old", "WEB", null, null, "old", null, ManilaTime.now().minusDays(31));
        service.add(crash("fresh", null));
        service.sweep();
        assertEquals(List.of("fresh"), all().stream().map(CrashReport::getMessage).toList());
    }
}
