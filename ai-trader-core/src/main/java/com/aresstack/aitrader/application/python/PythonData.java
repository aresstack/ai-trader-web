package com.aresstack.aitrader.application.python;

import java.util.Map;

/**
 * What a script may ask the program for: prices, key figures, news, patterns, dates. Read only, and without any
 * question about an account, an order or a credential; there is nothing here that could answer one.
 */
@FunctionalInterface
public interface PythonData {
    /**
     * @param source   what is asked for, e.g. {@code prices}
     * @param question the arguments by name, as JSON knows them: text, number, flag or a list of these
     * @throws Missing when the program has no such data
     */
    PythonFrame answer(String source, Map<String, Object> question);

    /** The program has no such data; the message says so in the user's words and names what there is instead. */
    final class Missing extends RuntimeException {
        public Missing(String message) {
            super(message);
        }
    }
}
