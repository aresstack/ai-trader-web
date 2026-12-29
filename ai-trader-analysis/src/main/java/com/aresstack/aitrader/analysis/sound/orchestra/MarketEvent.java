package com.aresstack.aitrader.analysis.sound.orchestra;

/**
 * Something that happened just now and is worth a sentence.
 *
 * @param key       names this very event; the same key is not played again for a quarter of an hour
 * @param direction where the event points, for nothing but the log: the witnesses answer in their own direction
 * @param weight    what goes first when several things happen at once; the higher the earlier
 * @param phrase    its notes, written by the source from the real figures of the event
 * @param answered  whether the indicators answer it and the phrase ends at home or away
 */
public record MarketEvent(String key, Direction direction, int weight, Sentence phrase, boolean answered) {
}
