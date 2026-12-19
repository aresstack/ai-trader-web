package demo.ui.fx.chart;

/**
 * Track the visible candle window and an optional manual price range.
 *
 * <p>The time axis is index based, so gaps outside trading hours are compressed.
 */
final class ChartViewport {
    static final int DEFAULT_VISIBLE = 100;
    private static final int MINIMUM_VISIBLE = 5;

    private int size;
    private int first;
    private int visible = DEFAULT_VISIBLE;
    private boolean manualPrice;
    private double priceMinimum;
    private double priceMaximum;

    /** Adopt a new candle count; stay at the latest candle when it was visible before. */
    void resize(int newSize) {
        boolean wasEmpty = size == 0;
        boolean atEnd = first + count() >= size;
        size = Math.max(0, newSize);
        if (wasEmpty) {
            visible = Math.max(1, Math.min(DEFAULT_VISIBLE, size));
            first = Math.max(0, size - visible);
            manualPrice = false;
        } else if (atEnd) {
            first = Math.max(0, size - visible);
        } else {
            first = clampFirst(first);
        }
    }

    /** Take over another viewport's window and price range, e.g. for a print copy. */
    void copyFrom(ChartViewport other) {
        size = other.size;
        first = other.first;
        visible = other.visible;
        manualPrice = other.manualPrice;
        priceMinimum = other.priceMinimum;
        priceMaximum = other.priceMaximum;
    }

    void clear() {
        size = 0;
        first = 0;
        visible = DEFAULT_VISIBLE;
        manualPrice = false;
    }

    int first() {
        return first;
    }

    int count() {
        return Math.max(0, Math.min(visible, size - first));
    }

    int size() {
        return size;
    }

    /** Zoom the time axis around a relative anchor between 0 (left) and 1 (right). */
    void zoomTime(double factor, double anchorRatio) {
        if (size == 0) return;
        int oldCount = count();
        int newCount = Math.max(Math.min(MINIMUM_VISIBLE, size),
                Math.min(size, (int) Math.round(oldCount * factor)));
        if (newCount == oldCount && factor < 1 && newCount > 1) newCount--;
        double ratio = Math.max(0, Math.min(1, anchorRatio));
        double anchor = first + ratio * oldCount;
        visible = newCount;
        first = clampFirst((int) Math.round(anchor - ratio * newCount));
    }

    void panCandles(int offset) {
        first = clampFirst(first + offset);
    }

    void showLatest() {
        visible = Math.max(1, Math.min(DEFAULT_VISIBLE, size));
        first = Math.max(0, size - visible);
        manualPrice = false;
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
    }

    private void setPriceRange(double minimum, double maximum) {
        manualPrice = true;
        priceMinimum = minimum;
        priceMaximum = maximum;
    }

    private int clampFirst(int candidate) {
        return Math.max(0, Math.min(candidate, Math.max(0, size - visible)));
    }
}
