package com.adib.fintrack.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Request and response body of /settings
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SettingsDto {
    private String currencyCode;
    private String currencyDisplay;
    private String numberFormat;
    private String weekStart;
}