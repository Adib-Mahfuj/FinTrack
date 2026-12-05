-- V7: remember that a user hid the getting-started checklist (NULL = still shown)
ALTER TABLE tbl_profiles
    ADD COLUMN onboarding_dismissed_at TIMESTAMP(6);

-- The checklist is for accounts that are created from this release on:
-- everybody who is already active starts with it hidden
UPDATE tbl_profiles
SET onboarding_dismissed_at = LOCALTIMESTAMP
WHERE is_active;