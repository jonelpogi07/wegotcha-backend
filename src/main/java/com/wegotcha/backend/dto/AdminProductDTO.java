package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.MerchantProduct;

import java.time.LocalDateTime;

public record AdminProductDTO(Long id, String name, String image, Double price, boolean inStock,
                              LocalDateTime updatedAt, Long merchantId, String merchantName) {
    public static AdminProductDTO of(MerchantProduct p) {
        return new AdminProductDTO(p.getId(), p.getName(), p.getImage(), p.getPrice(), Boolean.TRUE.equals(p.getInStock()),
            p.getUpdatedAt(), p.getMerchant().getId(), p.getMerchant().getName());
    }
}
