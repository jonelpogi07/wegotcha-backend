package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.AdminAction;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminActionRepository extends JpaRepository<AdminAction, Long> {
}
