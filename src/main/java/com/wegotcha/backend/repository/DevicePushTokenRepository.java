package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.DevicePushToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;

public interface DevicePushTokenRepository extends JpaRepository<DevicePushToken, Long> {
    List<DevicePushToken> findByUserId(Long userId);
    Optional<DevicePushToken> findByToken(String token);
    @Transactional
    void deleteByToken(String token);
    @Transactional
    void deleteByUserId(Long userId);
}
