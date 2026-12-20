package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.RoomBlock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface RoomBlockRepository extends JpaRepository<RoomBlock, Long> {
    List<RoomBlock> findByRoomTypeIdOrderByStartDateAsc(Long roomTypeId);

    @Query("SELECT k FROM RoomBlock k WHERE k.roomType.id = :roomTypeId " +
            "AND k.startDate < :end AND k.endDate > :start")
    List<RoomBlock> findOverlapping(@Param("roomTypeId") Long roomTypeId,
                                    @Param("start") LocalDate start,
                                    @Param("end") LocalDate end);
}
