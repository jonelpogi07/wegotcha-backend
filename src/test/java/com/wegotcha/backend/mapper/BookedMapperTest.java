package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.JobPostDTO;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BookedMapperTest {
    private final UserRepository users = mock(UserRepository.class);
    private final GigsterServiceRepository services = mock(GigsterServiceRepository.class);
    private final ServiceProviderRepository providers = mock(ServiceProviderRepository.class);

    private static JobPostDTO job(JobStatus status, Long gigster, Long provider, Long... items) {
        return JobPostDTO.builder().id(1L).status(status).targetGigsterId(gigster).targetProviderId(provider)
            .orderItems(java.util.Arrays.stream(items).map(i -> new OrderItem(i, "x", 1, 1.0, null)).toList()).build();
    }

    private void fill(boolean forClient, JobPostDTO... jobs) {
        BookedMapper.fill(List.of(jobs), forClient, users, services, providers);
    }

    @Test
    void aGigsterBookingShowsTheFaceAndTheFirstServicePicture() {
        when(users.findAllById(any())).thenReturn(List.of(User.builder().id(40L).firstName("Mika").lastName("Torres").profileImage("face").phone("0917").build()));
        when(services.findAllById(any())).thenReturn(List.of(
            GigsterService.builder().id(5L).image("").build(),
            GigsterService.builder().id(6L).photos(List.of("mop")).build()));
        JobPostDTO on = job(JobStatus.IN_PROGRESS, 40L, null, 5L, 6L), waiting = job(JobStatus.OPEN, 40L, null, 9L);
        fill(true, on, waiting);
        assertEquals("Mika Torres", on.getBooked().getName());
        assertEquals("face", on.getBooked().getAvatarUrl());
        assertEquals("mop", on.getBooked().getPhoto());
        assertEquals("0917", on.getBooked().getPhone());
        assertNull(waiting.getBooked().getPhoto(), "a deleted service has no picture");
        assertNull(waiting.getBooked().getPhone(), "no number before both accept");
        verify(users, times(1)).findAllById(any());
        fill(false, on);
        assertNull(on.getBooked().getPhone(), "the number is for the client");
    }

    @Test
    void aServiceBookingFallsBackToTheBusinessPicture() {
        ServiceProvider p = ServiceProvider.builder().id(3L).name("Aircon Pros").thumbnailImage("shop").owner(User.builder().id(8L).phone("0918").build()).build();
        p.getPackages().add(ServicePackage.builder().id(11L).image("aircon").build());
        when(providers.findAllById(any())).thenReturn(List.of(p));
        JobPostDTO with = job(JobStatus.IN_PROGRESS, null, 3L, 11L), without = job(JobStatus.COMPLETED, null, 3L, 12L);
        fill(true, with, without);
        assertEquals("aircon", with.getBooked().getPhoto());
        assertEquals("0918", with.getBooked().getPhone());
        assertEquals("shop", without.getBooked().getPhoto());
        assertNull(without.getBooked().getPhone());
        verifyNoInteractions(users, services);
    }

    @Test
    void openGigsStayAsTheyAre() {
        JobPostDTO gig = job(JobStatus.OPEN, null, null);
        gig.setOrderItems(null);
        fill(true, gig);
        assertNull(gig.getBooked());
        verifyNoInteractions(users, services, providers);
    }
}
