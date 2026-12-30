package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReminderServiceTest {
    private static final LocalDate DAY = LocalDate.of(2027, 1, 10);
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final StayBookingRepository stays = mock(StayBookingRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final BusinessStaffService staff = mock(BusinessStaffService.class);
    private final ReminderService service = new ReminderService(jobs, applications, stays, notifications, staff);
    private final User client = User.builder().id(1L).firstName("Ana").build(), worker = User.builder().id(2L).firstName("Ben").build();
    private final JobPost job = JobPost.builder().id(9L).title("Clean").poster(client).acceptedApplicationId(5L).barangay("Anupul")
        .sourceType(GigSourceType.SERVICE).targetProviderId(3L).scheduledAt(DAY.atTime(15, 0)).build();

    @BeforeEach
    void setUp() {
        when(applications.findById(5L)).thenReturn(Optional.of(Application.builder().id(5L).applicant(worker).build()));
        // The query itself: only this one gig, only when its start falls inside the window.
        when(jobs.findStarting(any(), any())).thenAnswer(i -> {
            LocalDateTime from = i.getArgument(0), to = i.getArgument(1), at = job.getScheduledAt();
            return !at.isBefore(from) && at.isBefore(to) ? List.of(job) : List.of();
        });
    }

    private void told(User who, String title, String keyStart) {
        verify(notifications).notify(eq(who), isNull(), any(), eq(title), anyString(), anyString(), startsWith(keyStart));
    }

    @Test
    void bothSidesAndStaffHearAnHourBefore() {
        service.remind(DAY.atTime(13, 40));
        verifyNoInteractions(notifications);
        service.remind(DAY.atTime(13, 50));
        told(client, "Starts at 3:00 PM", "remind-soon:9:");
        told(worker, "Starts at 3:00 PM", "remind-soon:9:");
        verify(staff).alertStaff(eq(BusinessKind.SERVICE), eq(3L), isNull(), any(), anyString(), anyString(), startsWith("remind-soon:9:"));
        service.remind(DAY.atTime(15, 1)); // it already started
        verify(notifications, times(2)).notify(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void theEveningBeforeIsNeverLateAtNight() {
        service.remind(DAY.minusDays(1).atTime(17, 59));
        service.remind(DAY.minusDays(1).atTime(22, 0));
        verifyNoInteractions(notifications);
        service.remind(DAY.minusDays(1).atTime(21, 59)); // the server woke up late
        told(client, "Tomorrow at 3:00 PM", "remind-tomorrow:9:");
        told(worker, "Tomorrow at 3:00 PM", "remind-tomorrow:9:");
    }

    @Test
    void aNewTimeHasANewKey() {
        service.remind(DAY.atTime(14, 0));
        job.setScheduledAt(DAY.atTime(17, 0));
        service.remind(DAY.atTime(16, 0));
        var keys = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(notifications, times(2)).notify(eq(client), any(), any(), any(), any(), any(), keys.capture());
        assertEquals(2, java.util.Set.copyOf(keys.getAllValues()).size());
    }

    @Test
    void guestAndHostHearTheEveningBeforeAndThatMorning() {
        Property inn = Property.builder().id(4L).name("Inn").owner(worker).checkInTime(LocalTime.of(14, 0)).build();
        StayBooking b = StayBooking.builder().id(7L).guest(client).property(inn).checkIn(DAY).build();
        when(stays.findArriving(DAY)).thenReturn(List.of(b));
        service.remind(DAY.minusDays(1).atTime(19, 0));
        told(client, "Check-in is tomorrow", "remind-stay-tomorrow:7:");
        told(worker, "Check-in is tomorrow", "remind-stay-tomorrow:7:");
        service.remind(DAY.atTime(8, 0));
        told(client, "Check-in is today", "remind-stay-today:7:");
        verify(staff, times(2)).alertStaff(eq(BusinessKind.PROPERTY), eq(4L), isNull(), any(), anyString(), anyString(), anyString());
        verify(notifications).notify(eq(client), isNull(), any(), eq("Check-in is today"), eq("Inn from 2:00 PM. Have your check-in code ready."), anyString(), anyString());
    }

    @Test
    void theClientIsAskedToCompleteFinishedWorkThatEveningAndTheNextDay() {
        job.setArrivedAt(DAY.atTime(15, 0));
        when(jobs.findWaitingToBeCompleted(any(), any())).thenAnswer(i -> {
            LocalDateTime from = i.getArgument(0), to = i.getArgument(1), at = job.getArrivedAt();
            return !at.isBefore(from) && at.isBefore(to) ? List.of(job) : List.of();
        });
        service.remind(DAY.atTime(17, 0));
        verifyNoInteractions(notifications);
        service.remind(DAY.atTime(19, 0));
        told(client, "Is the work done?", "remind-complete:9:2027-01-10");
        service.remind(DAY.plusDays(1).atTime(19, 0));
        told(client, "Is the work done?", "remind-complete:9:2027-01-11");
        service.remind(DAY.plusDays(2).atTime(19, 0));
        verify(notifications, times(2)).notify(any(), any(), any(), any(), any(), any(), any());
    }
}
