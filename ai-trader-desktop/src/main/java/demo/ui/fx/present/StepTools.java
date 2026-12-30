package demo.ui.fx.present;

import com.aresstack.aitrader.application.advisors.AdvisorTelling;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * The tool an advisor shows something in several steps with. Inside the application it runs as part of the answer: each
 * step's sentence is said by the advisor, and the next one comes when it is over. For an assistant outside, which
 * cannot wait that long for a tool, the tour runs on its own and the tool tells how far it is.
 */
final class StepTools {
    /** So long the user has for something the advisor asks them to do, before the advisor gets the word back. */
    private static final Duration PATIENCE = Duration.ofMinutes(3);
    /** So long a caller outside waits to hear that the first step works. */
    private static final long FIRST = 8_000;
    /** The steps shown last for a caller outside, who asks later how they went; null before the first. */
    private static volatile WalkthroughPlayer last;

    private StepTools() {
    }

    static void register(DeskToolbox toolbox) {
        toolbox.register(new DeskTool("view_steps",
                "Show the user how something is done, step by step, in one go: each step says its sentence and meanwhile opens, sets, "
                        + "presses, selects or frames something; the next one follows when the sentence is over. Use it when it takes "
                        + "more than one thing, e.g. how to filter warrants. With user the user does a step themselves, "
                        + "a good way to practise. Read the windows first (view_read), so the names are right. What you say in the steps becomes "
                        + "part of your answer: do not say it before or after as well.",
                List.of(new DeskTool.Parameter("title", "What is shown, in a few words.", DeskTool.Kind.TEXT, false),
                        DeskTool.Parameter.list("steps", "The steps in their order, usually three to eight. Left out, you hear how far the "
                                + "steps shown last are.", false, StepScript.FIELDS)),
                arguments -> DeskToolResult.text(show(arguments))));
    }

    private static String show(Map<String, Object> arguments) throws InterruptedException {
        Object steps = arguments.get("steps");
        AdvisorTelling telling = AdvisorTelling.running().orElse(null);
        if (telling == null && (steps == null || steps instanceof List<?> list && list.isEmpty())) return running();
        Walkthrough tour = StepScript.read(ViewTools.text(arguments, "title"), steps);
        if (tour.steps().stream().flatMap(step -> step.moves().stream()).anyMatch(move -> move instanceof Move.Tool tool && tool.name().equals("view_steps"))) {
            throw new IllegalArgumentException("Ein Schritt kann nicht selbst wieder Schritte zeigen.");
        }
        WalkthroughPlayer player = new WalkthroughPlayer(awaitable(tour), telling == null ? Narrator.silent() : new TellingNarrator(telling))
                .stopAtProblem(true).patience(PATIENCE);
        StepCard.show(player);
        player.start();
        if (telling == null) {
            last = player;
            long until = System.currentTimeMillis() + FIRST;
            while (WalkthroughPlayer.running().filter(player::equals).isPresent() && player.now().step() == 1 && System.currentTimeMillis() < until) Thread.sleep(100);
            if (WalkthroughPlayer.running().filter(player::equals).isEmpty()) return told(tour, player.await(() -> false), false);
            return "Die Schritte laufen und stehen neben dem Rahmen zum Lesen. view_steps ohne steps sagt dir, wie weit sie sind.";
        }
        WalkthroughPlayer.Report report = player.await(() -> telling.cancelled() || telling.overtaken());
        if (telling.overtaken()) {
            return "Bei Schritt " + report.step() + " von " + tour.steps().size() + " hat der Nutzer etwas Neues gesagt oder gefragt. Du antwortest "
                    + "ihm gleich darauf; beende diese Antwort jetzt ohne ein weiteres Wort.";
        }
        return told(tour, report, true);
    }

    /** What a window keeps to itself, e.g. a key the user pastes in, no step can wait for: there the user says that it is done. */
    private static Walkthrough awaitable(Walkthrough tour) {
        return new Walkthrough(tour.title(), tour.steps().stream().map(step -> step.until() instanceof Until.Stands stands
                && !Stagehand.get().told(stands.window(), stands.setting()) ? step.until(Until.click()) : step).toList());
    }

    /** What an assistant outside hears when it asks how far the steps are. */
    private static String running() {
        return WalkthroughPlayer.running().map(player -> {
            WalkthroughPlayer.Now now = player.now();
            return "Schritt " + now.step() + " von " + now.steps() + switch (now.state()) {
                case SHOWING, MET -> " wird gezeigt.";
                case WAITING -> " wartet seit " + now.waited().toSeconds() + " Sekunden auf den Nutzer.";
                case PAUSED -> ": Der Nutzer hat angehalten.";
                case DONE -> " war der letzte.";
            };
        }).orElseGet(() -> {
            WalkthroughPlayer before = last;
            return before == null ? "Es läuft gerade nichts. Mit steps zeigst du etwas in Schritten."
                    : told(before.tour(), before.await(() -> false), false);
        });
    }

    private static String told(Walkthrough tour, WalkthroughPlayer.Report report, boolean said) {
        int steps = tour.steps().size();
        StringBuilder text = new StringBuilder();
        switch (report.ending()) {
            case COMPLETE -> text.append(steps == 1 ? "Der Schritt ist gezeigt." : "Alle " + steps + " Schritte sind gezeigt.");
            case STOPPED -> text.append("Der Nutzer hat bei Schritt ").append(report.step()).append(" von ").append(steps).append(" beendet.");
            case NOBODY -> text.append("Bei Schritt ").append(report.step()).append(" von ").append(steps)
                    .append(" hat der Nutzer nach drei Minuten noch nicht getan, worum du ihn gebeten hast.");
            case PROBLEM -> {
                Walkthrough.Problem problem = report.problems().get(report.problems().size() - 1);
                text.append("Schritt ").append(problem.step()).append(" von ").append(steps).append(" geht so nicht: ").append(problem.text())
                        .append(problem.step() == 1 ? " Noch wurde nichts gezeigt." : " Gezeigt sind die Schritte davor.")
                        .append(" Sieh mit view_read nach und ruf view_steps mit den berichtigten Schritten ab ").append(problem.step()).append(" noch einmal auf.");
            }
        }
        if (!report.skipped().isEmpty()) {
            text.append(" Übersprungen, ohne es selbst zu tun, hat er Schritt ")
                    .append(String.join(", ", report.skipped().stream().distinct().map(String::valueOf).toList())).append('.');
        }
        if (said && report.ending() == WalkthroughPlayer.Ending.COMPLETE) {
            text.append(" Deine Sätze dazu stehen schon in deiner Antwort; wiederhol sie nicht, höchstens ein kurzer Satz zum Schluss.");
        }
        return text.toString();
    }
}
