package com.aresstack.aitrader.domain.school;

import java.util.Objects;

/** Where a statement comes from that may change: an official page, with its address. */
public record Source(String title, String url) {
    public Source {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(url, "url");
    }
}
