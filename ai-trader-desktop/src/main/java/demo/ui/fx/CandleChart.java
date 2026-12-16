package demo.ui.fx;

import com.aresstack.aitrader.domain.Candle;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CandleChart extends Region {
    private static final double LEFT = 12;
    private static final double RIGHT = 75;
    private static final double TOP = 38;
    private static final double BOTTOM = 32;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm")
            .withZone(ZoneId.systemDefault());

    private final Canvas canvas = new Canvas();
    private List<Candle> candles = Collections.emptyList();
    private int first;
    private int visible = 100;
    private double mouseX = -1;
    private double mouseY = -1;
    private double dragX;
    private int dragFirst;

    public CandleChart() {
        getChildren().add(canvas);
        setMinSize(220, 150);
        canvas.setOnMouseMoved(event -> {
            mouseX = event.getX();
            mouseY = event.getY();
            draw();
        });
        canvas.setOnMouseExited(event -> {
            mouseX = -1;
            mouseY = -1;
            draw();
        });
        canvas.setOnScroll(event -> {
            zoom(event.getDeltaY() > 0 ? 0.8 : 1.25, event.getX());
            event.consume();
        });
        canvas.setOnMousePressed(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                dragX = event.getX();
                dragFirst = first;
            }
        });
        canvas.setOnMouseDragged(event -> {
            if (event.isPrimaryButtonDown() && !candles.isEmpty()) {
                double step = plotWidth() / Math.max(1, count());
                first = clampFirst(dragFirst - (int) Math.round((event.getX() - dragX) / step));
                draw();
            }
        });
    }

    public void setCandles(List<Candle> values) {
        boolean wasEmpty = candles.isEmpty();
        boolean atEnd = first + count() >= candles.size();
        candles = Collections.unmodifiableList(new ArrayList<>(values));
        if (wasEmpty) {
            visible = Math.max(1, Math.min(100, candles.size()));
            first = Math.max(0, candles.size() - visible);
        } else if (atEnd) {
            first = Math.max(0, candles.size() - visible);
        } else {
            first = clampFirst(first);
        }
        draw();
    }

    @Override protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    private void zoom(double factor, double x) {
        if (candles.isEmpty()) return;
        int oldCount = count();
        int newCount = Math.max(Math.min(5, candles.size()),
                Math.min(candles.size(), (int) Math.round(oldCount * factor)));
        double ratio = Math.max(0, Math.min(1, (x - LEFT) / Math.max(1, plotWidth())));
        double anchor = first + ratio * oldCount;
        visible = newCount;
        first = clampFirst((int) Math.round(anchor - ratio * newCount));
        draw();
    }

    private int count() {
        return Math.min(visible, candles.size() - first);
    }

    private int clampFirst(int candidate) {
        return Math.max(0, Math.min(candidate, Math.max(0, candles.size() - visible)));
    }

    private double plotWidth() {
        return Math.max(1, canvas.getWidth() - LEFT - RIGHT);
    }

    private void draw() {
        GraphicsContext graphics = canvas.getGraphicsContext2D();
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.setFill(Color.WHITE);
        graphics.fillRect(0, 0, width, height);
        if (candles.isEmpty() || width < 150 || height < 120) return;

        int count = count();
        double priceBottom = TOP + (height - TOP - BOTTOM) * 0.72;
        double volumeBottom = height - BOTTOM;
        double minimum = Double.POSITIVE_INFINITY;
        double maximum = Double.NEGATIVE_INFINITY;
        double volumeMaximum = 0;
        for (int i = first; i < first + count; i++) {
            Candle candle = candles.get(i);
            minimum = Math.min(minimum, candle.low().doubleValue());
            maximum = Math.max(maximum, candle.high().doubleValue());
            volumeMaximum = Math.max(volumeMaximum, candle.volume().doubleValue());
        }
        double range = maximum - minimum;
        if (range == 0) range = Math.max(Math.abs(maximum) * 0.01, 0.01);
        double step = plotWidth() / count;
        graphics.setFill(Color.DIMGRAY);
        graphics.fillText("Handelszeitachse (komprimiert)", LEFT, 15);
        graphics.fillText(String.format("%.4f", maximum), width - RIGHT + 5, TOP + 5);
        graphics.fillText(String.format("%.4f", minimum), width - RIGHT + 5, priceBottom);
        graphics.strokeLine(LEFT, priceBottom + 5, width - RIGHT, priceBottom + 5);
        for (int i = 0; i < count; i++) {
            Candle candle = candles.get(first + i);
            double x = LEFT + (i + 0.5) * step;
            double highY = priceY(candle.high().doubleValue(), maximum, range, priceBottom);
            double lowY = priceY(candle.low().doubleValue(), maximum, range, priceBottom);
            double openY = priceY(candle.open().doubleValue(), maximum, range, priceBottom);
            double closeY = priceY(candle.close().doubleValue(), maximum, range, priceBottom);
            Color color = candle.close().compareTo(candle.open()) >= 0 ? Color.SEAGREEN : Color.FIREBRICK;
            graphics.setStroke(color);
            graphics.setFill(color);
            graphics.strokeLine(x, highY, x, lowY);
            graphics.fillRect(x - step * 0.3, Math.min(openY, closeY), Math.max(1, step * 0.6),
                    Math.max(1, Math.abs(openY - closeY)));
            if (volumeMaximum > 0) {
                double volumeHeight = candle.volume().doubleValue() / volumeMaximum
                        * Math.max(0, volumeBottom - priceBottom - 12);
                graphics.fillRect(x - step * 0.3, volumeBottom - volumeHeight,
                        Math.max(1, step * 0.6), volumeHeight);
            }
        }
        graphics.setFill(Color.DIMGRAY);
        graphics.fillText(TIME.format(candles.get(first).time()), LEFT, height - 8);
        graphics.fillText(TIME.format(candles.get(first + count - 1).time()),
                Math.max(LEFT, width - RIGHT - 100), height - 8);
        drawCrosshair(graphics, count, step, priceBottom, volumeBottom);
    }

    private double priceY(double price, double maximum, double range, double bottom) {
        return TOP + (maximum - price) / range * (bottom - TOP);
    }

    private void drawCrosshair(GraphicsContext graphics, int count, double step,
                               double priceBottom, double volumeBottom) {
        if (mouseX < LEFT || mouseX >= LEFT + plotWidth() || mouseY < TOP || mouseY > volumeBottom) return;
        int index = Math.min(count - 1, (int) ((mouseX - LEFT) / step));
        Candle candle = candles.get(first + index);
        double x = LEFT + (index + 0.5) * step;
        graphics.setStroke(Color.GRAY);
        graphics.strokeLine(x, TOP, x, volumeBottom);
        if (mouseY <= priceBottom) graphics.strokeLine(LEFT, mouseY, LEFT + plotWidth(), mouseY);
        graphics.setFill(Color.DIMGRAY);
        String label = TIME.format(candle.time()) + "  O " + candle.open() + "  H " + candle.high()
                + "  L " + candle.low() + "  C " + candle.close() + "  V " + candle.volume();
        graphics.fillText(label, LEFT, 30, plotWidth());
    }
}
