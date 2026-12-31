package demo.ui.fx.ui;

import com.aresstack.aitrader.application.research.ResearchServices;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.util.Duration;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** What features do every minute on the JavaFX thread, until the program closes its services. */
public final class Minutes implements AutoCloseable {
    private final List<Runnable> tasks = new CopyOnWriteArrayList<>();
    private final Timeline clock = new Timeline(new KeyFrame(Duration.minutes(1), tick -> tasks.forEach(Runnable::run)));

    private Minutes() {
        clock.setCycleCount(Animation.INDEFINITE);
        clock.play();
    }

    /** The one clock of the program these services belong to. */
    public static Minutes of(ResearchServices services) {
        return services.find(Minutes.class).orElseGet(() -> {
            Minutes made = new Minutes();
            services.provide(Minutes.class, made);
            return made;
        });
    }

    public void add(Runnable task) {
        tasks.add(task);
    }

    @Override public void close() {
        if (Platform.isFxApplicationThread()) clock.stop();
        else Platform.runLater(clock::stop);
    }
}
