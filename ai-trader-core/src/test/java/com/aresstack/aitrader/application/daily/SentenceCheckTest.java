package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailySentence;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A sentence stands only when the statements carry every number, day, direction and name in it. */
class SentenceCheckTest {
    private final DailyDraft draft = DailyFixtures.draft(DailyFixtures.morning());
    private final SentenceCheck check = new SentenceCheck(draft.shareable(), List.of("Dow Jones", "MDAX", "Demo Fremdling"), DailyFixtures.TUESDAY, DailyFixtures.PLACES::countries);

    private void stands(String sentence) {
        SentenceCheck.Result result = check.part(sentence);
        assertEquals(List.of(), result.dropped(), sentence);
        assertEquals(1, result.kept().size(), sentence);
    }

    private void falls(String sentence, String reason) {
        SentenceCheck.Result result = check.part(sentence);
        assertEquals(List.of(), result.kept(), sentence);
        assertTrue(result.dropped().getFirst().contains(reason), () -> result.dropped().getFirst() + " should say: " + reason);
    }

    @Test
    void lettingPassWhatTheStatementsSay() {
        stands("Der S&P 500 hat gestern 0,6 Prozent verloren.");
        stands("An der Wall Street ging es gestern abwärts, der S&P 500 verlor 0,6 % und der Nasdaq 100 sogar 1,1 %.");
        stands("Der DAX schloss gestern bei 24.318 Punkten.");
        stands("Demo Industrie ist gestern um 4,2 % gefallen, etwa dreimal so viel wie sonst.");
        stands("Um 14 Uhr 30 kommt die US-Inflationsrate, erwartet werden 3,1 Prozent.");
        stands("Dein Call auf Demo Industrie läuft noch 45 Tage, bis zum 17. April.");
        stands("„Demo Industrie senkt die Prognose für das laufende Jahr“, das hat den Kurs gedrückt.");
        stands("Ruhig bleiben ist heute der beste Rat.");
    }

    @Test
    void refusingFiguresNobodyStated() {
        falls("Der DAX hat gestern 0,7 % gewonnen.", "steht in keinem Baustein");
        falls("Rund ein Drittel der Märkte ist gefallen.", "steht in keinem Baustein");
        falls("Der DAX könnte bis auf 25.000 Punkte steigen.", "steht in keinem Baustein");
        falls("Um 16 Uhr folgt die nächste Zahl aus den USA.", "steht in keinem Baustein");
        falls("So etwas gab es zuletzt 2008.", "steht in keinem Baustein");
    }

    @Test
    void refusingAFigureThatBelongsToSomebodyElse() {
        falls("Der DAX hat gestern 4,2 % verloren.", "gehört zu etwas anderem");
        falls("Der Nikkei 225 liegt 1,1 % im Minus.", "gehört zu etwas anderem");
    }

    @Test
    void refusingARiseToldAsAFall() {
        falls("Der S&P 500 hat gestern 0,6 % gewonnen.", "Richtung");
        falls("Demo Industrie legte gestern um 4,2 % zu.", "Richtung");
        falls("Der DAX steht bei −0,3 %.", "Richtung");
        stands("Der S&P 500 fiel gestern um 0,6 %, während der DAX 0,3 % gewann.");
        falls("Der S&P 500 stieg gestern um 0,6 %, während der DAX 0,3 % verlor.", "Richtung");
    }

    /** The mark a model puts behind a sentence: the number of the statement that begins with these words. */
    private String mark(String words) {
        return " [" + draft.shareable().stream().filter(fact -> DailyText.plain(fact.statement()).startsWith(words)).findFirst().orElseThrow().id() + "]";
    }

    @Test
    void tellingAWarrantFromItsShare() {
        stands("Demo Industrie verlor gestern 4,2 %, dein Call darauf 18,5 %.");
        stands("Demo Industrie und dein Call darauf verloren gestern 4,2 und 18,5 Prozent.");
        falls("Demo Industrie hat gestern 18,5 % verloren.", "gehört zu etwas anderem");
        falls("Dein Call auf Demo Industrie hat gestern 4,2 % verloren.", "gehört zu etwas anderem");
        falls("Demo Industrie und dein Call darauf verloren gestern 18,5 und 4,2 Prozent.", "gehört zu etwas anderem");
    }

    @Test
    void refusingAWrongWayToALevel() {
        stands("Demo Autobau fiel auf 58,10 Euro.");
        falls("Demo Autobau stieg auf 58,10 Euro.", "Richtung");
        falls("Die Rendite ist auf 4,12 % gefallen." + mark("Zehnjährige US-Staatsanleihen"), "Richtung");
    }

