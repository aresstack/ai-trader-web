package com.aresstack.aitrader.application.python;

import java.util.List;

/**
 * How a chart is drawn, so that it looks like a part of the program. The series colours keep their order: neighbours
 * stay apart for every kind of colour vision, which was checked for both surfaces.
 *
 * @param width of the page the chart will stand on, in units of the screen; its letters are readable at this width
 */
public record PythonLook(String surface, String ink, String muted, String grid, List<String> series, int width) {
    public static final PythonLook DARK = new PythonLook("#252930", "#e3e7ed", "#989faa", "#363b45",
            List.of("#338ced", "#e76624", "#00a888", "#d28e05", "#e24d8b", "#0aac23", "#9887ef", "#eb6263"), 860);
    public static final PythonLook LIGHT = new PythonLook("#ffffff", "#222222", "#555555", "#e3e6ea",
            List.of("#257de0", "#f47230", "#00b894", "#f2a600", "#ee7fac", "#008a17", "#6a4ce2", "#ec4647"), 860);

    public PythonLook {
        series = List.copyOf(series);
        width = Math.max(480, Math.min(1200, width));
    }

    public PythonLook withWidth(int other) {
        return new PythonLook(surface, ink, muted, grid, series, other);
    }
}
