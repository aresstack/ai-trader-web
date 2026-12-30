package com.aresstack.aitrader.application.python;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/** A room that answers what the test laid out for it. */
final class FakeRoom implements PythonRoom {
    final Deque<PythonReport> answers = new ArrayDeque<>();
    PythonScript last;
    int warmed;
    int stopped;
    boolean closed;
    Runnable during = () -> {
    };

    static PythonReport ok(PythonReport.Part... parts) {
        return new PythonReport(PythonReport.End.OK, "", List.of(), List.of(parts), List.of(), List.of(), 1.25, false);
    }

    static PythonReport failed(String error, String... place) {
        return new PythonReport(PythonReport.End.ERROR, error, List.of(place), List.of(), List.of(), List.of(), 0.5, false);
    }

    @Override public void warmUp() {
        warmed++;
    }

    @Override public PythonReport run(PythonScript script) {
        last = script;
        during.run();
        return answers.isEmpty() ? ok() : answers.poll();
    }

    @Override public void stop() {
        stopped++;
    }

    @Override public Optional<String> obstacle() {
        return Optional.empty();
    }

    @Override public void close() {
        closed = true;
    }
}
