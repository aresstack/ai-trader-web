package demo.ui.fx.research.lab;

import com.aresstack.aitrader.analysis.research.screener.Measure;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * How the names the program's data and pandas give to columns and rows read in German. The scripts and the advisors go
 * on using the short names; only the user's eyes get these. What a script named itself stays as it is.
 */
final class LabWords {
    private static final Map<String, String> HEADINGS = words("""
            time Zeit
            day Tag
            period Zeitraum
            open Eröffnung
            high Hoch
            low Tief
            close Schluss
            volume Stück
            name Name
            isin ISIN
            wkn WKN
            symbol Symbol
            type Art
            kind Art
            title Titel
            sector Sektor
            industry Branche
            country Land
            countries Länder
            isins ISINs
            currency Währung
            unit Einheit
            price Kurs
            change Änderung
            value Wert
            amount Betrag
            note Hinweis
            estimate Geschätzt
            pattern Muster
            direction Richtung
            status Stand
            match Ähnlichkeit
            start Beginn
            end Ende
            known Erkannt am
            resolved Entschieden am
            signal Signal
            id Kennung
            family Gruppe
            market Markt
            expectation Erwartung
            cases Fälle
            dates Tage mit Fällen
            days Tage
            usual_mean Üblich
            advantage Vorteil
            higher Gestiegen %
            usual_higher Üblich gestiegen %
            any_day An allen Tagen
            check_cases Fälle der Gegenprobe
            check_advantage Vorteil der Gegenprobe
            verdict Urteil
            exact Genaue Zeit
            house Haus
            advice Rat
            before Vorher
            target Kursziel
            target_before Kursziel vorher
            target_change Änderung des Kursziels
            headline Überschrift
            source Quelle
            person Person
            role Funktion
            shares Aktien
            shares_after Aktien danach
            eps Gewinn je Aktie
            eps_forecast Erwarteter Gewinn je Aktie
            revenue Umsatz
            revenue_forecast Erwarteter Umsatz
            surprise Über Erwartung %
            session Reaktion am
            move Reaktion %
            two_days Zwei Handelstage
            underlying Kurs des Basiswerts
            actual Ergebnis
            forecast Erwartung
            previous Vorher
            mean Durchschnitt
            median Median
            std Streuung
            min Kleinster
            max Größter
            sum Summe
            count Anzahl
            size Anzahl
            index Wert
            level_0 Wert 1
            level_1 Wert 2
            variable Größe
            """);
    /** The figures of the screener as its window names them. */
    private static final Map<String, String> MEASURES = Arrays.stream(Measure.values()).collect(Collectors.toMap(Measure::id, Measure::label));
    private static final Map<String, String> ROWS = words("""
            count Anzahl
            size Anzahl
            mean Durchschnitt
            median Median
            std Streuung
            var Varianz
            min Kleinster
            max Größter
            sum Summe
            25% Unteres Viertel bis
            50% Mitte
            75% Oberes Viertel ab
            slope Steigung
            intercept Achsenabschnitt
            rvalue Korrelation
            pvalue p-Wert
            stderr Standardfehler
            intercept_stderr Standardfehler des Achsenabschnitts
            statistic Prüfgröße
            correlation Korrelation
            df Freiheitsgrade
            """);
    private static final Map<String, String> CELLS = words("""
            bullish steigend
            bearish fallend
            forming entsteht
            confirmed bestätigt
            failed gescheitert
            expired verfallen
            up herauf
            down herab
            same gleich
            new neu
            """);

    private LabWords() {
    }

    /** The head of a column; one made of several names is read name by name. */
    static String heading(String name) {
        return Arrays.stream(name.split(" · ", -1)).map(part -> HEADINGS.getOrDefault(part, MEASURES.getOrDefault(part, part)))
                .collect(Collectors.joining(" · "));
    }

    /** What stands before a row: pandas' summaries name their figures there. */
    static String row(String name) {
        return ROWS.getOrDefault(name, name);
    }

    /** The few words the program's data say in English. */
    static String cell(String text) {
        return CELLS.getOrDefault(text, text);
    }

    private static Map<String, String> words(String lines) {
        Map<String, String> words = new HashMap<>();
        lines.lines().forEach(line -> words.put(line.substring(0, line.indexOf(' ')), line.substring(line.indexOf(' ') + 1)));
        return Map.copyOf(words);
    }
}
