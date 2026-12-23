package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.UserDTO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UserMapperTest {
    @Test
    void ownProfileCarriesRating() {
        UserDTO d = UserMapper.toDto(User.builder().id(23L).ratingAverage(4.75).ratingCount(4).build());
        assertEquals(4.75, d.getRatingAverage());
        assertEquals(4, d.getRatingCount());
    }

    @Test
    void showsIdVerifiedOnlyAfterAnApprovedId() {
        User u = User.builder().id(1L).build();
        assertEquals(false, UserMapper.toDto(u).getIdVerified());
        assertEquals(false, UserMapper.toSummary(u).getIdVerified());
        u.setIdVerifiedAt(java.time.LocalDateTime.now());
        assertEquals(true, UserMapper.toDto(u).getIdVerified());
        assertEquals(true, UserMapper.toSummary(u).getIdVerified());
    }

    @Test
    void ownProfileWithoutRatingsIsZero() {
        UserDTO d = UserMapper.toDto(User.builder().id(1L).ratingAverage(null).ratingCount(null).build());
        assertEquals(0.0, d.getRatingAverage());
        assertEquals(0, d.getRatingCount());
    }
}
