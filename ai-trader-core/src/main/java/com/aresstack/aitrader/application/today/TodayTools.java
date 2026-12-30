package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The page "Heute" for the advisors: the same content the user sees, whether the window is open or not. */
public final class TodayTools {
    /** So long an advisor waits for the cards; what is not there by then is said to be missing. */
    private static final Duration PATIENCE = Duration.ofSeconds(12);
    /** By these words of the user an advisor has the page at hand at once. */
    public static final ToolTopic TOPIC = ToolTopic.of("today", "the user's day on one page: how the markets stand and why, the user's depot, what moves, "
                    + "what is due and what is worth a second look", "",
            "heute", "wichtig", "der Markt", "die Märkte", "die Börse", "Überblick", "zusammen", "den Tag", "Feierabend", "was ist los", "was gibt es Neues", "mein Depot");

    private TodayTools() {
    }

    public static DeskTool read(TodayOverview overview) {
        Objects.requireNonNull(overview, "overview");
        return DeskTool.of("today_read", "What the start page \"Heute\" shows right now, without its window having to be open: what the exchanges are doing, the "
                        + "markets with their change, the user's own depot, their securities that move the most with the reason, fallen shares, trade ideas, the dates "
                        + "that matter today (reports, central banks, economic figures, expiry days), the headlines that concern the user, and alarms. The first thing "
                        + "to read for questions such as \"Was ist heute wichtig für mich?\", \"Wie steht der Markt?\" or \"Warum fällt der Markt?\"; tell the user the two "
                        + "or three things that matter, never the whole list. Texts in square brackets are identifiers for other tools, never read them out.",
                arguments -> DeskToolResult.text(text(overview.read(PATIENCE))));
    }

    /** The page as text, card by card in the order the user sees them. */
    public static String text(TodayOverview.Page page) {
        List<String> parts = new ArrayList<>();
        StringBuilder head = new StringBuilder(page.header().date()).append(", ").append(TodayText.time(page.moment().now())).append(" Uhr.");
        page.header().sessions().forEach(statement -> head.append(' ').append(statement.text()));
        if (!page.header().market().isEmpty()) head.append('\n').append(page.header().market());
        if (!page.online()) {
            head.append("\nKeine Verbindung zu comdirect").append(page.at() == null ? "; Kurse und Depot fehlen."
                    : "; Kurse und Depot sind vom letzten Stand, " + TodayText.moment(page.at(), page.moment().today()) + ".");
        }
        parts.add(head.toString());
        for (TodayOverview.Shown card : page.cards()) parts.add(text(card, page));
        if (page.cards().isEmpty()) parts.add("Auf der Seite steht gerade nichts.");
        if (!page.hidden().isEmpty()) {
            parts.add("Vom Nutzer ausgeblendet: " + String.join(", ", page.hidden().stream().map(TodayOverview.Hidden::title).toList()) + ".");
        }
        return String.join("\n\n", parts);
    }

    private static String text(TodayOverview.Shown card, TodayOverview.Page page) {
        StringBuilder text = new StringBuilder(card.title());
        if (card.old() && card.at() != null) text.append(" (Stand ").append(TodayText.moment(card.at(), page.moment().today())).append(')');
        text.append(':');
        TodayContent content = card.content();
        if (content.head() != null) text.append("\n- ").append(text(content.head()));
        content.lines().forEach(line -> text.append("\n- ").append(text(line)));
        if (content.lines().isEmpty() && !content.empty().isEmpty()) text.append("\n- ").append(content.empty());
        if (card.loading() && !content.visible()) text.append("\n- wird noch geladen");
        return text.toString();
    }

    private static String text(TodayLine line) {
        List<String> parts = new ArrayList<>();
        String name = (line.lead().isEmpty() ? "" : line.lead() + ": ") + line.text();
        String figures = (line.value() + (line.value().isEmpty() || line.change().isEmpty() ? "" : ", ") + line.change()).strip();
        parts.add(name + (figures.isEmpty() ? "" : (name.isEmpty() ? "" : " ") + figures));
        if (!line.note().isEmpty()) parts.add(line.note());
        if (line.past()) parts.add("schon vorbei");
        return String.join("; ", parts) + ids(line.target());
    }

    private static String ids(TodayTarget target) {
        if (target == null) return "";
        List<String> ids = new ArrayList<>();
        Instrument instrument = target.instrument();
        if (instrument != null) ids.add(instrument.isin() == null || instrument.isin().isBlank() ? instrument.id() : instrument.isin());
        if (target.window() == PanelKind.NEWS && !target.reference().isEmpty()) ids.add("Meldung " + target.reference());
        return ids.isEmpty() ? "" : " [" + String.join(", ", ids) + "]";
    }
}
