-- V4: per-user display settings (currency, number format, first day of the week)
-- A row exists only after the user saves settings once; until then the service returns the defaults.
CREATE TABLE tbl_user_settings (
                                   profile_id       BIGINT      PRIMARY KEY,
                                   currency_code    VARCHAR(3)  NOT NULL,
                                   currency_display VARCHAR(10) NOT NULL,
                                   number_format    VARCHAR(20) NOT NULL,
                                   week_start       VARCHAR(10) NOT NULL,
                                   created_at       TIMESTAMP(6),
                                   updated_at       TIMESTAMP(6),
                                   CONSTRAINT fk_user_settings_profile FOREIGN KEY (profile_id) REFERENCES tbl_profiles (id),
                                   CONSTRAINT ck_user_settings_display CHECK (currency_display IN ('CODE', 'SYMBOL')),
                                   CONSTRAINT ck_user_settings_format CHECK (number_format IN ('SOUTH_ASIAN', 'INTERNATIONAL')),
                                   CONSTRAINT ck_user_settings_week CHECK (week_start IN ('SATURDAY', 'SUNDAY', 'MONDAY'))
);