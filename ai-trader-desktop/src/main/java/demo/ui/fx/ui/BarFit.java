package demo.ui.fx.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * What fits into a bar of a given width. Where not everything does, the parts give way one step after the other,
 * in the order the steps are asked for; a step does nothing once the rest fits. So the bar shows the same at the
 * same width, whichever way the window got there.
 */
final class BarFit {
    /** A part of the bar: as wide as it wants to be, narrower, or gone. */
    static final class Part {
        final double wanted, least, gap;
        private double width;
        private boolean in = true;

        /**
         * @param least how narrow it can get; the same as {@code wanted} for a part that is shown whole or not at all
         * @param gap   the space beside it, which goes with it
         */
        Part(double wanted, double least, double gap) {
            this.wanted = wanted;
            this.least = Math.min(least, wanted);
            this.gap = gap;
            this.width = wanted;
        }

        boolean in() {
            return in;
        }

        void reset() {
            width = wanted;
            in = true;
        }

        double width() {
            return in ? width : 0;
        }
    }

    private final List<List<Part>> narrowed = new ArrayList<>();
    /** What the parts need beyond the room there is; less than nothing when there is some to spare. */
    private double over;

    BarFit(double room, List<Part> parts) {
        over = parts.stream().mapToDouble(part -> part.wanted + part.gap).sum() - room;
    }

    /** From here on there is this much more room: what gives way next only has to make things fit, not to leave them air. */
    BarFit more(double room) {
        over -= room;
        return this;
    }

    /** The part leaves the bar, if that is still too full. */
    BarFit leave(Part part) {
        return over > 0 ? drop(part) : this;
    }

    /** The part leaves the bar, however much room there is: it got too narrow to be of use. */
    BarFit drop(Part part) {
        if (part.in) over -= part.width + part.gap;
        part.in = false;
        return this;
    }

    /** The parts get narrower by what is missing, the widest first, none beyond its least width. */
    BarFit narrow(List<Part> parts) {
        List<Part> group = parts.stream().filter(Part::in).toList();
        if (over > 0 && !group.isEmpty()) {
            narrowed.add(group);
            over -= share(group, total(group) - over);
        }
        return this;
    }

    /** Ends the steps: room the last one freed beyond the need goes back to what got narrower before; returns what is left. */
    double spare() {
        for (List<Part> group : narrowed.reversed()) {
            List<Part> left = group.stream().filter(Part::in).toList();
            if (over < 0 && !left.isEmpty()) over -= share(left, total(left) - over);
        }
        return Math.max(0, -over);
    }

    private static double total(List<Part> parts) {
        return parts.stream().mapToDouble(Part::width).sum();
    }

    /** Gives the parts this much room together, the same to all that want more; returns by how much they got narrower. */
    private static double share(List<Part> parts, double room) {
        double before = total(parts);
        double low = 0, high = parts.stream().mapToDouble(part -> part.wanted).max().orElse(0);
        for (int step = 0; step < 30; step++) {
            double level = (low + high) / 2;
            if (parts.stream().mapToDouble(part -> at(part, level)).sum() > room) high = level;
            else low = level;
        }
        for (Part part : parts) part.width = Math.max(part.least, Math.min(part.wanted, Math.floor(at(part, low) + 0.01)));
        return before - total(parts);
    }

    private static double at(Part part, double level) {
        return Math.max(part.least, Math.min(part.wanted, level));
    }
}
