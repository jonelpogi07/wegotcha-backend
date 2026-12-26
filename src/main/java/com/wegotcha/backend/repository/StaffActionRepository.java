package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.BusinessKind;
import com.wegotcha.backend.domain.StaffAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StaffActionRepository extends JpaRepository<StaffAction, Long> {
    List<StaffAction> findTop50ByKindAndBusinessIdOrderByIdDesc(BusinessKind kind, Long businessId);
}
