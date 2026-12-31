package demo.ui.fx.present;

import com.aresstack.aitrader.application.workspace.PanelKind;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;

/** The windows as one tour knows them: a window meant by its kind stays the same one through all its steps. */
final class TourWindows {
    /** So long a setting is framed before it changes, in milliseconds: first where it is, then what it does. */
    private static final long SEEN = 900;
    /** So long something may take to appear, in milliseconds: rows and columns come with the data. */
    private static final long COMING = 3000;
    /** So long a window that is only looked at may fill itself before the sentence begins, and what is there already may move before it is framed, in milliseconds. */
    private static final long BEGUN = 1200, STILL = 600;

    private final Stagehand hands;
    private final Map<PanelKind, String> opened = new EnumMap<>(PanelKind.class);
    /** What {@link #frame} has framed already. */
    private Move framed;

    TourWindows(Stagehand hands) {
        this.hands = hands;
    }

    /** The id of the window meant; one that is not there is opened. */
    String window(String name) {
        return window(name, Stagehand.FETCHED);
    }

    private String window(String name, long most) {
        String wanted = name == null ? "" : name.strip();
        if (Stagehand.program(wanted)) return Stagehand.PROGRAM;
        // Pointing into it opens it at the right page by itself.
        Optional<GuidedWindow> beside = hands.guided(wanted);
        if (beside.isPresent()) return beside.get().name();
        PanelKind kind = Stagehand.kind(wanted).orElse(null);
        if (kind == null) return hands.panelId(wanted);
        String known = opened.get(kind);
        if (known != null && hands.isOpen(known)) {
            hands.turn(known, kind);
            return known;
        }
        String id = hands.window(wanted).orElseGet(() -> hands.open(wanted, "", most));
        opened.put(kind, id);
        return id;
    }

    /** Whether the window meant is on screen, without opening it. */
    boolean onScreen(String name) {
        return Stagehand.program(name) || hands.window(name).isPresent();
    }

    /** Whether a window has yet to open for these moves, or to be filled anew; that takes a moment. */
    boolean opens(List<Move> moves) {
        return moves.stream().anyMatch(move -> switch (move) {
            case Move.Open open -> !open.instrument().isEmpty() || !onScreen(open.window());
            case Move.Set set -> !onScreen(set.window());
            case Move.Press press -> !onScreen(press.window());
            case Move.Select select -> !onScreen(select.window());
            case Move.Point point -> !onScreen(point.window());
            default -> false;
        });
    }

    /** Whether a window beside those of the desk, which the steps opened, is closed again. */
    boolean left(String name) {
        return hands.guided(name).isPresent() && !onScreen(name);
    }

    /** What a move frames; null when it frames nothing. */
    static Move frames(Move move) {
        return switch (move) {
            case Move.Point point -> point;
            case Move.Set set -> Move.point(set.window(), set.setting());
            case Move.Press press -> Move.point(press.window(), press.button());
            case Move.Select select -> Move.point(select.window(), select.row(), select.table());
            default -> null;
        };
    }

    /**
     * Frames what a move is about when that is there already. What else belongs to the move is left to {@link #make}, which
     * also waits for what is still coming and says what is missing.
     *
     * @return whether it is framed
     */
    boolean frame(Move move) {
        Move about = frames(move);
        if (about == null || missing(move).isPresent() || missing(about).isPresent()) return false;
        try {
            make(about, true);
        } catch (CancellationException ended) {
            throw ended;
        } catch (IllegalArgumentException | IllegalStateException gone) {
            return false;
        }
        framed = move;
        return true;
    }

    /**
     * Opens a window or brings it to the front.
     *
     * @param worked whether something is done in it next. One that is only looked at need not have fetched everything: on
     *               a page with many parts that takes long, and nobody shall wait in silence for the last of them
     */
    void open(Move.Open open, boolean worked) {
        if (Stagehand.program(open.window())) return;
        if (hands.guided(open.window()).isPresent()) {
            hands.open(open.window(), "");
            return;
        }
        PanelKind kind = Stagehand.kind(open.window()).orElse(null);
        if (kind == null) {
            hands.toFront(hands.panelId(open.window()));
            return;
        }
        // Without a security the window that is there already will do.
        String id = open.instrument().isEmpty() ? window(open.window(), 0) : hands.open(open.window(), open.instrument(), 0);
        opened.put(kind, id);
        hands.toFront(id);
        hands.settle(id, worked ? Stagehand.FETCHED : BEGUN);
    }

