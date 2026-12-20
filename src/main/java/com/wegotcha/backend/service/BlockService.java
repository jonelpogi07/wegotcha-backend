package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.domain.UserBlock;
import com.wegotcha.backend.dto.UserSummaryDTO;
import com.wegotcha.backend.mapper.UserMapper;
import com.wegotcha.backend.repository.UserBlockRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class BlockService {
    private final UserBlockRepository blockRepo;
    private final UserRepository userRepo;

    @Transactional
    public void block(User by, Long targetId) {
        if (targetId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a user to block");
        if (targetId.equals(by.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot block yourself");
        }
        User target = userRepo.findById(targetId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (target.getRole() == Role.ADMIN || by.getRole() == Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Admin accounts cannot be blocked");
        }
        if (blockRepo.existsByBlockerIdAndBlockedId(by.getId(), targetId)) return;
        blockRepo.save(UserBlock.builder().blocker(by).blocked(target).build());
    }

    @Transactional
    public void unblock(User by, Long targetId) {
        blockRepo.findByBlockerIdAndBlockedId(by.getId(), targetId)
            .ifPresent(blockRepo::delete);
    }

    /** Both directions: a block hides content whichever side started it. */
    public Set<Long> blockedEitherWay(Long userId) {
        Set<Long> ids = new HashSet<>();
        if (userId == null) return ids;
        for (UserBlock b : blockRepo.findByBlockerIdOrBlockedId(userId, userId)) {
            Long other = b.getBlocker().getId().equals(userId) ? b.getBlocked().getId() : b.getBlocker().getId();
            ids.add(other);
        }
        return ids;
    }

    /**
     * Owners whose listings the viewer must not see in search. Never empty: SQL "NOT IN ()" is invalid,
     * so a non-existent id stands in when nobody is blocked.
     */
    public java.util.Collection<Long> hiddenOwnerIds(User viewer) {
        Set<Long> ids = viewer == null ? new HashSet<>() : blockedEitherWay(viewer.getId());
        if (ids.isEmpty()) ids.add(-1L);
        return ids;
    }

    /** A blocked user's profile and listings read as missing (404) to the other side, whichever side blocked. */
    public void hideIfBlocked(User viewer, Long ownerId) {
        if (viewer != null && isBlocked(viewer.getId(), ownerId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    public boolean isBlocked(Long a, Long b) {
        if (a == null || b == null) return false;
        return blockRepo.existsByBlockerIdAndBlockedId(a, b)
            || blockRepo.existsByBlockerIdAndBlockedId(b, a);
    }

    public List<UserSummaryDTO> listBlocked(User by) {
        return blockRepo.findByBlockerIdOrderByCreatedAtDesc(by.getId()).stream()
            .map(b -> UserMapper.toSummary(b.getBlocked()))
            .toList();
    }
}
