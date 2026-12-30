package demo.ui.fx.toolwindow;

import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * Stroked line icons on a 24x24 grid. Paths are our own; colour comes from CSS via the
 * {@code icon} style class so icons follow the theme and the button state.
 */
public final class Icons {
    public static final String STAR = "M12 3 L14.8 9 L21 9.8 L16.5 14.1 L17.6 20.4 L12 17.4 L6.4 20.4 L7.5 14.1 L3 9.8 L9.2 9 Z";
    public static final String SEARCH = "M10.5 4 A6.5 6.5 0 1 0 10.5 17 A6.5 6.5 0 1 0 10.5 4 Z M15.3 15.3 L20.5 20.5";
    public static final String BRIEFCASE = "M4 8 H20 V19 H4 Z M9 8 V5.5 H15 V8 M4 13 H20";
    public static final String CANDLES = "M6 4 V7 M6 13 V20 M4 7 H8 V13 H4 Z M12 3 V6 M12 16 V21 M10 6 H14 V16 H10 Z M18 5 V9 M18 15 V19 M16 9 H20 V15 H16 Z";
    public static final String NEWS = "M4 5 H18 V19 H6 A2 2 0 0 1 4 17 Z M18 9 H20 V17 A2 2 0 0 1 18 19 M7 9 H12 V13 H7 Z M14 9 H15.5 M14 12 H15.5 M7 16 H15.5";
    /** Following a topic: a feed that sends out news, the usual sign for it. */
    public static final String FEED = "M6 18 H6.01 M5 11.5 A7.5 7.5 0 0 1 12.5 19 M5 5 A14 14 0 0 1 19 19";
    public static final String CHAT = "M4 5 H20 V16 H10 L6 19.5 V16 H4 Z";
    public static final String TICKET = "M5 5 H19 V19 L17 17.5 L15 19 L13 17.5 L11 19 L9 17.5 L7 19 L5 17.5 Z M8 9 H16 M8 12.5 H13";
    public static final String LIST = "M8 6 H20 M8 12 H20 M8 18 H20 M4 6 H4.01 M4 12 H4.01 M4 18 H4.01";
    public static final String CLOCK = "M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M12 7.5 V12 L15 14";
    public static final String BELL = "M6 16 V11 A6 6 0 0 1 18 11 V16 L19.5 18 H4.5 Z M10 20 A2 2 0 0 0 14 20";
    public static final String FILTER = "M4 5 H20 L14 12.5 V19 L10 17 V12.5 Z";
    public static final String SECTOR = "M3 20 H21 M5 20 V10 L9 8 V20 M9 20 V4 L15 7 V20 M15 20 V11 L19 12.5 V20";
    public static final String INDEX = "M3 17 L8 11 L12 14 L21 5 M15 5 H21 V11";
    public static final String MENU = "M4 7 H20 M4 12 H20 M4 17 H20";
    public static final String MINIMIZE = "M5 12 H19";
    public static final String CLOSE = "M6 6 L18 18 M18 6 L6 18";
    public static final String MORE = "M6 12 H6.01 M12 12 H12.01 M18 12 H18.01";
    public static final String GEAR = "M12 8.5 A3.5 3.5 0 1 0 12 15.5 A3.5 3.5 0 1 0 12 8.5 Z M12 2.5 V5 M12 19 V21.5 M2.5 12 H5 M19 12 H21.5 M5.3 5.3 L7 7 M17 17 L18.7 18.7 M5.3 18.7 L7 17 M17 7 L18.7 5.3";
    public static final String PLUG = "M9 3 V8 M15 3 V8 M6 8 H18 V11 A6 6 0 0 1 6 11 Z M12 17 V21";
    /** The microphone crossed out: muted. */
    public static final String MIC_OFF = "M9 4 A3 3 0 0 1 15 4 V11 A3 3 0 0 1 9 11 Z M6 10 A6 6 0 0 0 18 10 M12 16 V20 "
            + "M9 20 H15 M4.5 3.5 L19.5 19.5";
    public static final String MIC = "M9 4 A3 3 0 0 1 15 4 V11 A3 3 0 0 1 9 11 Z M6 10 A6 6 0 0 0 18 10 M12 16 V20 M9 20 H15";
    public static final String SEND = "M4 12 L20 4 L16 20 L12 13 Z";
    public static final String EXPAND = "M9 4 H4 V9 M15 4 H20 V9 M9 20 H4 V15 M15 20 H20 V15";
    public static final String REFRESH = "M19 12 A7 7 0 1 1 16.9 7 M17 3 V7.5 H12.5";
    public static final String UNDOCK = "M14 4 H20 V10 M20 4 L11 13 M9 6 H5 V19 H18 V15";
    public static final String DOCK = "M20 10 H14 V4 M14 10 L21 3 M9 6 H5 V19 H18 V15";
    public static final String RESTORE = "M9 9 H4 V4 M15 9 H20 V4 M9 15 H4 V20 M15 15 H20 V20";
    public static final String PLUS = "M12 5 V19 M5 12 H19";
    public static final String VOLUME = "M4 20 V13 M8 20 V9 M12 20 V15 M16 20 V6 M20 20 V11";
    public static final String SKIP_END = "M5 5 L15 12 L5 19 Z M19 5 V19";
    /** A chain: this window shows the instrument of another one. Only for the link between windows, nothing else. */
    public static final String LINK = "M10 14 A4 4 0 0 0 15.7 14 L18.5 11.2 A4 4 0 0 0 12.8 5.5 L11.3 7 M14 10 A4 4 0 0 0 8.3 10 L5.5 12.8 A4 4 0 0 0 11.2 18.5 L12.7 17";
    /** The chain crossed out: this window has an instrument of its own. */
    public static final String LINK_OFF = "M10 14 A4 4 0 0 0 15.7 14 L18.5 11.2 A4 4 0 0 0 12.8 5.5 L11.3 7 M14 10 A4 4 0 0 0 8.3 10 L5.5 12.8 A4 4 0 0 0 11.2 18.5 L12.7 17 M4 4 L20 20";
    public static final String LINE_CHART = "M3 18 L8 11 L12 14 L16 7 L21 10";
    /** A price that swings up and down within its bounds. */
    public static final String VOLATILITY = "M3 5 H21 M3 19 H21 M3 12 L6 8.5 L9.5 15.5 L13 7.5 L16.5 16 L19 10.5 L21 12";
    public static final String STEP_CHART = "M3 18 H7 V13 H11 V15 H15 V8 H19 V11 H21";
    public static final String AREA_CHART = "M3 19 H21 V10 L16 13 L12 8 L8 12 L3 15 Z";
    public static final String DOT_CHART = "M4 17 H4.01 M8 12 H8.01 M12 14 H12.01 M16 7 H16.01 M20 10 H20.01";
    public static final String BAR_CHART = "M6 5 V19 M4 9 H6 M6 15 H8 M12 3 V17 M10 7 H12 M12 12 H14 M18 7 V21 M16 11 H18 M18 17 H20";
    public static final String ARROW_RIGHT = "M5 12 H19 M13 6 L19 12 L13 18";
    public static final String ARROW_LEFT = "M19 12 H5 M11 6 L5 12 L11 18";
    /** One thing in place of the other, and back. */
    public static final String SWAP = "M4 8.5 H19 M15 4.5 L19 8.5 L15 12.5 M20 15.5 H5 M9 11.5 L5 15.5 L9 19.5";
    /** Working something out: a pocket calculator. */
    public static final String CALCULATOR = "M6 3 H18 V21 H6 Z M9 6.5 H15 V9 H9 Z M9.5 12.5 H9.51 M12 12.5 H12.01 M14.5 12.5 H14.51 M9.5 15 H9.51 M12 15 H12.01 M14.5 15 H14.51 M9.5 17.5 H9.51 M12 17.5 H12.01 M14.5 17.5 H14.51";
    public static final String CHEVRON_DOWN = "M6 9 L12 15 L18 9";
    public static final String CHEVRON_UP = "M6 15 L12 9 L18 15";
    public static final String LAYERS = "M3 17 L7 12 L10 15 L14 8 L17 11 L21 5 M3 20 L7 16 L10 18 L14 13 L17 15 L21 11";
    public static final String GLOBE = "M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M3 12 H21 M12 3 C8.5 6.5 8.5 17.5 12 21 M12 3 C15.5 6.5 15.5 17.5 12 21";
    public static final String BUILDING = "M4 20 H20 M6 20 V5 H14 V20 M14 11 H18 V20 M8.5 8 H9.5 M11 8 H12 M8.5 11 H9.5 M11 11 H12 M8.5 14 H9.5 M11 14 H12 M9 20 V17 H11 V20";
    public static final String ANALYST = "M4 5 H20 V15 H11 L7 18.5 V15 H4 Z M7.5 12 L10 9.5 L12.5 11.5 L16.5 7.5";
    public static final String WARRANT = "M5 4 H15 L19 8 V20 H5 Z M15 4 V8 H19 M8 12 L11 15 L16 10 M8 17 H16";
    public static final String CERTIFICATE = "M4 5 H20 V17 H4 Z M7 9 H13 M7 12 H11 M15.5 12 A2.2 2.2 0 1 0 15.5 16.4 A2.2 2.2 0 1 0 15.5 12 Z M14.5 16 L13.5 20 L15.5 18.8 L17.5 20 L16.5 16";
    /** Reading aloud: a loudspeaker with two waves. */
    public static final String SPEAKER = "M4 9.5 H8 L13 5.5 V18.5 L8 14.5 H4 Z M16.5 9 A4.2 4.2 0 0 1 16.5 15 M18.8 6.5 A7.5 7.5 0 0 1 18.8 17.5";
    /** Reading new answers aloud by itself: a triangle to switch it on, two bars to silence it. */
    /** Two joined notes: the running price as music. */
    public static final String NOTE = "M9 17.5 V5.5 L19 3.5 V15.5 M9 9 L19 7 M9 17.5 A2.5 2.5 0 1 1 4 17.5 A2.5 2.5 0 1 1 9 17.5 Z M19 15.5 A2.5 2.5 0 1 1 14 15.5 A2.5 2.5 0 1 1 19 15.5 Z";
    public static final String PLAY = "M9 6.5 L18 12 L9 17.5 Z";
    public static final String PAUSE = "M9 6.5 V17.5 M15 6.5 V17.5";
    /** Ending what is running: a square. */
    public static final String STOP = "M7 7 H17 V17 H7 Z";
    /** Deleting something for good: a bin. */
    public static final String TRASH = "M5 7 H19 M10 7 V4.5 H14 V7 M7 7 L8 20 H16 L17 7 M10.5 10.5 V16.5 M13.5 10.5 V16.5";
    /** Information on demand: a circle with an i. */
    public static final String INFO = "M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M12 11 V16.5 M12 7.5 H12.01";
    /** Settings: three sliders with their knobs at different positions. */
    public static final String SLIDERS = "M4 6 H13 M17 6 H20 M15 4 A2 2 0 1 0 15 8 A2 2 0 1 0 15 4 Z "
            + "M4 12 H7 M11 12 H20 M9 10 A2 2 0 1 0 9 14 A2 2 0 1 0 9 10 Z "
            + "M4 18 H12 M16 18 H20 M14 16 A2 2 0 1 0 14 20 A2 2 0 1 0 14 16 Z";
    /** An eye, for showing and hiding. */
    public static final String EYE = "M2.5 12 C5.5 7 8.5 5.5 12 5.5 C15.5 5.5 18.5 7 21.5 12 C18.5 17 15.5 18.5 12 18.5 C8.5 18.5 5.5 17 2.5 12 Z "
            + "M12 9 A3 3 0 1 0 12 15 A3 3 0 1 0 12 9 Z";
    public static final String INDICATORS = "M3 14 L8 8 L12 12 L17 5 L21 9 M3 19 H21";
    /** Exchange building: one instrument, several trading venues. */
    public static final String EXCHANGE = "M4 20 H20 M5 9.5 H19 M12 4 L19 8 H5 Z M7 9.5 V18 M10.3 9.5 V18 M13.7 9.5 V18 M17 9.5 V18";
    /** Account: an id card with a person on the left and two text lines. */
    public static final String ACCOUNT = "M3 6 H21 V18 H3 Z M8.5 9 A1.8 1.8 0 1 0 8.5 12.6 A1.8 1.8 0 1 0 8.5 9 Z M5.5 15.5 A3 3 0 0 1 11.5 15.5 M14 10 H18.5 M14 13.5 H17";
    /** Available cash: a wallet with its clasp. */
    public static final String WALLET = "M4 7 H18 V19 H4 Z M4 7 L15 4 V7 M14 11 H20 V15 H14 Z M16.5 13 H16.51";
    /** A telephone receiver, for a spoken conversation. */
    public static final String PHONE = "M6 3.5 H9.5 L11 8 L8.8 9.6 C9.9 12 12 14.1 14.4 15.2 L16 13 L20.5 14.5 V18 C20.5 19.4 19.4 20.5 18 20.5 C10 20.5 3.5 14 3.5 6 C3.5 4.6 4.6 3.5 6 3.5 Z";
    /** A tick, for confirming something. */
    public static final String CHECK = "M5 12.5 L10 17.5 L19 7";
    /** A whiteboard on its stand, with a line drawn on it. */
    public static final String WHITEBOARD = "M3 4.5 H21 V16 H3 Z M8 20.5 L10 16 M16 20.5 L14 16 M7 12 L10.5 8.5 L13 11 L17 7.5";
    /** A warning sign, for something reported. */
    public static final String ALERT = "M12 4 L21 19.5 H3 Z M12 10 V14.5 M12 17.2 H12.01";
    /** A calendar sheet, for dates and releases. */
    public static final String CALENDAR = "M5 6 H19 V20 H5 Z M5 10.5 H19 M9 3.5 V8 M15 3.5 V8 M8.5 14 H10 M14 14 H15.5 M8.5 17 H10";
    /** A house, for the page the day starts on. */
    public static final String HOME = "M3.5 11 L12 4 L20.5 11 M6 9.5 V20 H18 V9.5 M10 20 V14 H14 V20";
    /** A price that fell and turns: the pullback. */
    public static final String PULLBACK = "M3 6 L8 9 L13 18 L17 12 L21 14 M10 18 H13 V15";
    /** A light bulb, for an idea. */
    public static final String BULB = "M9 16 C9 13.5 6.5 12.5 6.5 9 A5.5 5.5 0 0 1 17.5 9 C17.5 12.5 15 13.5 15 16 Z M9.5 18.5 H14.5 M10.5 21 H13.5";
    /** An open book, for a journal. */
    public static final String BOOK = "M12 6.5 C10 5 7 4.5 3.5 4.8 V18.3 C7 18 10 18.5 12 20 C14 18.5 17 18 20.5 18.3 V4.8 C17 4.5 14 5 12 6.5 Z M12 6.5 V20";
    /** A flask, for research. */
    public static final String FLASK = "M9.5 3.5 H14.5 M10.5 3.5 V9.5 L5.5 18 A1.7 1.7 0 0 0 7 20.5 H17 A1.7 1.7 0 0 0 18.5 18 L13.5 9.5 V3.5 M8 15 H16";
    /** A graduation cap, for learning. */
    public static final String SCHOOL = "M2.5 9.5 L12 5 L21.5 9.5 L12 14 Z M6.5 11.5 V16 C8 17.8 10 18.5 12 18.5 C14 18.5 16 17.8 17.5 16 V11.5 M21.5 9.5 V15";
    public static final String PIN = "M9 4 H15 L14 10 L17 13 H7 L10 10 Z M12 13 V20";
    /** A page outside the program: the globe with an arrow leaving it. */
    public static final String WEB = "M10.5 4.5 A8 8 0 1 0 19.5 13.5 M2.6 12.5 H13.5 M10.5 4.5 C7 8.5 7 16.5 10.8 20.4 M13.5 10.5 L20.5 3.5 M15 3.5 H20.5 V9";
    /** Copying: a sheet in front of another. */
    public static final String COPY = "M9 8 H19 V20 H9 Z M6 16 H5 V4 H15 V5";
    /** Pasting: a board with a clip and what was written on it. */
    public static final String PASTE = "M8.5 5 H5.5 V20.5 H18.5 V5 H15.5 M8.5 3.5 H15.5 V7 H8.5 Z M8.5 11.5 H15.5 M8.5 15.5 H13";
    /** Opening a file: a folder. */
    public static final String FOLDER = "M3.5 6 H9.5 L11.5 8.5 H20.5 V19 H3.5 Z";
    /** The chosen instrument alone: a sight. */
    public static final String TARGET = "M12 5.5 A6.5 6.5 0 1 0 12 18.5 A6.5 6.5 0 1 0 12 5.5 Z M12 2.5 V8 M12 16 V21.5 M2.5 12 H8 M16 12 H21.5";
    /** A paper clip, for something attached. */
    public static final String CLIP = "M19.5 11 L11.9 18.6 A4.4 4.4 0 0 1 5.7 12.4 L13.4 4.7 A2.9 2.9 0 0 1 17.5 8.8 L9.9 16.4 A1.4 1.4 0 0 1 7.9 14.4 L14.9 7.4";

    private Icons() {
    }

    /** Build an icon node; size is the rendered edge length in pixels. */
    public static Node of(String path, double size) {
        SVGPath shape = new SVGPath();
        shape.setContent(path);
        shape.getStyleClass().add("icon");
        shape.setFill(null);
        shape.setStrokeWidth(1.6 * 24 / size);
        shape.setStrokeLineCap(StrokeLineCap.ROUND);
        shape.setStrokeLineJoin(StrokeLineJoin.ROUND);
        Group group = new Group(shape);
        double scale = size / 24;
        group.setScaleX(scale);
        group.setScaleY(scale);
        // Wrap so layout sees the scaled size instead of the 24px path bounds.
        javafx.scene.layout.StackPane box = new javafx.scene.layout.StackPane(group);
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        box.getStyleClass().add("icon-box");
        return box;
    }
}