    /**
     * Does what a move says; what it frames stays framed.
     *
     * @param seen whether somebody watches: then a setting is framed before it changes
     */
    void make(Move move, boolean seen) {
        switch (move) {
            case Move.Open open -> open(open, true);
            case Move.Close close -> {
                if (onScreen(close.window())) hands.close(window(close.window()));
            }
            case Move.Set set -> set(set, seen);
            case Move.Press press -> {
                await(press);
                hands.press(window(press.window()), press.button());
            }
            case Move.Select select -> {
                await(select);
                hands.point(window(select.window()), select.row(), select.table(), true);
            }
            case Move.Point point -> {
                boolean there = await(point);
                hands.point(window(point.window()), point.target(), point.table(), false, there ? STILL : Stagehand.FETCHED);
            }
            case Move.Tool tool -> hands.tool(tool.name(), tool.arguments());
            case Move.Run run -> {
                try {
                    run.does().call();
                } catch (RuntimeException failure) {
                    throw failure;
                } catch (Exception failure) {
                    throw new IllegalStateException(run.what() + ": " + failure.getMessage(), failure);
                }
            }
        }
    }

    /**
     * Lets a window finish what it is just building up; a moment later the move says itself what is missing.
     *
     * @return whether everything is there
     */
    private boolean await(Move move) {
        for (long waited = 0; missing(move).isPresent(); waited += 200) {
            if (waited >= COMING) return false;
            Stagehand.pause(200);
        }
        return true;
    }

    private void set(Move.Set set, boolean seen) {
        boolean framed = this.framed == set;
        this.framed = null;
        await(set);
        String id = window(set.window());
        if (seen && !framed && hands.missing(id, set.setting()).isEmpty()) {
            hands.point(id, set.setting(), "");
            framed = true;
        }
        boolean menu = framed && Stagehand.menuOpen();
        if (seen && framed) Stagehand.pause(SEEN);
        hands.set(id, set.setting(), set.value(), seen);
        // An open menu would cover what has just changed.
        if (menu) hands.unpoint();
        if (!id.equals(Stagehand.PROGRAM)) hands.settle(id);
    }

    /** Why a move cannot be made right now, in words; empty when it can. Opens the window it is about. */
    Optional<String> missing(Move move) {
        try {
            return switch (move) {
                case Move.Open open -> Stagehand.program(open.window()) || Stagehand.kind(open.window()).isPresent()
                        || hands.guided(open.window()).isPresent() || hands.isOpen(open.window())
                        ? Optional.empty() : Optional.of("Kein Fenster heißt „" + open.window() + "“.");
                case Move.Close close -> Optional.empty();
                case Move.Set set -> hands.missingSetting(window(set.window()), set.setting(), set.value());
                case Move.Press press -> hands.missingButton(window(press.window()), press.button());
                case Move.Select select -> hands.missingRow(window(select.window()), select.row(), select.table());
                case Move.Point point -> hands.missing(window(point.window()), point.target(), point.table());
                case Move.Tool tool -> hands.hasTool(tool.name()) ? Optional.empty() : Optional.of("Das Werkzeug " + tool.name() + " gibt es nicht.");
                case Move.Run run -> Optional.empty();
            };
        } catch (IllegalArgumentException | IllegalStateException missing) {
            return Optional.of(missing.getMessage());
        }
    }

    /** Why the user cannot do what a step waits for, in words; empty when they can. Opens the window it is about. */
    Optional<String> unreachable(Until.Stands stands) {
        try {
            String id = window(stands.window());
            Optional<String> missing = hands.unreachable(id, stands.setting(), stands.value());
            return missing.isPresent() || hands.told(id, stands.setting()) ? missing
                    : Optional.of("Was bei „" + stands.setting() + "“ steht, sagt das Programm nicht; darauf kann kein Schritt warten.");
        } catch (IllegalArgumentException | IllegalStateException missing) {
            return Optional.of(missing.getMessage());
        }
    }

    /** Whether a setting stands on what a step waits for. */
    boolean stands(Until.Stands stands) {
        return id(stands.window()).filter(id -> hands.stands(id, stands.setting(), stands.value())).isPresent();
    }

    /** What a setting stands on; empty while its window is not there. */
    Optional<String> value(String window, String setting) {
        return id(window).flatMap(id -> hands.value(id, setting));
    }

    /** The selected row of the window's table; empty while nothing is selected. */
    Optional<String> selected(String window) {
        return id(window).flatMap(id -> hands.selected(id, ""));
    }

    AutoCloseable onPressed(String window, String button, Runnable then) {
        String id = id(window).orElseThrow(() -> new IllegalArgumentException("Das Fenster ist nicht offen."));
        return hands.onPressed(id, button, then);
    }

    /** The window meant, without opening one. */
    private Optional<String> id(String name) {
        if (Stagehand.program(name)) return Optional.of(Stagehand.PROGRAM);
        String known = Stagehand.kind(name).map(opened::get).orElse(null);
        return known != null && hands.isOpen(known) ? Optional.of(known) : hands.window(name);
    }
}
