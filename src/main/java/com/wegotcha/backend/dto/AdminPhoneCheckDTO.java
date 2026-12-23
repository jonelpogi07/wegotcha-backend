package com.wegotcha.backend.dto;

import java.time.LocalDateTime;

public record AdminPhoneCheckDTO(Long id, Long userId, String userName, String phone, String code,
                                 LocalDateTime createdAt, LocalDateTime sentAt) {}
