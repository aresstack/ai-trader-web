package com.aresstack.aitrader.application.sources;

/**
 * The question was the problem, not the source: it does not cover what was asked for, e.g. a company without
 * a listing in the USA. Such an answer says nothing about whether the source works.
 */
public class NotCovered extends IllegalStateException {
    public NotCovered(String message) {
        super(message);
    }
}
