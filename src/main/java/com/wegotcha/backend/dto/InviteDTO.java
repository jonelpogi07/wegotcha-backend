package com.wegotcha.backend.dto;

/** @param on false while the admin has both amounts at 0 */
public record InviteDTO(boolean on, String code, int inviterCoins, int friendCoins, int joined, int finished, int earned) {}
