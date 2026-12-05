package com.adib.fintrack.repository;

import com.adib.fintrack.entity.ProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ProfileRepository extends JpaRepository<ProfileEntity, Long> {

    // Written as lower(...) on purpose: the derived "IgnoreCase" query would use upper(...),
    // which the lower(email) unique index (V1__init_schema.sql) cannot serve
    @Query("select p from ProfileEntity p where lower(p.email) = lower(:email)")
    Optional<ProfileEntity> findByEmailIgnoreCase(@Param("email") String email);

    Optional<ProfileEntity> findByActivationToken(String activationToken);
    Optional<ProfileEntity> findByPasswordResetToken(String passwordResetToken);

    // Sets the new password and consumes the reset token in one atomic statement. Returns 0 when the token
    // is unknown, already used or expired, so a token can never be used twice, even by parallel requests.
    // A bulk update skips @UpdateTimestamp, hence updatedAt is set here.
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("""
            update ProfileEntity p
            set p.password = :password,
                p.passwordChangedAt = :now,
                p.updatedAt = :now,
                p.passwordResetToken = null,
                p.passwordResetExpiresAt = null
            where p.passwordResetToken = :tokenHash
              and p.passwordResetExpiresAt > :now
              and p.isActive = true
            """)
    int resetPasswordByToken(@Param("tokenHash") String tokenHash,
                             @Param("password") String password,
                             @Param("now") LocalDateTime now);

    // Activates an account that is still inactive. Returns 1 only for the single request that really changed it,
    // so a repeated click on the link (or two parallel clicks) can never run the first-activation work twice.
    // A bulk update skips @UpdateTimestamp, hence updatedAt is set here.
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ProfileEntity p
            set p.isActive = true,
                p.updatedAt = :now
            where p.id = :profileId
              and (p.isActive = false or p.isActive is null)
            """)
    int activateIfInactive(@Param("profileId") Long profileId, @Param("now") LocalDateTime now);

    // Hides the getting-started checklist; the first call wins and later calls change nothing
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ProfileEntity p
            set p.onboardingDismissedAt = :now
            where p.id = :profileId
              and p.onboardingDismissedAt is null
            """)
    int markOnboardingDismissed(@Param("profileId") Long profileId, @Param("now") LocalDateTime now);

    // Marks the welcome setup as finished; the first call wins and later calls change nothing
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ProfileEntity p
            set p.welcomeCompletedAt = :now
            where p.id = :profileId
              and p.welcomeCompletedAt is null
            """)
    int markWelcomeCompleted(@Param("profileId") Long profileId, @Param("now") LocalDateTime now);

    // Only activated accounts: scheduled emails must never reach unverified addresses
    @Query("select p from ProfileEntity p where p.isActive = true")
    List<ProfileEntity> findAllActive();

    // Account deletion: the profile row itself (its incomes, expenses and categories must be gone first)
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from ProfileEntity p where p.id = :profileId")
    int deleteProfileById(@Param("profileId") Long profileId);

    // Accounts that never activated their email and were last touched before the cutoff.
    // They cannot sign in, so they own no categories, incomes or expenses.
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from ProfileEntity p where p.isActive = false and p.updatedAt < :cutoff")
    int deleteUnactivatedUpdatedBefore(@Param("cutoff") LocalDateTime cutoff);

}