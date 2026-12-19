/**
 * Geometry of the analytical chart drawings (Fibonacci, Gann, linear regression), free of any UI.
 *
 * <p>All calculations work on a plain numeric time position {@code x} and a price {@code y}. The
 * desktop chart passes the (fractional) candle index of its index based time axis, another client
 * may pass epoch milliseconds. Screen geometry such as arcs, whose radius depends on the aspect
 * ratio of the plot, is computed from distances the caller measures in its own coordinates.
 */
package com.aresstack.aitrader.analysis.drawing.analytics;
