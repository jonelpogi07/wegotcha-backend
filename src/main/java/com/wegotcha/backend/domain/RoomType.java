package com.wegotcha.backend.domain;

import jakarta.persistence.*;
import lombok.*;

import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "room_types", indexes = @Index(name = "idx_room_type_property", columnList = "property_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RoomType {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Property property;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(length = 2000)
    private String description;
    @ElementCollection
    @CollectionTable(name = "room_type_photos", joinColumns = @JoinColumn(name = "room_type_id"))
    @Column(name = "photo_url", length = 1000)
    @org.hibernate.annotations.BatchSize(size = 100)
    @Builder.Default
    private List<String> photos = new ArrayList<>();
    @Column(nullable = false)
    private Double pricePerNight;
    @Column(nullable = false)
    private Integer maxGuests;
    @Column(nullable = false)
    private Integer unitCount;
    @Column(name = "is_active", nullable = false, columnDefinition = "boolean default true")
    @Builder.Default
    private Boolean isActive = true;
}
