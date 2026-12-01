package com.adib.fintrack.util;

import com.adib.fintrack.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PageParamsTest {

    private static final Sort SORT = Sort.by(Sort.Order.desc("date"), Sort.Order.desc("id"));

    @Test
    void missingValuesFallBackToFirstPageAndDefaultSize() {
        Pageable pageable = PageParams.of(null, null, SORT);

        assertEquals(0, pageable.getPageNumber());
        assertEquals(PageParams.DEFAULT_SIZE, pageable.getPageSize());
    }

    @Test
    void keepsRequestedPageAndSize() {
        Pageable pageable = PageParams.of(3, 50, SORT);

        assertEquals(3, pageable.getPageNumber());
        assertEquals(50, pageable.getPageSize());
    }

    @Test
    void capsOversizedPageSize() {
        Pageable pageable = PageParams.of(0, 5000, SORT);

        assertEquals(PageParams.MAX_SIZE, pageable.getPageSize());
    }

    @Test
    void keepsTheServerChosenSort() {
        Pageable pageable = PageParams.of(0, 20, SORT);

        assertEquals(SORT, pageable.getSort());
    }

    @Test
    void rejectsNegativePage() {
        ApiException error = assertThrows(ApiException.class, () -> PageParams.of(-1, 20, SORT));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void rejectsSizeBelowOne() {
        ApiException error = assertThrows(ApiException.class, () -> PageParams.of(0, 0, SORT));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }
}