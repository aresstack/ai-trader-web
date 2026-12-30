package demo.ui.fx.present;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Something shown in the windows in several steps, one after the other, with a sentence to each: what an advisor
 * explains, or a lesson. Played by a {@link WalkthroughPlayer}.
 */
public record Walkthrough(String title, List<Step> steps) {
    public Walkthrough {
        title = title == null ? "" : title.strip();
        steps = steps == null ? List.of() : List.copyOf(steps);
        if (steps.isEmpty()) throw new IllegalArgumentException("Ohne Schritte gibt es nichts zu zeigen.");
    }

    /**
     * Something a step wants and the windows do not have.
     *
     * @param step counted from 1
     */
    public record Problem(int step, String id, String text) {
    }

    /**
     * Goes through all steps without saying, framing or waiting, and tells what would not work, so a test finds the
     * lesson that points into nothing after a window was rebuilt. Windows are really opened and set, because later steps
     * build on it, also what the user would do; tools and other code are not run. Not on the JavaFX thread.
     */
    public List<Problem> problems() {
        TourWindows windows = new TourWindows(Stagehand.get());
        List<Problem> problems = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            for (Move move : step.moves()) add(problems, i, step, windows.missing(move), () -> {
                if (!(move instanceof Move.Point || move instanceof Move.Tool || move instanceof Move.Run)) windows.make(move, false);
            });
            Move done = switch (step.until()) {
                case Until.Opened opened -> Move.open(opened.window());
                // Where only the user enters something, it just has to be there.
                case Until.Stands stands when stands.value() != null && Stagehand.get().guided(stands.window()).isEmpty() ->
                        Move.set(stands.window(), stands.setting(), stands.value());
                case Until.Selected selected when !selected.words().isEmpty() -> Move.select(selected.window(), selected.words());
                // Pressing may be the user's alone, so the button only has to be there.
                case Until.Pressed pressed -> Move.point(pressed.window(), pressed.button());
                default -> null;
            };
            if (done != null) add(problems, i, step, windows.missing(done), () -> {
                if (!(done instanceof Move.Point)) windows.make(done, false);
            });
            else if (step.until() instanceof Until.Stands stands) {
                add(problems, i, step, windows.unreachable(stands), () -> { });
            }
        }
        return problems;
    }

    private static void add(List<Problem> problems, int index, Step step, Optional<String> missing, Runnable goOn) {
        if (missing.isPresent()) {
            problems.add(new Problem(index + 1, step.id(), missing.get()));
            return;
        }
        try {
            goOn.run();
        } catch (IllegalArgumentException | IllegalStateException failed) {
            problems.add(new Problem(index + 1, step.id(), failed.getMessage()));
        }
    }
}
