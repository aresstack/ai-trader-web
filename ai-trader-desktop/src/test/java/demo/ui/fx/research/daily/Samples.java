package demo.ui.fx.research.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;

/** An invented report, short enough to follow it sentence by sentence. */
final class Samples {
    static final LocalDate TUESDAY = LocalDate.of(2026, 3, 3);

    private Samples() {
    }

    static DailyReport morning() {
        return new DailyReport("2026-03-03-073000-morgen", DailyKind.MORNING, TUESDAY, ZonedDateTime.of(2026, 3, 3, 7, 30, 0, 0, DailyDesks.ZONE).toInstant(), List.of(
                part(DailySection.MARKETS, sentence("Der S&P 500 hat gestern 0,6 % verloren.", "M1"), sentence("Der DAX hat 0,3 % gewonnen.")),
                part(DailySection.MINE, sentence("Demo Industrie hat gestern 4,2 % verloren.", "W1"), sentence("Meldung dazu: Demo Industrie senkt die Prognose."),
                        sentence("Dein Call auf Demo Industrie läuft noch 45 Tage.", "W2")),
                part(DailySection.WATCH, sentence("Auf Demo Industrie, denn der Kurs steht nahe am Jahrestief."))),
                List.of(DailyFact.of(DailySection.MARKETS, "S&P 500", "Der S&P 500 hat gestern 0,6 % verloren.", 9).withId("M1"),
                        DailyFact.of(DailySection.MINE, "Demo Industrie", "Demo Industrie hat gestern 4,2 % verloren.", 9).withId("W1").shownIn(new DailyPlace(DailyPlace.Window.CHART, "DE000DEMO018")),
                        DailyFact.of(DailySection.MINE, "Call auf Demo Industrie", "Dein Call auf Demo Industrie läuft noch 45 Tage.", 8).withId("W2").shownIn(new DailyPlace(DailyPlace.Window.WARRANT, "DEMO12"))),
                List.of(), List.of(), null, List.of());
    }

    private static DailyPart part(DailySection section, DailySentence... sentences) {
        return new DailyPart(section, List.of(sentences), false);
    }

    private static DailySentence sentence(String text, String... facts) {
        return new DailySentence(text, List.of(facts));
    }
}
