package com.adib.fintrack.repository;

import com.adib.fintrack.entity.ProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ProfileRepository extends JpaRepository<ProfileEntity, Long> {

    Optional<ProfileEntity> findByEmailIgnoreCase(String email);
    Optional<ProfileEntity> findByActivationToken(String activationToken);
    Optional<ProfileEntity> findByPasswordResetToken(String passwordResetToken);

    // Only activated accounts: scheduled emails must never reach unverified addresses
    @Query("select p from ProfileEntity p where p.isActive = true")
    List<ProfileEntity> findAllActive();

}