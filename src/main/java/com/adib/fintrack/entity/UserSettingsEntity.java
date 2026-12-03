package com.adib.fintrack.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "tbl_user_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserSettingsEntity {

    // Same value as the profile id: one settings row per user
    @Id
    @Column(name = "profile_id")
    private Long profileId;

    private String currencyCode;

    private String currencyDisplay;

    private String numberFormat;

    private String weekStart;
}