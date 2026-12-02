package com.adib.fintrack.repository;

import com.adib.fintrack.dto.CategoryExportRow;
import com.adib.fintrack.entity.CategoryEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface CategoryRepository extends JpaRepository<CategoryEntity, Long> {

    List<CategoryEntity> findByProfileId(Long profileId);

    Optional<CategoryEntity> findByIdAndProfileId(Long id, Long profileId);

    List<CategoryEntity> findByTypeAndProfileId(String type, Long profileId);

    // Legacy name-only check; superseded by the type-aware methods below
    boolean existsByNameAndProfileId(String name, Long profileId);

    // Duplicate check: same user, same type, same name (case-insensitive)
    boolean existsByProfileIdAndTypeIgnoreCaseAndNameIgnoreCase(Long profileId, String type, String name);

    // Same check for updates, excluding the category being edited
    boolean existsByProfileIdAndTypeIgnoreCaseAndNameIgnoreCaseAndIdNot(Long profileId, String type, String name, Long id);

    // Account deletion: removes every category of a profile (incomes and expenses must be gone first)
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM CategoryEntity c WHERE c.profile.id = :profileId")
    int deleteAllByProfileId(@Param("profileId") Long profileId);

    // Data export: one batch of plain rows after the given id (keyset paging)
    @Query("SELECT new com.adib.fintrack.dto.CategoryExportRow(c.id, c.name, c.type, c.icon, c.createdAt) "
            + "FROM CategoryEntity c WHERE c.profile.id = :profileId AND c.id > :afterId ORDER BY c.id ASC")
    List<CategoryExportRow> findExportRows(
            @Param("profileId") Long profileId,
            @Param("afterId") Long afterId,
            Pageable pageable
    );
}