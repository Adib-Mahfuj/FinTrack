package com.adib.fintrack.util;

import com.adib.fintrack.exception.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

/**
 * Builds a Pageable from request values. The sort is always chosen by the server,
 * so a client can never order by an arbitrary property.
 */
public final class PageParams {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    private PageParams() {
    }

    // page is 0-based; a missing value falls back to the default, an oversized size is capped
    public static Pageable of(Integer page, Integer size, Sort sort) {
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_SIZE : size;

        if (pageNumber < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Page must be 0 or greater");
        }
        if (pageSize < 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Size must be at least 1");
        }

        return PageRequest.of(pageNumber, Math.min(pageSize, MAX_SIZE), sort);
    }
}