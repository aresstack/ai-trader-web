package demo.ui.fx;

import com.aresstack.aitrader.domain.Candle;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import java.util.List;

public final class CandleChart extends Region {
    private final Canvas canvas = new Canvas();
    private List<Candle> candles = List.of();

    public CandleChart() {
        getChildren().add(canvas);
        setMinSize(220, 150);
    }

    public void setCandles(List<Candle> candles) {
        this.candles = List.copyOf(candles);
        draw();
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    private void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        g.setFill(Color.WHITE);
        g.fillRect(0, 0, width, height);
        if (candles.isEmpty() || width < 100 || height < 80) return;
        double low = candles.stream().mapToDouble(c -> c.low().doubleValue()).min().orElseThrow();
        double high = candles.stream().mapToDouble(c -> c.high().doubleValue()).max().orElseThrow();
        double range = Math.max(high - low, 0.01);
        double plotHeight = height - 50;
        double step = (width - 65) / candles.size();
        g.setFill(Color.DIMGRAY);
        g.fillText("Handelszeitachse (komprimiert)", 10, 14);
        for (int i = 0; i < candles.size(); i++) {
            Candle c = candles.get(i);
            double x = 12 + step * (i + 0.5);
            double yHigh = y(c.high().doubleValue(), high, range, plotHeight);
            double yLow = y(c.low().doubleValue(), high, range, plotHeight);
            double yOpen = y(c.open().doubleValue(), high, range, plotHeight);
            double yClose = y(c.close().doubleValue(), high, range, plotHeight);
            Color color = c.close().compareTo(c.open()) >= 0 ? Color.SEAGREEN : Color.FIREBRICK;
            g.setStroke(color);
            g.setFill(color);
            g.strokeLine(x, yHigh, x, yLow);
            g.fillRect(x - step * .3, Math.min(yOpen, yClose), Math.max(1, step * .6),
                    Math.max(1, Math.abs(yOpen - yClose)));
        }
        g.setFill(Color.DIMGRAY);
        g.fillText(String.format("%.2f", high), width - 49, 26);
        g.fillText(String.format("%.2f", low), width - 49, 20 + plotHeight);
    }

    private double y(double value, double high, double range, double height) {
        return 20 + (high - value) / range * height;
    }
}
