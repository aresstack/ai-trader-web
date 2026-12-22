package com.aresstack.aitrader.analysis.research.sectors.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Squarified treemap layout (Bruls, Huizing, van Wijk): areas proportional to the weights, tiles
 * as close to squares as the order allows. Pure geometry without any UI type.
 */
public final class Treemap {
    private Treemap() {
    }

    /** An axis-parallel rectangle. */
    public record Rect(double x, double y, double width, double height) {
        public static final Rect EMPTY = new Rect(0, 0, 0, 0);

        public double area() {
            return width * height;
        }

        public boolean contains(double px, double py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }

        /** The rectangle without a band of {@code top} at its upper edge and {@code inset} on every side. */
        public Rect inner(double top, double inset) {
            double w = Math.max(0, width - 2 * inset);
            double h = Math.max(0, height - top - 2 * inset);
            return new Rect(x + inset, y + top + inset, w, h);
        }
    }

    /**
     * Lay the weights into the bounds. The result has one rectangle per weight in the order of
     * the input; weights that are not positive get an empty rectangle.
     */
    public static List<Rect> squarify(List<Double> weights, Rect bounds) {
        Rect[] result = new Rect[weights.size()];
        java.util.Arrays.fill(result, Rect.EMPTY);
        List<Integer> order = IntStream.range(0, weights.size()).boxed()
                .filter(index -> weights.get(index) != null && weights.get(index) > 0 && !weights.get(index).isNaN())
                .sorted(Comparator.comparingDouble((Integer index) -> weights.get(index)).reversed()).toList();
        double total = order.stream().mapToDouble(weights::get).sum();
        if (order.isEmpty() || total <= 0 || bounds.area() <= 0) return List.of(result);
        double scale = bounds.area() / total;
        double x = bounds.x();
        double y = bounds.y();
        double width = bounds.width();
        double height = bounds.height();
        int next = 0;
        while (next < order.size()) {
            double side = Math.min(width, height);
            List<Integer> row = new ArrayList<>();
            double rowArea = 0;
            double worst = Double.MAX_VALUE;
            while (next < order.size()) {
                double area = weights.get(order.get(next)) * scale;
                double candidate = worst(row, weights, scale, rowArea + area, area, side);
                if (!row.isEmpty() && candidate > worst) break;
                row.add(order.get(next));
                rowArea += area;
                worst = candidate;
                next++;
            }
            double thickness = side <= 0 ? 0 : rowArea / side;
            double offset = 0;
            boolean wide = width >= height;
            for (int index : row) {
                double length = thickness <= 0 ? 0 : weights.get(index) * scale / thickness;
                result[index] = wide ? new Rect(x, y + offset, thickness, length) : new Rect(x + offset, y, length, thickness);
                offset += length;
            }
            if (wide) {
                x += thickness;
                width = Math.max(0, width - thickness);
            } else {
                y += thickness;
                height = Math.max(0, height - thickness);
            }
        }
        return List.of(result);
    }

    /** Worst aspect ratio of a row with the given total area along a side, including the new area. */
    private static double worst(List<Integer> row, List<Double> weights, double scale, double rowArea, double added, double side) {
        double largest = added;
        double smallest = added;
        for (int index : row) {
            double area = weights.get(index) * scale;
            largest = Math.max(largest, area);
            smallest = Math.min(smallest, area);
        }
        double square = side * side;
        double sum = rowArea * rowArea;
        return Math.max(square * largest / sum, sum / (square * smallest));
    }
}
