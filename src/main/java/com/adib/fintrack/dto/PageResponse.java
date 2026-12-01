package com.adib.fintrack.dto;

import org.springframework.data.domain.Page;

import java.math.BigDecimal;
import java.util.List;

/**
 * Stable JSON shape for paged lists. {@code page} is 0-based.
 * {@code totalAmount} is the sum over the whole result set and is only filled by the filter endpoint.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        BigDecimal totalAmount
) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages(), null);
    }

    public PageResponse<T> withTotalAmount(BigDecimal amount) {
        return new PageResponse<>(content, page, size, totalElements, totalPages, amount);
    }
}