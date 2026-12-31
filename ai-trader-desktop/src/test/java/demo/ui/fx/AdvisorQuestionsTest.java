package demo.ui.fx;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorBrief;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorTools;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.ToolTopic;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Questions as the user says them in everyday words, and the topics whose tools the trading advisor then has at hand at
 * once, see {@link ToolTopic}. Without them it has to think of opening the topic itself, and a small model rather answers
 * from memory. Whoever adds a topic adds the questions it is there for; whoever adds words to one sees here when it pushes
 * another aside.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorQuestionsTest {
    private static final String QUESTIONS = """
            Was ist heute am Markt los? → today
            Warum fällt der Markt heute? → today, pullback
            Warum ist SAP heute gefallen? → pullback
            Was soll ich kaufen? → ideas
            Soll ich meine Position verkaufen? → ideas
            Soll ich den Schein noch halten? → product, ideas
            Such mir einen Optionsschein auf SAP. → product
            Such mir einen Call auf die Deutsche Bank bis Juni. → product
            Ich möchte auf fallende Kurse setzen, welcher Put passt? → product
            Welcher Schein ist besser, der oder der? → product
            Such mir einen Call auf SAP bis Juni mit Hebel 5. → product
            Finde mir ein Bonuszertifikat auf Siemens. → product
            Vergleich mir die drei Knock-outs. → product
            Habe ich Scheine, die bald auslaufen? → product
            Was passiert mit meinem Schein, wenn die Aktie fünf Prozent fällt? → product
            Ist mein Schein zu teuer? → product, statistics
            Wie stark schwankt die Deutsche Bank? → statistics
            Was habe ich dieses Jahr verdient? → journal
            Wie viel Gewinn habe ich gemacht? → journal
            Wie viel habe ich mit SAP verloren? → journal
            Wie gut habe ich letzten Monat gehandelt? → journal
            Welche Fehler mache ich immer wieder? → journal
            Was ist ein Knock-out? → school, product
            Was ist denn eigentlich die Spanne? → school
            Was bedeutet Gewinnschwelle? → school, product
            Wie gebe ich eine Order auf? → school
            Zeig mir mal, wie ich eine Order aufgebe. → school
            Wie kann ich ein Limit setzen? → school
            Wie wähle ich einen guten Optionsschein aus? → school, product
            Wie kauft man einen Knock-out? → school, product
            Worauf muss ich bei einem Knock-out achten? → school, product
            Kannst du mir das Programm zeigen? → school
            Bring mir bei, wie man Aktien auswählt. → school
            Wie lese ich einen Chart? → school, chart
            Zeig mir den RSI bei SAP. → chart
            Zeichne die Unterstützung ein. → chart
            Siehst du da ein Muster? → chart, evidence
            Ist der Aufwärtstrend noch intakt? → chart
            Blende bitte das Volumen ein. → chart
            Zoom auf die letzten drei Monate. → chart
            Wo setze ich den Stopp? → chart
            Wie hat sich SAP im Vergleich zum Index entwickelt? → chart
            Wie oft klappt ein Hammer? → evidence
            Wie zuverlässig ist das Signal? → evidence
            Rechne mir aus, wie oft SAP nach einem Minus von drei Prozent wieder steigt. → python, evidence
            Wie oft hätte sich so ein Schein gelohnt? → python, product
            Sag mir Bescheid, wenn Siemens unter hundert fällt. → alarm
            Weck mich, wenn die Zahlen kommen. → alarm, earnings
            Erinner mich morgen an die EZB. → alarm
            Wie reagiert der Kurs auf Zahlen? → earnings
            Wie waren die letzten Quartalszahlen? → earnings
            Wie wirkt sich der Zollstreit auf meine Aktien aus? → world
            Welche Nachrichten gibt es zu Siemens? → world
            Was steht da in den Nachrichten? → world
            Wann entscheidet die EZB? → world
            Welche Branche läuft gerade am besten? → sector
            Welcher ETF auf Halbleiter ist am günstigsten? → etf
            Was ist der Unterschied zwischen den beiden ETFs? → etf
            Ich möchte jeden Monat etwas in einen Fonds stecken, welcher passt? → etf
            Wie kann ich mein Geld anlegen, ohne ständig hinzuschauen? → etf
            Was steht auf meiner Watchlist? → watchlist
            Was ist bei meinen Werten los? → watchlist
            Welcher davon ist günstig geworden? → watchlist, pullback
            Nimm SAP in meine Watchlist auf. → watchlist
            Leg eine Liste mit den zehn größten Chipherstellern an. → watchlist
            Notier dir bei SAP, dass ich die Zahlen abwarte. → watchlist
            Halt mich über Siemens auf dem Laufenden. → news
            Wer beliefert Apple? → insight
            Kann ich das mit Spielgeld ausprobieren? → practice
            Füll mir die Order im Übungskonto aus. → practice
            Lass uns ein bisschen üben. → practice, replay
            Was stand im Morgenbericht? → report
            Was hast du gestern gesagt? → conversation
            Was hatten wir neulich besprochen? → conversation
            Was hast du mich diesen Monat gekostet? → ai
            Mal mir auf, wie ein Discountzertifikat funktioniert. → whiteboard, product
            Mach mir ein Schaubild dazu. → whiteboard
            """;
    /** For these the advisor has everything already: prices, dates, the depot, a company's figures, the trade plans and every window. */
    private static final List<String> SIMPLE = List.of("Guten Morgen!", "Danke, das reicht mir.", "Wie steht Siemens gerade?", "Wie steht der DAX?",
            "Habe ich noch Orders offen?", "Zahlt Siemens eine Dividende?", "Was sagen die Analysten zu SAP?", "Hilf mir, einen Handelsplan zu machen.",
            "Wo stelle ich die Schriftgröße ein?", "Mach das Fenster größer.");

    @TempDir
    Path home;

    @Test
    void whatTheUserAsksOpensTheToolsForIt() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            Set<String> always = topics(desk, "");
            List<String> missing = new ArrayList<>();
            for (String line : QUESTIONS.lines().toList()) {
                String[] parts = line.split(" → ");
                Set<String> opened = topics(desk, parts[0]);
                opened.removeAll(always);
                if (!opened.containsAll(List.of(parts[1].split(", ")))) missing.add(parts[0] + " opens " + opened + " and not " + parts[1]);
            }
            for (String question : SIMPLE) {
                Set<String> opened = topics(desk, question);
                opened.removeAll(always);
                if (!opened.isEmpty()) missing.add(question + " opens " + opened + " for nothing");
            }
            assertEquals("", String.join("\n", missing));
        }
    }

    /** Whoever has the news in front of them may ask any advisor, not only the one for politics, and need not say which window. */
    @Test
    void everyAdvisorCanReadTheNewsTheUserSees() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            List<String> blind = new ArrayList<>();
            for (Advisor advisor : Advisor.staff()) {
                for (String question : List.of("Kannst du die Nachrichten lesen?", "Was steht da in den Nachrichten?", "Lies mir die Meldung vor.", "Fass das mal zusammen.")) {
                    if (!offered(desk, advisor, question).containsAll(List.of("data_news", "data_article"))) blind.add(advisor.id() + ": " + question);
                }
            }
            assertEquals(List.of(), blind);
        }
    }

    /** The topics of the tools the trading advisor is given for a question at the beginning of a conversation. */
    private static Set<String> topics(DemoDesk desk, String question) {
        Advisor advisor = Advisor.staff().stream().filter(one -> one.id().equals(Advisor.TRADE)).findFirst().orElseThrow();
        return offered(desk, advisor, question).stream().map(ToolTopic::of).collect(Collectors.toCollection(TreeSet::new));
    }

    private static List<String> offered(DemoDesk desk, Advisor advisor, String question) {
        var request = new AdvisorModel.Request(advisor.id(), AdvisorBrief.of(advisor, LocalDate.of(2026, 3, 2), true), List.of(new AdvisorModel.Turn(true, question)));
        return new AdvisorTools(() -> desk.application().toolbox(), tool -> true).offer(request).tools().stream().map(DeskTool::name).toList();
    }
}
