package com.adib.fintrack.repository;

import com.adib.fintrack.entity.ProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProfileRepository extends JpaRepository<ProfileEntity, Long> {

    // Written as lower(...) on purpose: the derived "IgnoreCase" query would use upper(...),
    // which the lower(email) unique index (V1__init_schema.sql) cannot serve
    @Query("select p from ProfileEntity p where lower(p.email) = lower(:email)")
    Optional<ProfileEntity> findByEmailIgnoreCase(@Param("email") String email);

    Optional<ProfileEntity> findByActivationToken(String activationToken);
    Optional<ProfileEntity> findByPasswordResetToken(String passwordResetToken);

    // Only activated accounts: scheduled emails must never reach unverified addresses
    @Query("select p from ProfileEntity p where p.isActive = true")
    List<ProfileEntity> findAllActive();

}