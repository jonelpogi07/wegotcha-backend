package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.AdminAction;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.AdminActionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAuditService {
    private final AdminActionRepository repo;
    private final CurrentUser currentUser;

    @Transactional
    public void record(String action, String targetType, Long targetId, String details) {
        User actor = currentUser.getOrNull();
        repo.save(AdminAction.builder()
            .actor(actor != null ? actor.getEmail() : "system")
            .action(action)
            .targetType(targetType)
            .targetId(targetId)
            .details(details)
            .build());
    }
}
