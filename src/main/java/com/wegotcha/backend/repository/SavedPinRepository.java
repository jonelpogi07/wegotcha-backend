package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.SavedPin;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SavedPinRepository extends JpaRepository<SavedPin, Long> {
    List<SavedPin> findByUserIdOrderByNameAscIdAsc(Long userId);

    long countByUserId(Long userId);

    void deleteByIdAndUserId(Long id, Long userId);

    void deleteByUserId(Long userId);
}
