package com.aresstack.aitrader.application.sources;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What an advisor has to know before it says "there is no news": which outside sources deliver right now, what
 * each is for, and what the user can do about one that does not. The same state the window "Datenquellen" shows.
 */
public final class SourceTools {
    private static final Duration MOST = Duration.ofSeconds(60);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private SourceTools() {
    }

    public static void register(DeskToolbox toolbox, DataSources sources) {
        toolbox.register(new DeskTool("data_sources",
                "The outside data sources of the program (prices, companies, news, interest rates, calendars): what each is for, whether it "
                        + "really delivers right now according to its last requests, why not, and what the user can do about it. "
                        + "Ask this when another tool came back empty or refused, before telling the user that there is nothing.",
                List.of(new DeskTool.Parameter("check", "true asks every source that was not needed yet one small question first; takes up to "
                        + "a minute. Default false.", DeskTool.Kind.TEXT, false)),
                arguments -> {
                    sources.look();
                    Object check = arguments.get("check");
                    if (check != null && check.toString().strip().equalsIgnoreCase("true")) sources.check(sources.untried(), MOST);
                    return DeskToolResult.text(describe(sources.all(), ZoneId.systemDefault()));
                }));
    }

    static String describe(List<SourceStatus> all, ZoneId zone) {
        if (all.isEmpty()) return "Es sind keine Datenquellen eingerichtet.";
        long delivering = all.stream().filter(status -> status.state() == SourceStatus.State.DELIVERS || status.state() == SourceStatus.State.PARTLY).count();
        StringBuilder text = new StringBuilder().append(delivering).append(" von ").append(all.size()).append(" Datenquellen liefern.\n");
        DataSource.Group group = null;
        for (SourceStatus status : all) {
            if (status.source().group() != group) {
                group = status.source().group();
                text.append('\n').append(group.label()).append('\n');
            }
            text.append("- ").append(status.source().name()).append(" [").append(status.source().id()).append("]: ").append(status.text());
            if (status.help() != SourceNeed.Kind.NOTHING) text.append(" | Schritt für den Nutzer: ").append(status.help().step());
            String parts = status.parts().stream().filter(part -> part.state() == SourceStatus.State.DELIVERS)
                    .map(part -> part.name() + " " + part.items() + " (" + time(part.delivered(), zone) + ")").collect(Collectors.joining(", "));
            if (!parts.isEmpty()) text.append(" | zuletzt: ").append(parts);
            else if (status.delivered() != null) text.append(" | zuletzt geliefert: ").append(time(status.delivered(), zone));
            text.append(" | wofür: ").append(status.source().delivers());
            if (!status.source().terms().isEmpty()) text.append(" | Bedingungen: ").append(status.source().terms());
            text.append('\n');
        }
        return text.toString().stripTrailing();
    }

    private static String time(Instant at, ZoneId zone) {
        return at == null ? "Zeit unbekannt" : TIME.format(at.atZone(zone));
    }
}
