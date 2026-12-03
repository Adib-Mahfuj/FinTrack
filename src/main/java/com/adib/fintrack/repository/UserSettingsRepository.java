package com.adib.fintrack.repository;

import com.adib.fintrack.entity.UserSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserSettingsRepository extends JpaRepository<UserSettingsEntity, Long> {

    // Insert or update in one atomic statement, so two parallel first saves cannot collide
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO tbl_user_settings
                (profile_id, currency_code, currency_display, number_format, week_start, created_at, updated_at)
            VALUES
                (:profileId, :currencyCode, :currencyDisplay, :numberFormat, :weekStart, LOCALTIMESTAMP, LOCALTIMESTAMP)
            ON CONFLICT (profile_id) DO UPDATE SET
                currency_code = EXCLUDED.currency_code,
                currency_display = EXCLUDED.currency_display,
                number_format = EXCLUDED.number_format,
                week_start = EXCLUDED.week_start,
                updated_at = LOCALTIMESTAMP
            """, nativeQuery = true)
    int upsert(@Param("profileId") Long profileId,
               @Param("currencyCode") String currencyCode,
               @Param("currencyDisplay") String currencyDisplay,
               @Param("numberFormat") String numberFormat,
               @Param("weekStart") String weekStart);

    // Account deletion: the settings row must go before the profile row
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM UserSettingsEntity s WHERE s.profileId = :profileId")
    int deleteAllByProfileId(@Param("profileId") Long profileId);
}