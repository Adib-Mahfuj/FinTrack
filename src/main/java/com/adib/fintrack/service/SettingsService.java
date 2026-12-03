package com.adib.fintrack.service;

import com.adib.fintrack.dto.SettingsDto;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.entity.UserSettingsEntity;
import com.adib.fintrack.exception.ApiException;
import com.adib.fintrack.repository.UserSettingsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SettingsService {

    // Keep in sync with CURRENCIES in the frontend (src/util/currencySettings.js)
    private static final Set<String> CURRENCIES =
            Set.of("BDT", "USD", "EUR", "GBP", "INR", "AED", "SAR", "MYR", "SGD", "CAD", "AUD");
    private static final Set<String> CURRENCY_DISPLAYS = Set.of("CODE", "SYMBOL");
    private static final Set<String> NUMBER_FORMATS = Set.of("SOUTH_ASIAN", "INTERNATIONAL");
    private static final Set<String> WEEK_STARTS = Set.of("SATURDAY", "SUNDAY", "MONDAY");

    private final UserSettingsRepository settingsRepository;
    private final ProfileService profileService;

    // Settings of the current user; the defaults until the first save
    public SettingsDto getCurrentSettings() {
        ProfileEntity profile = profileService.getCurrentProfile();
        return settingsRepository.findById(profile.getId())
                .map(this::toDto)
                .orElseGet(SettingsService::defaults);
    }

    // Validates every field and saves them together
    @Transactional
    public SettingsDto updateCurrentSettings(SettingsDto request) {
        ProfileEntity profile = profileService.getCurrentProfile();

        String currency = requireOneOf(request.getCurrencyCode(), CURRENCIES, "currency");
        String display = requireOneOf(request.getCurrencyDisplay(), CURRENCY_DISPLAYS, "currency display");
        String format = requireOneOf(request.getNumberFormat(), NUMBER_FORMATS, "number format");
        String weekStart = requireOneOf(request.getWeekStart(), WEEK_STARTS, "first day of the week");

        settingsRepository.upsert(profile.getId(), currency, display, format, weekStart);

        return settingsRepository.findById(profile.getId())
                .map(this::toDto)
                .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Settings could not be saved"));
    }

    private static SettingsDto defaults() {
        return SettingsDto.builder()
                .currencyCode("BDT")
                .currencyDisplay("CODE")
                .numberFormat("SOUTH_ASIAN")
                .weekStart("SATURDAY")
                .build();
    }

    private static String requireOneOf(String value, Set<String> allowed, String label) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Unsupported " + label);
        }
        return normalized;
    }

    private SettingsDto toDto(UserSettingsEntity entity) {
        return SettingsDto.builder()
                .currencyCode(entity.getCurrencyCode())
                .currencyDisplay(entity.getCurrencyDisplay())
                .numberFormat(entity.getNumberFormat())
                .weekStart(entity.getWeekStart())
                .build();
    }
}