package com.codereview.backend.dashboard;

import java.util.List;
import org.springframework.data.domain.Page;

/** {@code page} counts from 0. */
public record PageView<T>(List<T> items, int page, int totalPages, long total) {

    static <T> PageView<T> of(Page<T> page) {
        return new PageView<>(page.getContent(), page.getNumber(), page.getTotalPages(), page.getTotalElements());
    }
}
