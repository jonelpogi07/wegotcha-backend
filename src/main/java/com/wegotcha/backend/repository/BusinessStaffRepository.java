package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.BusinessKind;
import com.wegotcha.backend.domain.BusinessStaff;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BusinessStaffRepository extends JpaRepository<BusinessStaff, Long> {
    Optional<BusinessStaff> findByKindAndBusinessIdAndUserId(BusinessKind kind, Long businessId, Long userId);
    boolean existsByKindAndBusinessIdAndUserIdAndActiveTrue(BusinessKind kind, Long businessId, Long userId);
    List<BusinessStaff> findByKindAndBusinessIdOrderById(BusinessKind kind, Long businessId);
    List<BusinessStaff> findByKindAndBusinessIdAndActiveTrue(BusinessKind kind, Long businessId);
    List<BusinessStaff> findByUserIdOrderById(Long userId);
    List<BusinessStaff> findByUserIdAndKindAndActiveTrue(Long userId, BusinessKind kind);
    void deleteByUserId(Long userId);
    void deleteByKindAndBusinessId(BusinessKind kind, Long businessId);
}
