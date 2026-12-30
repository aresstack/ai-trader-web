package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.models.OpenRouterCredits;
import com.aresstack.aitrader.adapter.models.OpenRouterCredits.Reading;
import com.aresstack.aitrader.adapter.models.OpenRouterCredits.State;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.KeyPage;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.util.Duration;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * The credit at OpenRouter in the advisors' title bar. Under the mouse it is a link: a click opens the page on
 * which credit is bought in the standard browser. It is shown only while OpenRouter is the chosen service. As
 * long as the credit is not known it shows a dash with the reason in the tooltip, never a stored or guessed
 * amount, and a click then leads to where the missing key is set up.
 */
public final class CreditView extends Label {
    private static final Duration EVERY = Duration.minutes(5);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final Supplier<ModelSettings> settings;
    private final Runnable setUp;
    private final Tooltip tooltip = new Tooltip();
    private final Timeline again = new Timeline(new KeyFrame(EVERY, event -> refresh()));
    private Reading reading = Reading.of(State.NO_KEY);
    /** Counts the requests, so a late answer does not overwrite a newer one. */
    private long asked;

    /**
     * @param settings the model settings, asked when they are needed; null from it means there is nothing to show
     * @param setUp    leads to where the key for the credit is entered
     */
    public CreditView(Supplier<ModelSettings> settings, Runnable setUp) {
        this.settings = settings;
        this.setUp = setUp;
        getStyleClass().add("advisor-credit");
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(380);
        setTooltip(tooltip);
        setMinWidth(USE_PREF_SIZE);
        setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) activate();
        });
        again.setCycleCount(Timeline.INDEFINITE);
        // Asked only while the window is there.
        sceneProperty().addListener((observable, old, scene) -> {
            if (scene == null) {
                again.stop();
            } else {
                again.play();
                refresh();
            }
        });
        show(false);
    }

    /** Whether there is a credit to show at all, i.e. OpenRouter is the chosen service. */
    public boolean offered() {
        return isManaged();
    }

    /** What stands there, for the menu of a narrow window. */
    public String shown() {
        return getText();
    }

    /** Asks OpenRouter again, in the background. Call on the UI thread. */
    public void refresh() {
        ModelSettings current = settings.get();
        boolean offered = current != null && current.creditsOffered();
        show(offered);
        if (!offered) return;
        long mine = ++asked;
        Thread thread = new Thread(() -> {
            Reading found;
            try {
                found = current.credits();
            } catch (RuntimeException failure) {
                found = Reading.of(State.UNREACHABLE);
            }
            Reading answer = found;
            Platform.runLater(() -> {
                if (mine == asked) tell(answer);
            });
        }, "advisor-credit");
        thread.setDaemon(true);
        thread.start();
    }

    /** The click: with a known credit the page to buy more, otherwise the way to the missing key. */
    public void activate() {
        ModelSettings current = settings.get();
        if (current == null) return;
        if (reading.known() || reading.state() == State.UNREACHABLE) {
            KeyPage.open(OpenRouterCredits.TOP_UP_PAGE);
            return;
        }
        setUp.run();
    }

    private void show(boolean offered) {
        setVisible(offered);
        setManaged(offered);
    }

    private void tell(Reading found) {
        reading = found;
        getStyleClass().removeAll("missing", "empty");
        Confidential.mark(found.known(), this);
        if (found.known()) {
            setText(amount(found.remaining()));
            if (found.remaining() <= 0) getStyleClass().add("empty");
            tooltip.setText("Guthaben bei OpenRouter, Stand " + LocalTime.now().format(TIME) + ": gekauft "
                    + amount(found.bought()) + ", verbraucht " + amount(found.used())
                    + ". Ein Klick öffnet die Seite zum Aufladen im Browser.");
            return;
        }
        setText("– $");
        getStyleClass().add("missing");
        tooltip.setText(switch (found.state()) {
            case NO_KEY -> "Guthaben bei OpenRouter: Dafür braucht es einen eigenen Verwaltungsschlüssel, der normale "
                    + "Schlüssel darf es nicht abfragen. Ein Klick richtet ihn ein.";
            case NOT_ALLOWED -> "Guthaben bei OpenRouter: Der Schlüssel im KeePass-Eintrag „" + ModelSettings.CREDIT_ENTRY
                    + "“ darf das Guthaben nicht lesen. Ein Klick richtet einen passenden ein.";
            case REFUSED -> "Guthaben bei OpenRouter: OpenRouter kennt den Schlüssel im KeePass-Eintrag „"
                    + ModelSettings.CREDIT_ENTRY + "“ nicht (mehr). Ein Klick richtet einen neuen ein.";
            default -> "Guthaben bei OpenRouter: OpenRouter ist gerade nicht erreichbar. Ein Klick öffnet die Seite "
                    + "zum Aufladen im Browser.";
        });
    }

    /** US dollars as OpenRouter counts them, written the German way. */
    static String amount(double dollars) {
        return String.format(Locale.GERMANY, "%,.2f $", dollars);
    }
}
