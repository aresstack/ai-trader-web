package demo.ui.fx.header;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.prefs.Preferences;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

/**
 * Toolbar clock. It strikes a bell at every full and half hour; a click on the clock silences the bell and a
 * second click lets it ring again, which the clock remembers across restarts. Right-click menu to choose
 * display mode and second style.
 */
public final class FxClockLabel extends StackPane {

    private static final DateTimeFormatter FMT_HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter FMT_HMS = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final double SIZE = 38;
    private static final String MUTED_KEY = "clock.bell.muted";

    public enum DisplayMode {ANALOG, DIGITAL}

    public enum SecondMode {HAND, DIGITS, OFF}

    private final Canvas canvas;
    private final Timeline timeline;
    private DisplayMode displayMode = DisplayMode.ANALOG;
    private SecondMode secondMode = SecondMode.OFF;
    private boolean showSeconds = false;
    private final HalfHourChime chime = new HalfHourChime();
    private final Runnable bell;
    private final Preferences store;
    private final CheckMenuItem bellItem = new CheckMenuItem("Glockenton");
    private boolean muted;
    private boolean dark;

    public FxClockLabel() {
        this(BellSound::strike, Preferences.userNodeForPackage(FxClockLabel.class));
    }

    /**
     * @param bell  what strikes the bell
     * @param store where the clock remembers whether the bell is silent
     */
    FxClockLabel(Runnable bell, Preferences store) {
        this.bell = bell;
        this.store = store;
        muted = storedMuted();
        setAlignment(Pos.CENTER);
        setCursor(Cursor.HAND);
        dark = demo.ui.fx.theme.ThemeManager.get().dark();
        // The clock lives as long as the title bar; the subscription may stay for the session.
        demo.ui.fx.theme.ThemeManager.get().onChange(theme -> {
            dark = theme.dark();
            if (displayMode == DisplayMode.DIGITAL) drawDigital(LocalTime.now());
            else drawAnalogClock(LocalTime.now());
            if (muted) drawMutedMark();
        });

        canvas = new Canvas(SIZE, SIZE);
        getChildren().add(canvas);

        Tooltip tooltip = new Tooltip();
        Tooltip.install(this, tooltip);

        // --- Right-click context menu ---
        ContextMenu ctx = new ContextMenu();

        // Display mode
        Menu displayMenu = new Menu("Anzeige");
        ToggleGroup displayTg = new ToggleGroup();
        RadioMenuItem analogItem = new RadioMenuItem("Analog");
        analogItem.setToggleGroup(displayTg);
        analogItem.setSelected(true);
        analogItem.setOnAction(e -> displayMode = DisplayMode.ANALOG);
        RadioMenuItem digitalItem = new RadioMenuItem("Digital");
        digitalItem.setToggleGroup(displayTg);
        digitalItem.setOnAction(e -> displayMode = DisplayMode.DIGITAL);
        displayMenu.getItems().addAll(analogItem, digitalItem);

        // Second mode (analog)
        Menu secondMenu = new Menu("Sekunden");
        ToggleGroup secTg = new ToggleGroup();
        RadioMenuItem handItem = new RadioMenuItem("Sekundenzeiger");
        handItem.setToggleGroup(secTg);
        handItem.setOnAction(e -> {
            secondMode = SecondMode.HAND;
            showSeconds = true;
        });
        RadioMenuItem digitsItem = new RadioMenuItem("Sekundenziffern");
        digitsItem.setToggleGroup(secTg);
        digitsItem.setOnAction(e -> {
            secondMode = SecondMode.DIGITS;
            showSeconds = true;
        });
        RadioMenuItem offItem = new RadioMenuItem("Keine Sekunden");
        offItem.setToggleGroup(secTg);
        offItem.setSelected(true);
        offItem.setOnAction(e -> {
            secondMode = SecondMode.OFF;
            showSeconds = false;
        });
        secondMenu.getItems().addAll(handItem, digitsItem, new SeparatorMenuItem(), offItem);

        bellItem.setSelected(!muted);
        bellItem.setOnAction(e -> setMuted(!bellItem.isSelected(), tooltip));
        ctx.getItems().addAll(displayMenu, secondMenu, new SeparatorMenuItem(), bellItem);

        setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.SECONDARY) {
                ctx.show(this, e.getScreenX(), e.getScreenY());
            } else if (e.getButton() == MouseButton.PRIMARY) {
                setMuted(!muted, tooltip);
            }
        });

        update(tooltip);
        timeline = new Timeline(new KeyFrame(Duration.seconds(1), e -> update(tooltip)));
        timeline.setCycleCount(Timeline.INDEFINITE);
        timeline.play();
    }

    /** Whether the bell is silenced. */
    public boolean muted() {
        return muted;
    }

    private void setMuted(boolean muted, Tooltip tooltip) {
        this.muted = muted;
        bellItem.setSelected(!muted);
        try {
            store.putBoolean(MUTED_KEY, muted);
        } catch (RuntimeException e) {
            // Without a preferences store the choice holds until the application closes.
        }
        update(tooltip);
    }

    private boolean storedMuted() {
        try {
            return store.getBoolean(MUTED_KEY, false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void update(Tooltip tooltip) {
        tick(LocalDateTime.now(), tooltip);
    }

    /** One second of the clock: rings when a half hour begins and redraws. */
    void tick(LocalDateTime dateTime, Tooltip tooltip) {
        // The half hour counts as rung even while silent, so switching the bell on does not ring late.
        if (chime.due(dateTime) && !muted) bell.run();
        LocalTime now = dateTime.toLocalTime();
        tooltip.setText(now.format(FMT_HMS) + (muted ? "\nGlocke stumm, Klick schaltet sie ein"
                : "\nGlocke zur vollen und halben Stunde, Klick schaltet sie stumm"));
        if (displayMode == DisplayMode.DIGITAL) {
            drawDigital(now);
        } else {
            drawAnalogClock(now);
        }
        if (muted) drawMutedMark();
    }

    /** A small struck-through bell in the corner while the bell is silent. */
    private void drawMutedMark() {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        double x = SIZE - 12, y = SIZE - 12;
        gc.setFill(face());
        gc.fillOval(x - 1, y - 1, 12, 12);
        gc.setFill(ticks());
        gc.fillArc(x + 2, y + 1.5, 6, 9, 0, 180, javafx.scene.shape.ArcType.CHORD);
        gc.fillRect(x + 1, y + 6, 8, 1.4);
        gc.fillOval(x + 4, y + 7.6, 2, 2);
        gc.setStroke(seconds());
        gc.setLineWidth(1.4);
        gc.strokeLine(x + 0.5, y + 9.5, x + 9.5, y + 0.5);
    }

    // ---- Digital rendering on canvas ----
    private void drawDigital(LocalTime time) {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, SIZE, SIZE);

        // Background
        gc.setFill(face());
        gc.fillRoundRect(1, 1, SIZE - 2, SIZE - 2, 6, 6);
        gc.setStroke(rim());
        gc.setLineWidth(1);
        gc.strokeRoundRect(1, 1, SIZE - 2, SIZE - 2, 6, 6);

        gc.setFill(hands());
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);

        String text = showSeconds ? time.format(FMT_HMS) : time.format(FMT_HM);
        double fontSize = showSeconds ? 8 : 10;
        gc.setFont(Font.font("Monospaced", FontWeight.BOLD, fontSize));
        gc.fillText(text, SIZE / 2, SIZE / 2);
    }

    // ---- Analog rendering on canvas ----
    private void drawAnalogClock(LocalTime time) {
        double w = SIZE, h = SIZE;
        double cx = w / 2, cy = h / 2;
        double r = cx - 2;

        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, w, h);

        // Face
        gc.setFill(face());
        gc.fillOval(cx - r, cy - r, r * 2, r * 2);
        gc.setStroke(rim());
        gc.setLineWidth(1.2);
        gc.strokeOval(cx - r, cy - r, r * 2, r * 2);

        // Hour ticks
        for (int i = 0; i < 12; i++) {
            double angle = Math.toRadians(i * 30 - 90);
            double inner = r * 0.78;
            double outer = r * 0.93;
            gc.setStroke(ticks());
            gc.setLineWidth(i % 3 == 0 ? 1.4 : 0.8);
            gc.strokeLine(cx + inner * Math.cos(angle), cy + inner * Math.sin(angle),
                    cx + outer * Math.cos(angle), cy + outer * Math.sin(angle));
        }

        int hour = time.getHour() % 12;
        int min = time.getMinute();
        int sec = time.getSecond();

        // Hour hand
        double hAngle = Math.toRadians((hour + min / 60.0) * 30 - 90);
        gc.setStroke(hands());
        gc.setLineWidth(2.2);
        gc.strokeLine(cx, cy, cx + r * 0.45 * Math.cos(hAngle), cy + r * 0.45 * Math.sin(hAngle));

        // Minute hand
        double mAngle = Math.toRadians((min + sec / 60.0) * 6 - 90);
        gc.setStroke(hands());
        gc.setLineWidth(1.5);
        gc.strokeLine(cx, cy, cx + r * 0.65 * Math.cos(mAngle), cy + r * 0.65 * Math.sin(mAngle));

        if (showSeconds && secondMode == SecondMode.HAND) {
            double sAngle = Math.toRadians(sec * 6 - 90);
            gc.setStroke(seconds());
            gc.setLineWidth(0.7);
            gc.strokeLine(cx, cy, cx + r * 0.75 * Math.cos(sAngle), cy + r * 0.75 * Math.sin(sAngle));
        } else if (showSeconds && secondMode == SecondMode.DIGITS) {
            String s = String.format("%02d", sec);
            gc.setFill(hands());
            gc.setFont(Font.font("Monospaced", FontWeight.BOLD, 9));
            gc.setTextAlign(TextAlignment.CENTER);
            gc.setTextBaseline(VPos.CENTER);
            gc.fillText(String.valueOf(s.charAt(0)), cx - r * 0.48, cy);
            gc.fillText(String.valueOf(s.charAt(1)), cx + r * 0.48, cy);
        }

        // Center dot
        gc.setFill(hands());
        gc.fillOval(cx - 1.5, cy - 1.5, 3, 3);
    }

    // ---- Palette: light face on metallic chrome, anthracite face on the dark theme ----
    private Color face() {
        return dark ? Color.web("#252930") : Color.WHITE;
    }

    private Color rim() {
        return dark ? Color.web("#4a5160") : Color.gray(0.4);
    }

    private Color ticks() {
        return dark ? Color.web("#989faa") : Color.gray(0.35);
    }

    private Color hands() {
        return dark ? Color.web("#e3e7ed") : Color.gray(0.2);
    }

    private Color seconds() {
        return dark ? Color.web("#e06464") : Color.RED;
    }
}
