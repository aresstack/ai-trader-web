package demo.ui.fx.shell;

import java.time.Duration;
import java.time.Instant;
import java.util.logging.Logger;

/**
 * How far a start has come, noted once each in the diagnostic log with the time since this Java began. So a start that is
 * slow on the user's machine can be looked at afterwards instead of being guessed at.
 */
public enum StartStep {
    WINDOW("the window is on the screen"), DESK("the desk stands"), CONTENT("every window has its content");

    private static final Logger LOG = Logger.getLogger(StartStep.class.getName());
    private final String text;
    private boolean noted;

    StartStep(String text) {
        this.text = text;
    }

    public void reached() {
        if (noted) return;
        noted = true;
        ProcessHandle.current().info().startInstant().ifPresent(began ->
                LOG.info("Start: " + text + " after " + Duration.between(began, Instant.now()).toMillis() + " ms"));
    }
}
