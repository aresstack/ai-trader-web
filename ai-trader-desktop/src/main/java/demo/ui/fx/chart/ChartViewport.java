package demo.ui.fx.chart;

/**
 * Track the visible candle window and an optional manual price range.
 *
 * <p>The time axis is index based, so gaps outside trading hours are compressed. The window is
 * counted in slots of one candle each and may reach beyond the first and the last candle: only so
 * the candle under the mouse can keep its place while zooming near either end of the series.
 */
final class ChartViewport {
    static final int DEFAULT_VISIBLE = 100;
    private static final int MINIMUM_VISIBLE = 5;

    private int size;
    /** Index of the candle in the leftmost slot; negative while empty slots lie before the first candle. */
    private int start;
    private int slots = DEFAULT_VISIBLE;
    /** Slots a window that starts anew shows; more than usual for a finished day that is looked at as a whole. */
    private int usual = DEFAULT_VISIBLE;
    private boolean manualPrice;
    /** The range was only held while the window moved; it still gives way to the latest price. */
    private boolean heldPrice;
    private double priceMinimum;
    private double priceMaximum;

    /**
     * Adopt a new candle count. A window that ends with the latest candle follows it; free slots
     * right of the latest candle are filled first, so nothing moves while there is room.
     */
    void resize(int newSize) {
        int oldSize = size;
        size = Math.max(0, newSize);
        if (oldSize == 0) {
            slots = Math.max(1, Math.min(usual, size));
            start = size - slots;
            manualPrice = false;
            heldPrice = false;
            return;
        }
        // A young series that is shown as a whole grows into the window until that has its usual width.
        if (start == 0 && slots == oldSize && size > oldSize && slots < usual) slots = Math.min(usual, size);
        // A much shorter series, e.g. the next day instead of the last one, still fills the window it filled before.
        if (start >= 0 && size > 0 && size < oldSize) slots = Math.min(slots, size);
        if (start + slots >= oldSize) {
            int gap = start + slots - oldSize;
            if (size > oldSize) gap = Math.max(0, gap - (size - oldSize));
            start = size - slots + gap;
        } else if (size < oldSize) {
            // A shorter series, e.g. a coarser period: the window stays filled as far as candles reach.
            start = Math.min(start, Math.max(0, size - slots));
        }
        start = inView(start);
    }

    /**
     * The series begins later than before, or earlier for a negative count, while the rest of it is the same: the window
     * keeps the candles it shows. Call it before {@link #resize}.
     */
    void shift(int dropped) {
        if (dropped == 0 || size == 0) return;
        if (start <= 0 && start + slots >= size) {
            // Everything is on screen and stays so; a series that has become longer is fitted by resize.
            if (dropped < 0) return;
            slots = Math.max(1, slots - dropped);
            size = Math.max(0, size - dropped);
            return;
        }
        size = Math.max(0, size - dropped);
        start -= dropped;
    }

    /** Take over another viewport's window and price range, e.g. for a print copy. */
    void copyFrom(ChartViewport other) {
        size = other.size;
        start = other.start;
        slots = other.slots;
        usual = other.usual;
        manualPrice = other.manualPrice;
        heldPrice = other.heldPrice;
        priceMinimum = other.priceMinimum;
        priceMaximum = other.priceMaximum;
    }

    void clear() {
        size = 0;
        start = 0;
        slots = DEFAULT_VISIBLE;
        usual = DEFAULT_VISIBLE;
        manualPrice = false;
        heldPrice = false;
    }

    /** Index of the candle in the leftmost slot; negative while the window begins before the series. */
    int start() {
        return start;
    }

    /** Index of the first visible candle. */
    int first() {
        return Math.max(0, Math.min(start, size));
    }

    /** Number of visible candles. */
    int count() {
        return Math.max(0, Math.min(start + slots, size) - first());
    }

    /** Empty slots left of the first visible candle. */
    int lead() {
        return Math.max(0, -start);
    }

    /** Width of the window in candle slots; more than {@link #count()} while a part of it is empty. */
    int slots() {
        return slots;
    }

    int size() {
        return size;
    }

    /** Zoom the time axis around a relative anchor between 0 (left) and 1 (right) of the window. */
    void zoomTime(double factor, double anchorRatio) {
        zoomTime(factor, Math.max(0, Math.min(1, anchorRatio)) * slots, slots, MINIMUM_VISIBLE);
    }

