package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.RoomType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RoomTypeRepository extends JpaRepository<RoomType, Long> {
    java.util.List<RoomType> findByPropertyIdOrderByIdAsc(Long propertyId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RoomType r WHERE r.id = :id")
    Optional<RoomType> findByIdForUpdate(@Param("id") Long id);
}
