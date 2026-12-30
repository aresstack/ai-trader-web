package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import javafx.application.Platform;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/** The reports behind the ratings of one share. Each is read when somebody opens its rating, and stays until the window reads anew. FX thread only. */
final class Reports {
    /** By what a rating is recognised after a new collection. */
    record Key(String house, LocalDate date, LocalTime time, String title) {
        static Key of(AnalystRating rating) {
            return new Key(rating.house(), rating.date(), rating.time(), rating.note());
        }
    }

    sealed interface State {
    }

    record Loading() implements State {
    }

    record Read(AnalystReport report) implements State {
    }

    /** There is no report behind this rating, and there will be none. */
    record None() implements State {
    }

    /** @param reason in words for the user */
    record Failed(String reason) implements State {
    }

    private final SecurityInformation information;
    private final Executor worker;
    private final Runnable changed;
    private final Map<Key, State> known = new HashMap<>();
    private String isin = "";
    private int round;

    /** @param changed told whenever a report has arrived or could not be read */
    Reports(SecurityInformation information, Executor worker, Runnable changed) {
        this.information = information;
        this.worker = worker;
        this.changed = changed;
    }

    /** Another share; what was asked for the one before is no longer waited for. */
    void turn(String next) {
        if (next.equals(isin)) return;
        isin = next;
        forget();
    }

    /** The next look at a rating reads its report again. */
    void forget() {
        round++;
        known.clear();
    }

    /** What is known about the report behind a rating; what is not known yet is asked for. */
    State of(AnalystRating rating) {
        if (information == null) return new None();
        State state = known.get(Key.of(rating));
        return state == null ? read(rating) : state;
    }

    /** Reads it once more. */
    State read(AnalystRating rating) {
        Key key = Key.of(rating);
        State loading = new Loading();
        known.put(key, loading);
        int asked = round;
        String of = isin;
        worker.execute(() -> {
            State next = ask(of, rating);
            Platform.runLater(() -> {
                if (asked != round) return;
                known.put(key, next);
                changed.run();
            });
        });
        return loading;
    }

    private State ask(String of, AnalystRating rating) {
        try {
            return new Read(information.keptReport(of, rating).orElseGet(() -> information.report(of, rating)));
        } catch (NotCovered none) {
            return new None();
        } catch (RuntimeException failure) {
            return new Failed(failure instanceof IllegalStateException && failure.getMessage() != null && !failure.getMessage().isBlank() ? failure.getMessage()
                    : "Der Bericht ließ sich nicht lesen.");
        }
    }
}
