package com.aresstack.aitrader.adapter.python;

import java.time.Duration;

/**
 * What a script may use up.
 *
 * @param calculating how long one script may calculate; waiting for the program's data does not count
 * @param memory      bytes the interpreter may take, itself and all libraries included
 * @param data        how long one question for data may take
 * @param starting    how long the browser and the interpreter may need to get ready
 * @param idle        after how long without a script the browser is closed
 */
record PythonLimits(Duration calculating, long memory, Duration data, Duration starting, Duration idle) {
    static final PythonLimits STANDARD = new PythonLimits(Duration.ofSeconds(60), 1536L << 20, Duration.ofSeconds(60),
            Duration.ofSeconds(90), Duration.ofMinutes(15));
}
