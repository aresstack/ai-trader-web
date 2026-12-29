/**
 * The market music as a small orchestra, computed from fixed rules: the running price is the lead voice,
 * every other track is reserved for one kind of information and speaks only when it has something to say.
 *
 * <p>How a piece comes about: the analysis of the closed candles ({@link Composer#analyse}) says where the
 * market stands, every {@link EventSource} says what happened just now, and the {@link Composer} puts what
 * meets into one {@link Sentence} in a fixed word order: the event, the answers of the indicators, the
 * ending at home or away. The same data always give the same piece; nothing is random and nothing looks ahead.
 *
 * <p>To let the music report something new, write an {@link EventSource} and add it to
 * {@link EventSources#standard()}. It then appears in the menu of the music by itself and can be switched off there.
 */
package com.aresstack.aitrader.analysis.sound.orchestra;
