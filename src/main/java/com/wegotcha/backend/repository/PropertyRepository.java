package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Property;
import com.wegotcha.backend.domain.PropertyType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PropertyRepository extends JpaRepository<Property, Long> {
    java.util.List<Property> findByOwnerIdOrderByIdDesc(Long ownerId);

    long countByIsActiveTrue();

    long countByIsVerifiedFalseAndIsActiveTrue();

    @Query("SELECT p FROM Property p JOIN p.owner o WHERE " +
            "(:q = '' OR LOWER(p.name) LIKE LOWER(CONCAT('%', :q, '%')) " +
            "OR LOWER(o.email) LIKE LOWER(CONCAT('%', :q, '%')) " +
            "OR LOWER(o.firstName) LIKE LOWER(CONCAT('%', :q, '%')) " +
            "OR LOWER(o.lastName) LIKE LOWER(CONCAT('%', :q, '%'))) " +
            "AND (:verified IS NULL OR p.isVerified = :verified) " +
            "AND (:active IS NULL OR p.isActive = :active)")
    Page<Property> adminSearch(@Param("q") String q,
                               @Param("verified") Boolean verified,
                               @Param("active") Boolean active,
                               Pageable pageable);

    @Query("SELECT p FROM Property p WHERE " +
            "p.isVerified = true AND p.isActive = true AND p.owner.role <> com.wegotcha.backend.domain.Role.ADMIN AND " +
            "(:q = '' OR LOWER(p.name) LIKE LOWER(CONCAT('%', :q, '%')) " +
            "OR LOWER(COALESCE(p.description, '')) LIKE LOWER(CONCAT('%', :q, '%'))) " +
            "AND (:type IS NULL OR p.type = :type) " +
            "AND (:city = '' OR LOWER(TRIM(p.city)) = LOWER(TRIM(:city))) " +
            "AND (:barangay = '' OR LOWER(TRIM(p.barangay)) = LOWER(TRIM(:barangay))) " +
            "AND p.owner.id NOT IN :hiddenOwnerIds")
    Page<Property> search(@Param("q") String q,
                          @Param("type") PropertyType type,
                          @Param("city") String city,
                          @Param("barangay") String barangay,
                          @Param("hiddenOwnerIds") java.util.Collection<Long> hiddenOwnerIds,
                          Pageable pageable);
}
