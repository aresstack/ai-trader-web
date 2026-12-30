package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.DaySlot;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the reports of a company did to its price, for an advisor who is asked "what usually happens after the figures?".
 * It says what the calendar says beside a report.
 */
public final class EarningsTools {
    private final NamedSecurities securities;
    private final Supplier<UpcomingEvents> events;
    private final Clock clock;
    private final ZoneId zone;

    public EarningsTools(NamedSecurities securities, Supplier<UpcomingEvents> events, Clock clock, ZoneId zone) {
        this.securities = securities;
        this.events = events;
        this.clock = clock;
        this.zone = zone;
    }

    public void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("earnings", "what a company's last quarterly reports did to its price, and how far it usually moves after one",
                "Was der Kurs einer Firma nach ihren letzten Quartalszahlen gemacht hat, sagt earnings_history. Sag dem Nutzer vor einem "
                        + "Kauf, wenn die nächsten Zahlen in die Zeit fallen, in der er den Wert halten will, und wie weit der Kurs danach "
                        + "üblicherweise springt. Was das aus einem Optionsschein oder Knock-out macht, rechnet product_read: Er kann fallen, "
                        + "obwohl die Aktie steigt.",
                "quartal", "jahreszahlen", "=zahlen", "berichtet", "earnings",
                "erwartungen", "überrascht", "kurssprung"));
        toolbox.register(new DeskTool("earnings_history",
                "What the last quarterly reports of a company, up to eight, did to its price: expectation, result and the move after each report, "
                        + "the usual size of that move, and when the next report is due. For a warrant or knock-out the company behind it; what the "
                        + "next figures do to its own price is in product_read. "
                        + "Works without any window. Which companies report on a day is in calendar_events with show=reports.",
                List.of(new DeskTool.Parameter("security", "Name, WKN, ISIN or US symbol.", DeskTool.Kind.TEXT, true)),
                arguments -> DeskToolResult.text(history(ToolArguments.of(arguments)))));
    }

    String history(ToolArguments given) {
        NamedSecurities.Found found = securities.find(given.text("security"));
        if (!found.known()) return found.problem();
        Instrument instrument = found.instrument();
        UpcomingEvents service = events.get();
        if (!service.reports(instrument)) {
            return securities.title(instrument) + ": Dahinter steht keine Firma, die Quartalszahlen meldet. Was den ganzen Markt bewegt, sagt calendar_events mit show=economy.";
        }
        LocalDate today = LocalDate.now(clock.withZone(zone));
        EarningsRecord record = service.readHistory(instrument).orElse(null);
        List<String> lines = new ArrayList<>();
        String company = record == null || record.subject().name().isBlank() || record.subject().isin().equalsIgnoreCase(instrument.isin()) ? "" : ", Zahlen von " + record.subject().name();
        lines.add(securities.title(instrument) + company + ":");
        if (record != null && !record.sentence().isEmpty()) lines.add(record.sentence());
        Optional<UpcomingEvent> next = service.nextReport(instrument);
        lines.add(next.map(event -> "Als Nächstes: " + event.sentence()).orElse("Wann die nächsten Zahlen kommen, ist nicht bekannt."));
        boolean open = next.isEmpty() || next.flatMap(UpcomingEvent::moment).filter(moment -> moment.slot() == DaySlot.UNTIMED).isPresent();
        if (open && record != null && record.usualPhase().known()) lines.add("Bisher kamen sie meist " + record.usualPhase().label() + " der Heimatbörse.");
        if (record != null && !record.reports().isEmpty()) {
            lines.add("Die letzten Berichte:");
            record.reports().forEach(report -> lines.add("- " + line(report, today)));
        }
        if (record == null) lines.add("Frühere Berichte sind hier nicht bekannt.");
        else if (!record.gap().isEmpty()) lines.add(record.gap());
        return String.join("\n", lines);
    }

    /** "Mittwoch, 21. Oktober: Gewinn je Aktie 1,20 $ (erwartet 1,10 $), Umsatz 3,1 Mrd. $, besser als erwartet, Kurs danach −9 %". */
    private static String line(PastReport report, LocalDate today) {
        List<String> parts = new ArrayList<>();
        EventDetails.Earnings figures = report.figures();
        if (figures != null) {
            figure("Gewinn je Aktie", figures.epsActual(), figures.epsEstimate(), value -> BriefingText.price(value, figures.currency())).ifPresent(parts::add);
            figure("Umsatz", figures.revenueActual(), figures.revenueEstimate(), value -> BriefingText.money(value, figures.currency())).ifPresent(parts::add);
        }
        if (!report.verdict().isEmpty()) parts.add(report.verdict());
        parts.add(report.reaction().isEmpty() ? "Kursbewegung danach nicht bekannt"
                : "Kurs danach " + BriefingText.signed(report.reaction().getAsDouble()) + (report.twoDays() ? " in zwei Handelstagen" : ""));
        return EventPhrases.dayName(report.day(), today) + ": " + String.join(", ", parts);
    }

    private static Optional<String> figure(String name, BigDecimal actual, BigDecimal expected, Function<BigDecimal, String> text) {
        if (actual == null) return Optional.empty();
        return Optional.of(name + " " + text.apply(actual) + (expected == null ? "" : " (erwartet " + text.apply(expected) + ")"));
    }
}
