package com.aresstack.aitrader.application.ideas.depots;

import java.time.LocalDate;

/** What the money was worth at the end of a day, in euros. */
public record DepotPoint(LocalDate day, double value) {
}
