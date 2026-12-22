package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.ServiceProvider;
import com.wegotcha.backend.domain.User;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ServiceProviderMapperTest {

    @Test
    void ownerDtoHasBasePinPublicDoesNot() {
        ServiceProvider p = ServiceProvider.builder()
                .owner(User.builder().id(1L).build())
                .lat(15.2)
                .lng(120.5)
                .packages(new ArrayList<>())
                .build();

        assertNull(ServiceProviderMapper.toDto(p, true).getLat());
        assertNull(ServiceProviderMapper.toDto(p, false).getLng());
        assertEquals(15.2, ServiceProviderMapper.toOwnerDto(p).getLat());
        assertEquals(120.5, ServiceProviderMapper.toOwnerDto(p).getLng());
    }

    @Test
    void serviceListingDistanceFromHomePin() {
        ServiceProvider pinned = ServiceProvider.builder()
                .owner(User.builder().id(1L).build()).lat(15.5000).lng(120.5900).packages(new ArrayList<>()).build();
        ServiceProvider unpinned = ServiceProvider.builder()
                .owner(User.builder().id(1L).build()).packages(new ArrayList<>()).build();
        User withHome = User.builder().id(2L).homeLat(15.4900).homeLng(120.5900).build();
        User noHome = User.builder().id(3L).build();

        var dto = ServiceProviderMapper.toDto(pinned, false, withHome);
        assertEquals(1.1, dto.getDistanceKm());
        assertNull(dto.getLat());
        assertNull(dto.getLng());
        assertNull(ServiceProviderMapper.toDto(pinned, false, null).getDistanceKm());
        assertNull(ServiceProviderMapper.toDto(pinned, false, noHome).getDistanceKm());
        assertNull(ServiceProviderMapper.toDto(unpinned, false, withHome).getDistanceKm());
    }

    @Test
    void clientsSeeTheFeePercentBeforeBooking() {
        ServiceProvider standard = ServiceProvider.builder()
                .owner(User.builder().id(1L).build()).packages(new ArrayList<>()).build();
        ServiceProvider custom = ServiceProvider.builder()
                .owner(User.builder().id(1L).build()).completionFeePercent(5).packages(new ArrayList<>()).build();

        assertEquals(10, ServiceProviderMapper.toDto(standard, true).getServiceFeePercent());
        assertEquals(5, ServiceProviderMapper.toDto(custom, true).getServiceFeePercent());
    }
}