    @Test
    void refusingAWrongWayToldWithoutAFigure() {
        stands("Der DAX legte gestern zu.");
        falls("Der DAX gab gestern nach.", "Richtung");
        falls("Der DAX fiel und schloss bei 24.318 Punkten.", "Richtung");
    }

    @Test
    void tellingWhatIsExpectedFromWhatCame() {
        stands("Die US-Inflation lag zuletzt bei 3,0 %, erwartet werden 3,1 %.");
        falls("Die US-Inflation kam mit 3,1 %.", "nicht gemeldet");
        falls("Zuletzt lag die US-Inflation bei 3,1 %.", "nicht das letzte Mal");
        falls("Bei der US-Inflation werden 3,0 % erwartet.", "nicht die Erwartung");
        falls("Die US-Inflation kam wie erwartet.", "steht in keinem Baustein");
    }

    @Test
    void refusingADateSomebodyMadeUp() {
        SentenceCheck knowing = new SentenceCheck(draft.shareable(), DatePart.FIGURES, DailyFixtures.TUESDAY, DailyFixtures.PLACES::countries);
        assertEquals(List.of("Um 14:30 Uhr kommt auch der ZEW-Index. (ZEW steht in keinem Baustein)"), knowing.part("Um 14:30 Uhr kommt auch der ZEW-Index." + mark("Um 14:30")).dropped());
        assertEquals(List.of(), knowing.part("Um 10 Uhr kommt das ifo-Geschäftsklima." + mark("Um 10")).dropped());
    }

    @Test
    void refusingTheWrongDay() {
        falls("Der S&P 500 hat heute 0,6 % verloren.", "passt zu keinem Baustein");
        falls("Demo Industrie hat heute 4,2 % verloren.", "passt zu keinem Baustein");
        falls("Am Freitag entscheidet sich viel.", "passt zu keinem Baustein");
        falls("Übermorgen kommt die US-Inflationsrate.", "passt zu keinem Baustein");
        falls("Die US-Inflationsrate kommt morgen um 14:30 Uhr.", "passt zu keinem Baustein");
        stands("Heute um 14:30 Uhr kommt die US-Inflationsrate.");
    }

    @Test
    void refusingNamesAndCountriesNobodyMentioned() {
        falls("Auch der MDAX war schwach.", "steht in keinem Baustein");
        falls("Demo Fremdling zieht mit.", "steht in keinem Baustein");
        falls("In Brasilien hat die Notenbank eingegriffen.", "Land");
        // The Nikkei is in this report, but what it cites is about China.
        falls("Auch Japan droht mit Zöllen." + mark("„USA drohen China"), "Land");
        falls("Der DAX steht vor einem Rekord.", "nicht belegt");
        falls("Dazu heißt es: „Die Zölle kommen schon in dieser Woche ganz sicher“.", "Zitat");
    }

    @Test
    void goingOnAboutTheOneTheSentenceBeforeSpokeOf() {
        SentenceCheck.Result result = check.part("Dein Blick sollte Demo Industrie gelten. Die Aktie hat gestern 4,2 % verloren. Sie hat 0,3 % gewonnen.");
        assertEquals(2, result.kept().size());
        assertEquals(1, result.dropped().size());
    }

    @Test
    void takingTheNumbersOfTheStatementsAsEvidence() {
        SentenceCheck.Result result = check.part("- **Wall Street** gab gestern nach, der S&P 500 um 0,6 %. [M1]\nDie Zinsen bleiben Thema [P7, P8].");
        assertEquals(List.of(), result.dropped());
        List<DailySentence> kept = result.kept();
        assertEquals("Wall Street gab gestern nach, der S&P 500 um 0,6\u00A0%.", kept.getFirst().text());
        assertEquals(List.of("M1"), kept.getFirst().facts());
        assertEquals(List.of("P7", "P8"), kept.get(1).facts());
    }

    @Test
    void theProgramsOwnTextPassesItsOwnCheck() {
        for (DailyInputs inputs : List.of(DailyFixtures.morning(), DailyFixtures.evening())) {
            DailyDraft own = DailyFixtures.draft(inputs, DailyFixtures.draft(DailyFixtures.morning()).points(), List.of());
            SentenceCheck strict = new SentenceCheck(own.facts(), List.of(), DailyFixtures.TUESDAY, DailyFixtures.PLACES::countries);
            own.parts().forEach(part -> assertEquals(List.of(), strict.part(part.text()).dropped(), part.section().name()));
        }
    }
}
