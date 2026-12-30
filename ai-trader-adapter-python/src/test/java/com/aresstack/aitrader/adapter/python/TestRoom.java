package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.python.PythonLook;
import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.PythonScript;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The room as the tests use it: a real browser, invented data and short limits. */
final class TestRoom {
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 30, 9, 15);

    private TestRoom() {
    }

    /** Whether there is a browser to test with; the build machines have one, a bare container may not. */
    static boolean browser() {
        return BrowserChoice.get().current().installed();
    }

    static BrowserPythonRoom open(PythonLimits limits) {
        return new BrowserPythonRoom(() -> BrowserChoice.get().current(), TestRoom::data, limits);
    }

    static PythonLimits limits(Duration calculating) {
        return new PythonLimits(calculating, PythonLimits.STANDARD.memory(), Duration.ofSeconds(5), Duration.ofSeconds(120), Duration.ofMinutes(5));
    }

    static PythonReport run(BrowserPythonRoom room, String code) {
        return room.run(new PythonScript(code, NOW, PythonLook.DARK));
    }

    /** The printed text of a report. */
    static String text(PythonReport report) {
        return report.parts().stream().filter(PythonReport.Text.class::isInstance).map(part -> ((PythonReport.Text) part).text())
                .collect(Collectors.joining());
    }

    static PythonReport.Table table(PythonReport report) {
        return (PythonReport.Table) report.parts().stream().filter(PythonReport.Table.class::isInstance).findFirst()
                .orElseThrow(() -> new AssertionError("no table: " + report.end() + " " + report.error() + " " + report.place()));
    }

    static PythonReport.Picture picture(PythonReport report) {
        return (PythonReport.Picture) report.parts().stream().filter(PythonReport.Picture.class::isInstance).findFirst()
                .orElseThrow(() -> new AssertionError("no picture: " + report.end() + " " + report.error() + " " + report.place()));
    }

    /** Invented prices: a calm wave with a slow rise, different for every name. */
    static PythonFrame data(String source, Map<String, Object> question) {
        if (source.equals("slow")) {
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (source.equals("closes")) return closes(question);
        if (source.equals("members")) {
            return new PythonFrame(Map.of("name", List.of("Siemens", "SAP", "Allianz", "Unbekannt"), "isin", List.of("a", "b", "c", "d")), Map.of(), "");
        }
        if (!source.equals("prices")) throw new PythonData.Missing("Dazu hat das Programm keine Daten.");
        String name = String.valueOf(question.get("name"));
        if (name.equals("Unbekannt")) throw new PythonData.Missing("Zu „Unbekannt“ gibt es keinen Wert.");
        int days = ((Number) question.get("days")).intValue();
        List<LocalDate> time = new ArrayList<>();
        List<Double> open = new ArrayList<>(), high = new ArrayList<>(), low = new ArrayList<>(), close = new ArrayList<>();
        List<Long> volume = new ArrayList<>();
        double before = 100;
        for (int day = days - 1; day >= 0; day--) {
            double price = 100 + (days - day) * 0.05 + 8 * Math.sin((days - day) / 11.0 + name.length());
            time.add(NOW.toLocalDate().minusDays(day));
            open.add(before);
            close.add(price);
            high.add(Math.max(before, price) + 1);
            low.add(Math.min(before, price) - 1);
            volume.add(1_000L + day % 7 * 100);
            before = price;
        }
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("time", time);
        columns.put("open", open);
        columns.put("high", high);
        columns.put("low", low);
        columns.put("close", close);
        columns.put("volume", volume);
        return new PythonFrame(columns, Map.of("name", name + " AG", "currency", "EUR", "last_finished", false), name + " AG, Tageskurse Xetra");
    }

    private static PythonFrame closes(Map<String, Object> question) {
        Map<String, List<?>> columns = new LinkedHashMap<>();
        Map<String, Object> currencies = new LinkedHashMap<>(), missing = new LinkedHashMap<>();
        for (Object name : (List<?>) question.get("names")) {
            try {
                PythonFrame one = data("prices", Map.of("name", name, "days", question.get("days")));
                columns.put("time", one.columns().get("time"));
                columns.put(name.toString(), one.columns().get("close"));
                currencies.put(name.toString(), "EUR");
            } catch (PythonData.Missing none) {
                missing.put(name.toString(), none.getMessage());
            }
        }
        return new PythonFrame(columns, Map.of("currency", currencies, "missing", missing), "Schlusskurse von " + currencies.keySet());
    }
}
