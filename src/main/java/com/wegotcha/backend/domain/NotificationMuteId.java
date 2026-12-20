package com.wegotcha.backend.domain;

import java.io.Serializable;
import java.util.Objects;

public class NotificationMuteId implements Serializable {
    private Long userId;
    private String category;

    public NotificationMuteId() {}

    public NotificationMuteId(Long userId, String category) {
        this.userId = userId;
        this.category = category;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NotificationMuteId other)) return false;
        return Objects.equals(userId, other.userId) && Objects.equals(category, other.category);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, category);
    }
}
