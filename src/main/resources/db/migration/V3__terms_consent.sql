-- V3: record when and to which version of the Terms and Privacy Policy a user agreed at sign-up
ALTER TABLE tbl_profiles
    ADD COLUMN terms_accepted_at TIMESTAMP(6),
    ADD COLUMN terms_version     VARCHAR(20);