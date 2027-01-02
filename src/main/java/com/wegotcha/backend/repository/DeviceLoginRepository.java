package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.DeviceLogin;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

public interface DeviceLoginRepository extends JpaRepository<DeviceLogin, Long> {
    Optional<DeviceLogin> findByKeyHash(String keyHash);

    @Modifying @Transactional
    @Query("DELETE FROM DeviceLogin d WHERE d.id = :id AND d.userId = :userId")
    int deleteOwn(@Param("id") Long id, @Param("userId") Long userId);

    @Modifying @Transactional
    @Query("DELETE FROM DeviceLogin d WHERE d.lastUsedAt < :before")
    int deleteUnused(@Param("before") LocalDateTime before);

    void deleteByUserId(Long userId);
}
