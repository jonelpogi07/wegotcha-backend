package com.wegotcha.backend.dto;

/** NONE, REQUESTED (waiting for the text), SENT (type the code) or VERIFIED. */
public record PhoneCheckDTO(String status, String phone) {}