    /**
     * Zoom the time axis so that the slot under the anchor keeps its candle.
     *
     * @param anchorSlot position of the anchor in slots from the left edge of the plot, fractions included
     * @param shownSlots slots the plot shows at the moment; more than the window when its candles
     *                   have reached their widest and leave the rest of the plot empty
     * @param fewest     fewest slots the plot can show, so that a candle never grows beyond its widest
     */
    void zoomTime(double factor, double anchorSlot, int shownSlots, int fewest) {
        if (size == 0) return;
        int current = Math.max(slots, shownSlots);
        int lowest = Math.max(1, Math.max(Math.min(MINIMUM_VISIBLE, size), fewest));
        int highest = Math.max(Math.max(lowest, current), 2 * size);
        int wanted = Math.max(lowest, Math.min(highest, (int) Math.round(current * factor)));
        if (wanted == current && factor < 1 && wanted > lowest) wanted--;
        if (wanted == current && factor > 1 && wanted < highest) wanted++;
        double position = Math.max(0, Math.min(current, anchorSlot));
        // The right edge is an anchor of its own: the slot left of it keeps its candle.
        int anchored = position >= current ? current - 1 : (int) Math.floor(position);
        int target = position >= current ? wanted - 1
                : Math.min(wanted - 1, (int) Math.floor(position / current * wanted));
        slots = wanted;
        // Zooming holds its anchor wherever it is; only a candle has to stay in view.
        start = inView(start + anchored - target);
    }

    /** Move the window; a quarter of it keeps showing candles, unless zooming already left fewer. */
    void panCandles(int offset) {
        int keep = Math.max(1, Math.min(size, Math.max(1, slots / 4)));
        int lowest = Math.min(start, keep - slots);
        int highest = Math.max(start, size - keep);
        start = inView(Math.max(lowest, Math.min(start + offset, highest)));
    }

    /** How many slots {@link #showLatest} shows from now on, until {@link #clear}. */
    void setUsual(int count) {
        usual = Math.max(MINIMUM_VISIBLE, count);
    }

    void showLatest() {
        slots = Math.max(1, Math.min(usual, size));
        start = size - slots;
        manualPrice = false;
        heldPrice = false;
    }

    /** The window a view asks for; it may reach beyond either end, but one candle always stays in it. */
    void show(int first, int wantedSlots) {
        slots = Math.max(1, wantedSlots);
        start = inView(first);
        autoPrice();
    }

    boolean manualPrice() {
        return manualPrice;
    }

    double priceMinimum() {
        return priceMinimum;
    }

    double priceMaximum() {
        return priceMaximum;
    }

    /** Scale the price range around an anchor price; switches to manual price scaling. */
    void zoomPrice(double factor, double anchor, double currentMinimum, double currentMaximum) {
        double minimum = anchor - (anchor - currentMinimum) * factor;
        double maximum = anchor + (currentMaximum - anchor) * factor;
        if (maximum - minimum <= 1e-12) return;
        setPriceRange(minimum, maximum);
    }

    void panPrice(double delta, double currentMinimum, double currentMaximum) {
        setPriceRange(currentMinimum + delta, currentMaximum + delta);
    }

    void autoPrice() {
        manualPrice = false;
        heldPrice = false;
    }

    /**
     * Keep the range the automatic scaling shows now, before the window moves: zooming or moving
     * the time axis never changes the price axis. Nothing happens once the range is fixed.
     */
    void holdPrice(double currentMinimum, double currentMaximum) {
        if (manualPrice || !(currentMaximum > currentMinimum)) return;
        setPriceRange(currentMinimum, currentMaximum);
        heldPrice = true;
    }

    /** Widen a held range just enough for a price, e.g. the latest one; a range the user chose stays. */
    void keepInView(double price) {
        if (!manualPrice || !heldPrice) return;
        // Only a price that has left the range moves it; one near the edge must not make it creep.
        double margin = (priceMaximum - priceMinimum) * 0.06;
        if (price < priceMinimum) priceMinimum = price - margin;
        else if (price > priceMaximum) priceMaximum = price + margin;
    }

    /** Widen a fixed or held range so that these prices lie in it with a little air; it never gets narrower. */
    void widen(double lowest, double highest) {
        if (!manualPrice) return;
        double air = Math.max(priceMaximum, highest) - Math.min(priceMinimum, lowest);
        if (lowest < priceMinimum) priceMinimum = Math.max(0, lowest - air * 0.04);
        if (highest > priceMaximum) priceMaximum = highest + air * 0.04;
    }

    private void setPriceRange(double minimum, double maximum) {
        manualPrice = true;
        heldPrice = false;
        priceMinimum = minimum;
        priceMaximum = maximum;
    }

    private int inView(int candidate) {
        if (size == 0) return 0;
        return Math.max(1 - slots, Math.min(candidate, size - 1));
    }
}
