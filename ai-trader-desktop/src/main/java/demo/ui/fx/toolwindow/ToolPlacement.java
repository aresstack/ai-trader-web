package demo.ui.fx.toolwindow;

/** One of the four tool-window slots around the central area, as in IntelliJ. */
public enum ToolPlacement {
    LEFT_TOP(Side.LEFT, Section.TOP),
    LEFT_BOTTOM(Side.LEFT, Section.BOTTOM),
    RIGHT_TOP(Side.RIGHT, Section.TOP),
    RIGHT_BOTTOM(Side.RIGHT, Section.BOTTOM);

    public enum Side { LEFT, RIGHT }

    public enum Section { TOP, BOTTOM }

    private final Side side;
    private final Section section;

    ToolPlacement(Side side, Section section) {
        this.side = side;
        this.section = section;
    }

    public Side side() {
        return side;
    }

    public Section section() {
        return section;
    }

    public static ToolPlacement of(Side side, Section section) {
        for (ToolPlacement placement : values()) {
            if (placement.side == side && placement.section == section) return placement;
        }
        throw new IllegalArgumentException("No placement for " + side + "/" + section);
    }
}
