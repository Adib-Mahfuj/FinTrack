package com.adib.fintrack.dto;

import java.time.LocalDateTime;

// One category as read for the data export
public record CategoryExportRow(
        Long id,
        String name,
        String type,
        String icon,
        LocalDateTime createdAt
) {
}