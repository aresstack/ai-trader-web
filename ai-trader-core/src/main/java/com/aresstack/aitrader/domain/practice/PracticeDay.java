package com.aresstack.aitrader.domain.practice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** What a practice account was worth at the end of a day, cash and positions together, in euros. */
public record PracticeDay(LocalDate day, BigDecimal value) {
    public PracticeDay {
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(value, "value");
    }
}
