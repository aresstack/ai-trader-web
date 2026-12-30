package com.aresstack.aitrader.domain.replay;

/**
 * One day of a case as it may be seen: no date, the prices converted so that the day asked about
 * closed at 100, and the turnover in percent of what was usual before that day.
 *
 * @param day trading days from the day asked about: 0 is that day, negative ones lie before it
 */
public record SeenBar(int day, double open, double high, double low, double close, double volume) {
}
