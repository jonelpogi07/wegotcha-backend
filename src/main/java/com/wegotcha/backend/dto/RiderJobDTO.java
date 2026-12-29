package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.OrderItem;
import com.wegotcha.backend.domain.RiderPaymentMethod;

import java.time.LocalDateTime;
import java.util.List;

/** One job in a rider's feed. kind is always "DELIVERY" (merchant order). */
public record RiderJobDTO(String kind, Long id, String pickupLabel, double pickupLat, double pickupLng,
                          String dropoffLabel, String dropoffBarangay, String dropoffCity, double distanceToPickupKm, double tripKm, int deliveryFee,
                          double orderTotal, double itemSubtotal, double serviceFee, Integer feePercent,
                          RiderPaymentMethod paymentMethod, LocalDateTime searchStartedAt, LocalDateTime riderDeliveredAt, List<OrderItem> items,
                          String merchantImage, String photo) {}
