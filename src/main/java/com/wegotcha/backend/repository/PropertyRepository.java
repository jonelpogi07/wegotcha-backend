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
            "(:q = '' OR LOCATE(LOWER(:q), LOWER(p.name)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(o.email)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(CONCAT(COALESCE(o.firstName, ''), ' ', COALESCE(o.lastName, '')))) > 0) " +
            "AND (:verified IS NULL OR p.isVerified = :verified) " +
            "AND (:active IS NULL OR p.isActive = :active)")
    Page<Property> adminSearch(@Param("q") String q,
                               @Param("verified") Boolean verified,
                               @Param("active") Boolean active,
                               Pageable pageable);

    @Query("SELECT p FROM Property p WHERE " +
            "p.isVerified = true AND p.isActive = true AND p.owner.role <> com.wegotcha.backend.domain.Role.ADMIN AND COALESCE(p.owner.enabled, true) = true AND " +
            "(:q = '' OR LOCATE(LOWER(:q), LOWER(p.name)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(COALESCE(p.description, ''))) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(p.barangay)) > 0 OR LOCATE(LOWER(:q), LOWER(p.city)) > 0) " +
            "AND (:type IS NULL OR p.type = :type) " +
            "AND (:city = '' OR LOWER(TRIM(p.city)) = LOWER(TRIM(:city))) " +
            "AND (:barangay = '' OR LOWER(TRIM(p.barangay)) = LOWER(TRIM(:barangay))) " +
            "AND p.owner.id NOT IN :hiddenOwnerIds " +
            "AND (:savedBy IS NULL OR p.id IN (SELECT f.businessId FROM Favorite f WHERE f.userId = :savedBy AND f.kind = com.wegotcha.backend.domain.SavedKind.PROPERTY))")
    Page<Property> search(@Param("q") String q,
                          @Param("type") PropertyType type,
                          @Param("city") String city,
                          @Param("barangay") String barangay,
                          @Param("hiddenOwnerIds") java.util.Collection<Long> hiddenOwnerIds,
                          @Param("savedBy") Long savedBy,
                          Pageable pageable);
}
