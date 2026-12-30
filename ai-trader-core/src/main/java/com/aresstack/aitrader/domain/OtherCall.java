package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A call of the same house on another share, as far as its headline tells it.
 *
 * @param date           day of the call, null when not shown
 * @param share          name of the share, empty when the headline does not name one
 * @param code           ISIN of the share, or its WKN when the page only knows that one; empty when it knows neither
 * @param recommendation the advice, {@link AnalystRating.Recommendation#OTHER} when not named
 * @param target         price target, null when not named
 * @param title          the headline, cut off where the page cuts it off
 * @param link           the provider's page about this call, or empty
 */
public record OtherCall(LocalDate date, String share, String code, AnalystRating.Recommendation recommendation, BigDecimal target, String currency,
                        String title, String link) {
    public OtherCall {
        share = share == null ? "" : share;
        code = code == null ? "" : code;
        recommendation = recommendation == null ? AnalystRating.Recommendation.OTHER : recommendation;
        currency = currency == null ? "" : currency;
        title = title == null ? "" : title;
        link = link == null ? "" : link;
    }
}
