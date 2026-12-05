-- V8: remember that a user finished or skipped the welcome setup (NULL = still to show)
ALTER TABLE tbl_profiles
    ADD COLUMN welcome_completed_at TIMESTAMP(6);

-- The welcome setup is for accounts that are created from this release on:
-- everybody who is already active has seen the app and skips it
UPDATE tbl_profiles
SET welcome_completed_at = LOCALTIMESTAMP
WHERE is_active;