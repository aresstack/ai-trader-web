package demo.ui.fx.research.background;

import com.aresstack.aitrader.application.background.BackgroundModel.Limits;
import com.aresstack.aitrader.application.background.BackgroundModel.Teller;
import com.aresstack.aitrader.application.background.Spending;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;

import java.time.Clock;

/** Tells the user that the program begins to ask a language model by itself, and when the limit of the day is reached. */
public final class BackgroundNotices implements Teller {
    private final Notifications notifications;
    private final Clock clock;
    private volatile Runnable settings = () -> { };

    BackgroundNotices(Notifications notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    /** What brings the settings on screen where the limit is changed; called on the JavaFX thread. */
    public void settings(Runnable open) {
        settings = open;
    }

    @Override public void begins(Limits limits, String purpose) {
        tell("background-begins", "Die KI hilft jetzt im Hintergrund", "Gerade: " + purpose + ". Alles zusammen kostet höchstens "
                + Spending.words(limits.centsPerDay()) + " am Tag.");
    }

    @Override public void limitReached(Limits limits, String purpose) {
        tell("background-limit", "Tagesgrenze der KI erreicht", "Für „" + purpose + "“ reichen die " + Spending.words(limits.centsPerDay())
                + " von heute nicht mehr. Deine Berater antworten weiter.");
    }

    private void tell(String id, String title, String text) {
        Runnable open = () -> settings.run();
        notifications.tell(new Notice(id, Notice.Kind.INFO, title, text, null, clock.instant(), open).offering(Notice.Action.of("Ändern", open)));
    }
}
