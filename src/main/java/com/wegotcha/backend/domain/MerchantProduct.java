package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "merchant_products", indexes = {
        @Index(name = "idx_product_merchant", columnList = "merchant_id"),
        @Index(name = "idx_product_in_stock", columnList = "in_stock")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MerchantProduct {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Merchant merchant;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(length = 1000)
    private String description;
    @Column(length = 1000)
    private String image;
    @Column(nullable = false)
    private Double price;
    @Column(name = "in_stock", nullable = false)
    @Builder.Default
    private Boolean inStock = true;
    @Builder.Default
    private Integer sortOrder = 0;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    @Builder.Default
    private LocalDateTime updatedAt = ManilaTime.now();
}
