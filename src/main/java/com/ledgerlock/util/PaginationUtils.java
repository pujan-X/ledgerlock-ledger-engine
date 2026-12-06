package com.ledgerlock.util;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;

/**
 * Caps pagination sizes and validates sort properties against an explicit allow-list
 * to prevent memory/CPU DoS or arbitrary column probing.
 */
public final class PaginationUtils {

    public static final int MAX_PAGE_SIZE = 100;

    private PaginationUtils() {
    }

    public static Pageable sanitize(Pageable pageable, Set<String> allowedSortProperties, Sort defaultSort) {
        int page = Math.max(0, pageable.getPageNumber());
        int size = Math.min(Math.max(1, pageable.getPageSize()), MAX_PAGE_SIZE);

        Sort sort = pageable.getSort();
        if (sort.isUnsorted()) {
            return PageRequest.of(page, size, defaultSort);
        }

        for (Sort.Order order : sort) {
            if (!allowedSortProperties.contains(order.getProperty())) {
                throw new IllegalArgumentException(
                        "Unsupported sort property '" + order.getProperty() + "'. Allowed: " + allowedSortProperties
                );
            }
        }
        return PageRequest.of(page, size, sort);
    }
}
