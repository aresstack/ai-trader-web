package com.aresstack.aitrader.application.python;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * One script to run.
 *
 * @param code the Python code
 * @param now  the program's present in the user's time zone; the script takes it for today
 * @param look the colours its charts are drawn in
 */
public record PythonScript(String code, LocalDateTime now, PythonLook look) {
    public PythonScript {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(look, "look");
    }
}
