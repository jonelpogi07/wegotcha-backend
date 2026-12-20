package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.NotificationMute;
import com.wegotcha.backend.domain.NotificationMuteId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

public interface NotificationMuteRepository extends JpaRepository<NotificationMute, NotificationMuteId> {
    boolean existsByUserIdAndCategory(Long userId, String category);
    List<NotificationMute> findByUserId(Long userId);
    @Transactional
    void deleteByUserIdAndCategory(Long userId, String category);
    @Transactional
    void deleteByUserId(Long userId);
}
