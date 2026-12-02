package com.adib.fintrack.account;

import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.service.UnactivatedAccountCleanupService;
import com.adib.fintrack.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnactivatedCleanupIntegrationTest extends PostgresTestBase {

    @Autowired
    private UnactivatedAccountCleanupService cleanupService;

    @Autowired
    private DataSource dataSource;

    @Test
    void deletesOnlyAccountsThatStayedUnactivatedForMoreThanThirtyDays() throws Exception {
        ProfileEntity stale = createInactiveUser("stale");
        ProfileEntity recent = createInactiveUser("recent");
        ProfileEntity oldButActive = createUser("oldactive");

        // @UpdateTimestamp overwrites the value on every save, so the age is set with plain SQL
        setUpdatedAt(stale, 31);
        setUpdatedAt(recent, 29);
        setUpdatedAt(oldButActive, 90);

        int deleted = cleanupService.deleteExpired();

        assertTrue(deleted >= 1);
        assertFalse(profileRepository.existsById(stale.getId()));
        assertTrue(profileRepository.existsById(recent.getId()));
        // An activated account is never touched, however old
        assertTrue(profileRepository.existsById(oldButActive.getId()));
    }

    private void setUpdatedAt(ProfileEntity profile, int daysAgo) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE tbl_profiles SET updated_at = ? WHERE id = ?")) {
            statement.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now().minusDays(daysAgo)));
            statement.setLong(2, profile.getId());
            statement.executeUpdate();
        }
    }
}