package com.aresstack.aitrader.application.livetrading;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.QuoteState;

import java.time.Instant;
import java.util.Objects;

/**
 * What a binding acceptance would trade: price, currency, quantity and confirmed validity of the
 * quote, plus an equivalent limit order draft for the regular order review.
 */
public record AcceptancePreview(String id, QuoteState state, OrderDraft draft, Instant createdAt) {
    public AcceptancePreview {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    /** Created only by an explicit user action after the preview was shown. */
    public Confirmation confirm(Instant confirmedAt) {
        return new Confirmation(id, Objects.requireNonNull(confirmedAt, "confirmedAt"));
    }

    public record Confirmation(String previewId, Instant confirmedAt) {
        public Confirmation {
            Objects.requireNonNull(previewId, "previewId");
            Objects.requireNonNull(confirmedAt, "confirmedAt");
        }
    }
}
