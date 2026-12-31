package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Finds places for the windows of the central area, so that they stand side by side instead of on top
 * of each other. It knows rectangles and what each kind of window needs ({@link PanelSize}), nothing
 * about a user interface.
 *
 * <p>A new window takes the largest free area. Without one that is large enough, an open window gives up
 * a part of its place, in the way that leaves both readable. If none can, all windows move together into
 * rows or columns. Only when the area has no room for another readable window at all does the new one lie on
 * others: exactly on one, like a second tab, or on a few neighbours together when one place is too small.
 *
 * <p>Every place given here is a share of the area ({@link PanelBounds#shared()}). A place the user chose
 * by hand is in pixels, which is how the two are told apart: windows placed here take over the room a
 * closed neighbour leaves, a window the user placed never changes its size by itself.
 */
public final class WindowPlaces {
    /** An open window and its place, in shares or measured in any area. */
    public record Window(String id, PanelKind kind, PanelBounds place) { }

    /** The ways to put all open windows in order at once. */
    public enum Arrangement {
        COLUMNS("Nebeneinander"),
        MAIN_AND_STACK("Großes Fenster, übrige daneben"),
        GRID("Raster");

        private final String label;

        Arrangement(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** A side of a window or of a free area. */
    public enum Side { LEFT, RIGHT, ABOVE, BELOW }

    /** For a window that has no place yet and is about to get one. */
    private static final PanelBounds WHOLE = PanelBounds.share(0, 0, 1, 1);

    private final double width;
    private final double height;
    private final double gap;

    /** @param gap free pixels around every window; 0 lets neighbours touch */
    public WindowPlaces(double width, double height, double gap) {
        if (!(width > 0) || !(height > 0)) throw new IllegalArgumentException("Area size must be positive.");
        this.width = width;
        this.height = height;
        this.gap = Math.max(0, gap);
    }

    // ── One more window ────────────────────────────────────────

    /**
     * The place of a new window and the new places of those that made room for it.
     *
     * @param windows the open windows, the longest open first
     */
    public Map<String, PanelBounds> open(List<Window> windows, String id, PanelKind kind) {
        return open(windows, id, kind, null);
    }

    /** @param near the open window the new one was a part of: if one has to give up room, it is this one, as far as it can; null for none */
    Map<String, PanelBounds> open(List<Window> windows, String id, PanelKind kind, String near) {
        PanelSize need = PanelSize.of(kind);
        List<Stack> stacks = stacks(windows);
        Optional<PanelBounds> free = free(stacks, need);
        if (free.isPresent()) return Map.of(id, share(free.get()));
        List<Stack> own = stacks.stream().filter(stack -> stack.windows().stream().anyMatch(window -> window.id().equals(near))).toList();
        Optional<Cut> cut = (own.isEmpty() ? Optional.<Cut>empty() : cut(own, need)).or(() -> cut(stacks, need));
        if (cut.isPresent()) {
            Map<String, PanelBounds> places = new LinkedHashMap<>();
            cut.get().stack().windows().forEach(window -> places.put(window.id(), share(cut.get().rest())));
            places.put(id, share(cut.get().part()));
            return places;
        }
        return packed(windows, windows.size(), new Window(id, kind, WHOLE), any -> true).orElseGet(() -> Map.of(id, share(cover(stacks, own, need))));
    }

    /** The windows in the order one reads them: from top to bottom, in a row from left to right. */
    List<Window> reading(List<Window> windows) {
        return windows.stream().sorted(Comparator
                .comparingDouble((Window window) -> Math.round(window.place().in(width, height, gap).y() / 40))
                .thenComparingDouble(window -> window.place().in(width, height, gap).x())).toList();
    }

    /**
     * Windows of which only the last can be seen, treated as one: they stand on exactly the same place, or
     * the last lies on all of them.
     *
     * @param even whether all have the same place, so that they can move together
     */
    private record Stack(PanelBounds place, List<Window> windows, PanelSize need, boolean even) { }

    private List<Stack> stacks(List<Window> windows) {
        List<Stack> stacks = new ArrayList<>();
        for (Window window : windows) {
            PanelBounds place = window.place().in(width, height, gap);
            Stack stack = new Stack(place, List.of(window), PanelSize.of(window.kind()), true);
            int position = stacks.size();
            for (int i = stacks.size() - 1; i >= 0; i--) {
                Stack below = stacks.get(i);
                if (!place.near(below.place()) && !place.covers(below.place())) continue;
                List<Window> together = new ArrayList<>(below.windows());
                together.addAll(stack.windows());
                stack = new Stack(place, List.copyOf(together), stack.need().and(below.need()),
                        stack.even() && below.even() && place.near(below.place()));
                stacks.remove(i);
                position = i;
            }
            stacks.add(position, stack);
        }
        return stacks;
    }

    /** The best free area for a window with this need. */
    private Optional<PanelBounds> free(List<Stack> stacks, PanelSize need) {
        List<PanelBounds> areas = freeAreas(stacks.stream().map(Stack::place).toList(), need.leastWidth(), need.leastHeight());
        double most = areas.stream().mapToDouble(area -> useful(area, need)).max().orElse(0);
        // Where several are as good, the smallest: a small window leaves the large area to a large one.
        return areas.stream().filter(area -> useful(area, need) >= most * 0.98)
                .min(Comparator.comparingDouble((PanelBounds area) -> area.width() * area.height())
                        .thenComparingDouble(PanelBounds::y).thenComparingDouble(PanelBounds::x));
    }

    private static double useful(PanelBounds area, PanelSize need) {
        return Math.min(area.width(), need.mostWidth()) * Math.min(area.height(), need.mostHeight());
    }

    /** Every free rectangle of at least this size that cannot grow to the left, right, top or bottom. */
    private List<PanelBounds> freeAreas(Collection<PanelBounds> taken, double leastWidth, double leastHeight) {
        List<Double> lefts = new ArrayList<>(List.of(gap));
        List<Double> rights = new ArrayList<>(List.of(width - gap));
        for (PanelBounds place : taken) {
            lefts.add(place.right() + gap);
            rights.add(place.x() - gap);
        }
        List<PanelBounds> areas = new ArrayList<>();
        for (double left : lefts) {
            for (double right : rights) {
                if (left < gap || right > width - gap || right - left < Math.max(1, leastWidth) - 0.5) continue;
                List<PanelBounds> between = taken.stream()
                        .filter(place -> place.x() - gap < right - 0.5 && place.right() + gap > left + 0.5)
                        .sorted(Comparator.comparingDouble(PanelBounds::y)).toList();
                double top = gap;
                for (PanelBounds place : between) {
                    add(areas, left, top, right, place.y() - gap, leastHeight);
                    top = Math.max(top, place.bottom() + gap);
                }
                add(areas, left, top, right, height - gap, leastHeight);
            }
        }
        return areas;
    }

    private void add(List<PanelBounds> areas, double left, double top, double right, double bottom, double leastHeight) {
        if (bottom - top < Math.max(1, leastHeight) - 0.5) return;
        areas.add(at(left, top, right - left, bottom - top));
    }

    /**
     * An open place divided in two: what its windows keep and what the new window gets.
     *
     * @param spare whether the windows give only room they had nothing to show in
     */
    private record Cut(Stack stack, PanelBounds rest, PanelBounds part, double worth, boolean spare) { }

    /** Room nobody uses is taken first, as long as the new window gets at least this much of its good size there. */
    private static final double COMFORT_IN_SPARE_ROOM = 0.5;

    private Optional<Cut> cut(List<Stack> stacks, PanelSize need) {
        List<Cut> cuts = new ArrayList<>();
        for (Stack stack : stacks) {
            if (!stack.even()) continue;
            PanelBounds place = stack.place();
            double partWidth = part(place.width() - gap, need.leastWidth(), need.goodWidth(), need.mostWidth(),
                    stack.need().leastWidth(), stack.need().goodWidth(), stack.need().mostWidth());
            if (partWidth > 0) {
                double rest = place.width() - gap - partWidth;
                add(cuts, stacks, stack, need, at(place.x(), place.y(), rest, place.height()),
                        at(place.x() + rest + gap, place.y(), partWidth, place.height()), rest >= stack.need().mostWidth() - 0.5);
            }
            double partHeight = part(place.height() - gap, need.leastHeight(), need.goodHeight(), need.mostHeight(),
                    stack.need().leastHeight(), stack.need().goodHeight(), stack.need().mostHeight());
            if (partHeight > 0) {
                double rest = place.height() - gap - partHeight;
                add(cuts, stacks, stack, need, at(place.x(), place.y(), place.width(), rest),
                        at(place.x(), place.y() + rest + gap, place.width(), partHeight), rest >= stack.need().mostHeight() - 0.5);
            }
        }
        return cuts.stream().filter(cut -> cut.spare() && need.comfort(cut.part().width(), cut.part().height()) >= COMFORT_IN_SPARE_ROOM)
                .max(Comparator.comparingDouble(Cut::worth))
                .or(() -> cuts.stream().max(Comparator.comparingDouble(Cut::worth)));
    }

    /**
     * A new window at a side of an open one, which gives it half of its place. Where that is too small for two, all windows
     * move together into rows or columns in which the new one stands at this side of the open one.
     *
     * @param windows all open windows; this one may stand elsewhere at the moment, e.g. fill the area
     * @return the new places; empty when there is no room at this side
     */
    Optional<Map<String, PanelBounds>> beside(List<Window> windows, Window open, Side side, String id, PanelKind kind) {
        Optional<Map<String, PanelBounds>> divided = divided(open, side, id, kind);
        int place = reading(windows).stream().map(Window::id).toList().indexOf(open.id());
        if (divided.isPresent() || place < 0) return divided;
        boolean first = side == Side.LEFT || side == Side.ABOVE;
        int mine = first ? place : place + 1, its = first ? place + 1 : place;
        return packed(windows, mine, new Window(id, kind, WHOLE), places -> stands(places[mine], side, places[its]));
    }

    /** Whether a window has another one next to it, with at least half of the shorter of the two edges that face each other. */
    private static boolean stands(PanelBounds place, Side side, PanelBounds other) {
        double away = switch (side) {
            case LEFT -> other.x() - place.right();
            case RIGHT -> place.x() - other.right();
            case ABOVE -> other.y() - place.bottom();
            case BELOW -> place.y() - other.bottom();
        };
        double facing = side == Side.LEFT || side == Side.RIGHT
                ? (Math.min(place.bottom(), other.bottom()) - Math.max(place.y(), other.y())) / Math.min(place.height(), other.height())
                : (Math.min(place.right(), other.right()) - Math.max(place.x(), other.x())) / Math.min(place.width(), other.width());
        return away > -0.5 && facing >= 0.5;
    }

    /**
     * An open window and a new one divide its place: the new one gets the half at this side, or as much as leaves both of
     * them readable. Windows behind the open one stay where they are, the two cover them as it did alone.
     *
     * @return the places of both; empty when the open one is too small for two
     */
    private Optional<Map<String, PanelBounds>> divided(Window open, Side side, String id, PanelKind kind) {
        PanelSize need = PanelSize.of(kind), other = PanelSize.of(open.kind());
        PanelBounds place = open.place().in(width, height, gap);
        boolean across = side == Side.LEFT || side == Side.RIGHT, first = side == Side.LEFT || side == Side.ABOVE;
        double length = (across ? place.width() : place.height()) - gap;
        double least = across ? need.leastWidth() : need.leastHeight(), otherLeast = across ? other.leastWidth() : other.leastHeight();
        if (length < least + otherLeast) return Optional.empty();
        double part = Math.clamp(Math.round(length / 2), least, length - otherLeast), cut = first ? part : length - part;
        PanelBounds front = across ? at(place.x(), place.y(), cut, place.height()) : at(place.x(), place.y(), place.width(), cut);
        PanelBounds back = across ? at(place.x() + cut + gap, place.y(), length - cut, place.height())
                : at(place.x(), place.y() + cut + gap, place.width(), length - cut);
        PanelBounds mine = first ? front : back, rest = first ? back : front;
        if (!need.fits(mine.width(), mine.height()) || !other.fits(rest.width(), rest.height())) return Optional.empty();
        return Optional.of(Map.of(id, share(mine), open.id(), share(rest)));
    }

    /** How much of a length the new window gets, or 0 when one of the two would end up below its least. */
    private static double part(double length, double least, double good, double most, double otherLeast, double otherGood,
                               double otherMost) {
        if (length < least + otherLeast) return 0;
        // A window that cannot use more than so much gets its good size; two that can share by what they need.
        double wanted = Double.isFinite(most) ? good : length * good / (good + otherGood);
        // What the open window has nothing to show in goes to the new one in any case.
        return Math.max(length - otherMost, Math.max(least, Math.min(Math.min(wanted, most), length - otherLeast)));
    }

    private void add(List<Cut> cuts, List<Stack> stacks, Stack stack, PanelSize need, PanelBounds rest, PanelBounds part, boolean spare) {
        if (!need.fits(part.width(), part.height()) || !stack.need().fits(rest.width(), rest.height())) return;
        double worth = need.comfort(part.width(), part.height()) * stack.need().comfort(rest.width(), rest.height())
                * shape(need, part) * shape(stack.need(), rest);
        // Between equals the largest window gives, and a cut across a window that hangs over others is no good.
        worth *= 1 + 0.25 * stack.place().width() * stack.place().height() / (width * height);
        double covered = 0;
        for (Stack other : stacks) if (other != stack) covered += common(other.place(), part);
        worth *= Math.max(0.01, 1 - covered / (part.width() * part.height()));
        cuts.add(new Cut(stack, rest, part, worth, spare));
    }

    /** Slightly less than 1 the further a place is from the proportions the window likes. */
    private static double shape(PanelSize need, PanelBounds place) {
        double off = Math.abs(Math.log(place.width() / place.height()) - Math.log(need.goodWidth() / need.goodHeight()));
        return Math.exp(-0.18 * off);
    }

    private static double common(PanelBounds a, PanelBounds b) {
        return Math.max(0, Math.min(a.right(), b.right()) - Math.max(a.x(), b.x()))
                * Math.max(0, Math.min(a.bottom(), b.bottom()) - Math.max(a.y(), b.y()));
    }

    /**
     * No room left: the new window lies on others, but never on half of one. It takes the place with the
     * fewest windows on it that is large enough, else the places of a few neighbours together. Only where
     * windows placed by hand hang into each other is it simply as large as it has to be.
     *
     * @param own the windows it is to be seen beside; it lies on them only when there is no other place
     */
    private PanelBounds cover(List<Stack> stacks, List<Stack> own, PanelSize need) {
        double leastWidth = Math.min(need.leastWidth(), width - 2 * gap), leastHeight = Math.min(need.leastHeight(), height - 2 * gap);
        return on(stacks.stream().filter(stack -> !own.contains(stack)).toList(), need)
                .or(() -> together(stacks, own, leastWidth, leastHeight))
                .or(() -> on(own, need))
                .or(() -> together(stacks, List.of(), leastWidth, leastHeight))
                .orElseGet(() -> {
                    PanelBounds largest = stacks.stream().map(Stack::place)
                            .max(Comparator.comparingDouble(place -> place.width() * place.height())).orElseThrow();
                    double w = Math.max(leastWidth, Math.min(largest.width(), width - 2 * gap));
                    double h = Math.max(leastHeight, Math.min(largest.height(), height - 2 * gap));
                    return at(Math.clamp(largest.x(), gap, width - gap - w), Math.clamp(largest.y(), gap, height - gap - h), w, h);
                });
    }

    private static Optional<PanelBounds> on(List<Stack> stacks, PanelSize need) {
        return stacks.stream().filter(stack -> need.fits(stack.place().width(), stack.place().height()))
                .min(Comparator.comparingInt(stack -> stack.windows().size())).map(Stack::place);
    }

    /**
     * The smallest rectangle over as few windows as possible that is large enough and cuts through none.
     *
     * @param open these may not be covered either
     */
    private Optional<PanelBounds> together(List<Stack> stacks, List<Stack> open, double leastWidth, double leastHeight) {
        List<Double> lefts = new ArrayList<>(List.of(gap)), rights = new ArrayList<>(List.of(width - gap));
        List<Double> tops = new ArrayList<>(List.of(gap)), bottoms = new ArrayList<>(List.of(height - gap));
        for (Stack stack : stacks) {
            lefts.add(stack.place().x());
            rights.add(stack.place().right());
            tops.add(stack.place().y());
            bottoms.add(stack.place().bottom());
        }
        PanelBounds best = null;
        int fewest = Integer.MAX_VALUE;
        for (double left : lefts) for (double right : rights) {
            if (right - left < leastWidth - 0.5) continue;
            for (double top : tops) for (double bottom : bottoms) {
                if (bottom - top < leastHeight - 0.5) continue;
                PanelBounds place = at(left, top, right - left, bottom - top);
                int covered = covered(stacks, open, place);
                if (covered < 0 || covered > fewest || covered == fewest && best != null
                        && place.width() * place.height() >= best.width() * best.height()) continue;
                best = place;
                fewest = covered;
            }
        }
        return Optional.ofNullable(best);
    }

    /** How many windows lie completely under this place, or -1 when it would cut through one or cover one that is to stay open. */
    private static int covered(List<Stack> stacks, List<Stack> open, PanelBounds place) {
        int covered = 0;
        for (Stack stack : stacks) {
            if (place.covers(stack.place()) && !open.contains(stack)) covered += stack.windows().size();
            else if (place.overlaps(stack.place())) return -1;
        }
        return covered;
    }

    // ── One window less ────────────────────────────────────────

    /**
     * New places after a window is gone: the neighbours it stood beside take over its room when they can
     * do so without covering anything or leaving a corner free. Those that can use the room come first; a
     * small window that merely becomes larger than it needs is still better than a hole. Windows the user
     * placed by hand stay.
     *
     * @param windows the windows that are still open
     */
    public Map<String, PanelBounds> closed(List<Window> windows, PanelBounds gone) {
        PanelBounds hole = gone.in(width, height, gap);
        List<Stack> stacks = stacks(windows);
        List<PanelBounds> taken = stacks.stream().map(Stack::place).toList();
        // A second window on the same place, or one that hangs into it: nothing became free.
        if (taken.stream().anyMatch(place -> place.overlaps(hole))) return Map.of();
        List<PanelBounds> areas = freeAreas(taken, 0, 0).stream()
                .filter(free -> common(free, hole) >= hole.width() * hole.height() - 1).toList();
        Map<String, PanelBounds> useful = filled(stacks, areas, true);
        return useful.isEmpty() ? filled(stacks, areas, false) : useful;
    }

    /** @param useful whether a window may only grow as far as it has something to show */
    private Map<String, PanelBounds> filled(List<Stack> stacks, List<PanelBounds> areas, boolean useful) {
        Map<String, PanelBounds> best = Map.of();
        double gained = 0;
        for (PanelBounds free : areas) {
            for (Side side : Side.values()) {
                Map<String, PanelBounds> grown = grown(stacks, free, side, useful);
                double gain = grown.isEmpty() ? 0 : free.width() * free.height() / grown.size();
                if (gain <= gained) continue;
                best = grown;
                gained = gain;
            }
        }
        return best;
    }

    /** A window may grow by a strip that is too narrow for another one even when it has nothing to show in it. */
    private static final double STRIP = 160;

    /** The windows at one side of a free area, grown over it; empty when they do not close its edge exactly. */
    private Map<String, PanelBounds> grown(List<Stack> stacks, PanelBounds free, Side side, boolean useful) {
        boolean across = side == Side.ABOVE || side == Side.BELOW;
        double from = across ? free.x() : free.y(), to = across ? free.right() : free.bottom();
        double covered = 0;
        int count = 0;
        Map<String, PanelBounds> grown = new LinkedHashMap<>();
        for (Stack stack : stacks) {
            PanelBounds place = stack.place();
            double distance = switch (side) {
                case LEFT -> free.x() - place.right();
                case RIGHT -> place.x() - free.right();
                case ABOVE -> free.y() - place.bottom();
                case BELOW -> place.y() - free.bottom();
            };
            if (Math.abs(distance - gap) > 1.5) continue;
            double start = across ? place.x() : place.y(), end = across ? place.right() : place.bottom();
            if (end <= from + 1.5 || start >= to - 1.5) continue;
            if (start < from - 1.5 || end > to + 1.5) return Map.of();
            // Two edges that are a pixel apart become one, or the window would hang over its new neighbour.
            if (Math.abs(start - from) <= 1.5) start = from;
            if (Math.abs(end - to) <= 1.5) end = to;
            PanelBounds larger = switch (side) {
                case LEFT -> at(place.x(), start, free.right() - place.x(), end - start);
                case RIGHT -> at(free.x(), start, place.right() - free.x(), end - start);
                case ABOVE -> at(start, place.y(), end - start, free.bottom() - place.y());
                case BELOW -> at(start, free.y(), end - start, place.bottom() - free.y());
            };
            PanelSize need = stack.need();
            if (useful && (larger.width() > Math.max(need.mostWidth() + STRIP, place.width()) + 1.5
                    || larger.height() > Math.max(need.mostHeight() + STRIP, place.height()) + 1.5)) return Map.of();
            if (!stack.even()) return Map.of();
            for (Window window : stack.windows()) {
                if (!window.place().shared()) return Map.of();
                grown.put(window.id(), share(larger));
            }
            covered += end - start;
            count++;
        }
        return count > 0 && covered + (count - 1) * gap >= to - from - 1.5 * (count + 1) ? grown : Map.of();
    }

    // ── All windows at once ────────────────────────────────────

    /** @param windows the open windows in the order they are to stand in; the first is the main one */
    public Map<String, PanelBounds> arrange(Arrangement arrangement, List<Window> windows) {
        Map<String, PanelBounds> places = new LinkedHashMap<>();
        if (windows.isEmpty()) return places;
        double w = width - 2 * gap, h = height - 2 * gap;
        switch (arrangement) {
            case COLUMNS -> rows(places, windows, columnsThatFit(windows, w), gap, gap, w, h);
            case GRID -> packed(windows, any -> true).ifPresentOrElse(places::putAll,
                    () -> rows(places, windows, gridColumns(windows, w, h), gap, gap, w, h));
            case MAIN_AND_STACK -> {
                Window main = windows.get(0);
                List<Window> others = windows.subList(1, windows.size());
                if (others.isEmpty()) {
                    places.put(main.id(), share(at(gap, gap, w, h)));
                    break;
                }
                double least = others.stream().mapToDouble(window -> PanelSize.of(window.kind()).leastWidth()).max().orElse(0);
                double left = Math.max(w * 0.5, Math.min(w * 0.64, w - gap - least));
                places.put(main.id(), share(at(gap, gap, left, h)));
                double beside = w - left - gap;
                int columns = 1;
                while (h / Math.ceil((double) others.size() / columns) < 150 && beside / (columns + 1) >= 180) columns++;
                rows(places, others, columns, gap + left + gap, gap, beside, h);
            }
        }
        return places;
    }

    /** As many beside each other as stay readable; the rest starts another row. */
    private int columnsThatFit(List<Window> windows, double available) {
        double least = windows.stream().mapToDouble(window -> PanelSize.of(window.kind()).leastWidth()).average().orElse(300);
        return (int) Math.max(1, Math.min(windows.size(), Math.floor((available + gap) / (least + gap))));
    }

    /** The number of columns whose cells come closest to the proportions of a usual window. */
    private static int gridColumns(List<Window> windows, double w, double h) {
        int best = 1;
        double off = Double.MAX_VALUE;
        for (int columns = 1; columns <= windows.size(); columns++) {
            int rows = (int) Math.ceil((double) windows.size() / columns);
            double distance = Math.abs(Math.log((w / columns) / (h / rows)) - Math.log(1.5));
            // A last row that is nearly empty counts against a grid.
            distance += 0.12 * (columns * rows - windows.size());
            if (distance >= off) continue;
            off = distance;
            best = columns;
        }
        return best;
    }

    /** Windows in rows of the same height; a row that is not full spreads its windows over the whole width. */
    private void rows(Map<String, PanelBounds> places, List<Window> windows, int columns, double x, double y, double w, double h) {
        int rows = (int) Math.ceil((double) windows.size() / columns);
        double rowHeight = (h - (rows - 1) * gap) / rows;
        for (int row = 0; row < rows; row++) {
            List<Window> line = windows.subList(row * columns, Math.min(windows.size(), (row + 1) * columns));
            double cell = (w - (line.size() - 1) * gap) / line.size();
            for (int column = 0; column < line.size(); column++) {
                places.put(line.get(column).id(), share(at(x + column * (cell + gap), y + row * (rowHeight + gap), cell, rowHeight)));
            }
        }
    }

    /** Beyond this many windows the search for the best rows takes longer than it is worth. */
    private static final int MOST_PACKED = 14;

    /**
     * The open windows and a new one, see {@link #packed(List, Predicate)}. Those the user placed by hand stay: then none moves.
     *
     * @param at the place of the new one among the others, in the order one reads them
     */
    private Optional<Map<String, PanelBounds>> packed(List<Window> open, int at, Window more, Predicate<PanelBounds[]> wanted) {
        if (!open.stream().allMatch(window -> window.place().shared())) return Optional.empty();
        List<Window> all = new ArrayList<>(reading(open));
        all.add(at, more);
        return packed(all, wanted);
    }

    /**
     * All windows in full rows, or all in full columns, whichever shows them better: each as wide and as
     * high as it needs, keeping their order. Empty when they cannot all be readable.
     *
     * @param wanted which ways to place them come into question, in the same order
     */
    private Optional<Map<String, PanelBounds>> packed(List<Window> windows, Predicate<PanelBounds[]> wanted) {
        int count = windows.size();
        if (count == 0 || count > MOST_PACKED) return Optional.empty();
        PanelSize[] needs = windows.stream().map(window -> PanelSize.of(window.kind())).toArray(PanelSize[]::new);
        PanelBounds[] best = null;
        double worth = 0;
        for (boolean rows : new boolean[]{true, false}) {
            // Every way to break the list into lines: a set bit ends a line behind that window.
            for (int breaks = 0; breaks < 1 << (count - 1); breaks++) {
                PanelBounds[] places = lines(needs, breaks, rows);
                if (places == null || !wanted.test(places)) continue;
                double value = 1;
                for (int i = 0; i < count; i++) {
                    value *= needs[i].comfort(places[i].width(), places[i].height()) * shape(needs[i], places[i]);
                }
                if (value <= worth) continue;
                worth = value;
                best = places;
            }
        }
        if (best == null) return Optional.empty();
        Map<String, PanelBounds> places = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) places.put(windows.get(i).id(), share(best[i]));
        return Optional.of(places);
    }

    /** The windows in lines broken where a bit is set; null when a window would be cut. */
    private PanelBounds[] lines(PanelSize[] needs, int breaks, boolean rows) {
        int count = needs.length, lines = Integer.bitCount(breaks) + 1;
        double[] least = new double[lines], good = new double[lines];
        int line = 0;
        for (int i = 0; i < count; i++) {
            least[line] = Math.max(least[line], rows ? needs[i].leastHeight() : needs[i].leastWidth());
            good[line] = Math.max(good[line], rows ? needs[i].goodHeight() : needs[i].goodWidth());
            if ((breaks >> i & 1) == 1) line++;
        }
        double[] deep = divide(least, good, null, (rows ? height : width) - 2 * gap);
        if (deep == null) return null;
        PanelBounds[] places = new PanelBounds[count];
        double across = gap;
        line = 0;
        for (int from = 0; from < count; line++) {
            int to = from;
            while (to < count - 1 && (breaks >> to & 1) == 0) to++;
            int size = to - from + 1;
            double[] lineLeast = new double[size], lineGood = new double[size], lineMost = new double[size];
            for (int i = 0; i < size; i++) {
                PanelSize need = needs[from + i];
                lineLeast[i] = rows ? need.leastWidth() : need.leastHeight();
                lineGood[i] = rows ? need.goodWidth() : need.goodHeight();
                lineMost[i] = rows ? need.mostWidth() : need.mostHeight();
            }
            double[] shares = divide(lineLeast, lineGood, lineMost, (rows ? width : height) - 2 * gap);
            if (shares == null) return null;
            double along = gap;
            for (int i = 0; i < size; i++) {
                places[from + i] = rows ? at(along, across, shares[i], deep[line]) : at(across, along, deep[line], shares[i]);
                along += shares[i] + gap;
            }
            across += deep[line] + gap;
            from = to + 1;
        }
        return places;
    }

    /**
     * A length divided among neighbours: first what each needs at least, then up to its good size, and the
     * rest to those that can use it. Null when it is too short.
     */
    private double[] divide(double[] least, double[] good, double[] most, double length) {
        double available = length - (least.length - 1) * gap, sumLeast = 0, sumGood = 0, sumOpen = 0;
        for (int i = 0; i < least.length; i++) {
            sumLeast += least[i];
            sumGood += good[i];
            if (most == null || !Double.isFinite(most[i])) sumOpen += good[i];
        }
        if (sumLeast > available + 0.5) return null;
        double[] parts = new double[least.length];
        double step = Math.min(1, sumGood > sumLeast ? (available - sumLeast) / (sumGood - sumLeast) : 1);
        double rest = Math.max(0, available - sumGood);
        for (int i = 0; i < parts.length; i++) {
            parts[i] = least[i] + step * (good[i] - least[i]);
            boolean open = most == null || !Double.isFinite(most[i]);
            if (sumOpen > 0) parts[i] += open ? rest * good[i] / sumOpen : 0;
            else parts[i] += rest * good[i] / sumGood;
        }
        return parts;
    }

    // ── Pixels and shares ──────────────────────────────────────

    /** Every edge on a whole pixel, so that a window cut later still meets its neighbour exactly. */
    private PanelBounds at(double x, double y, double w, double h) {
        double left = Math.round(x), top = Math.round(y);
        return new PanelBounds(left, top, Math.max(1, edge(x + w, width - gap) - left), Math.max(1, edge(y + h, height - gap) - top),
                width, height);
    }

    /** The end of the area is its end, also on a scaled screen where that is no whole pixel. */
    private static double edge(double value, double end) {
        return value > end - 0.75 ? end : Math.round(value);
    }

    /** The opposite of {@link PanelBounds#in(double, double, double)}. */
    private PanelBounds share(PanelBounds place) {
        double w = width - gap, h = height - gap;
        double left = clean(exact(place.x() - gap) / w), top = clean(exact(place.y() - gap) / h);
        return PanelBounds.share(left, top, clean(exact(place.right()) / w) - left, clean(exact(place.bottom()) / h) - top);
    }

    /** The edge two neighbours share comes from two different sums; without their last digits it is one number. */
    private static double exact(double edge) {
        return Math.round(edge * 1000) / 1000.0;
    }

    /** A share that means the edge is the edge, whatever a division left of it. */
    private static double clean(double share) {
        double rounded = Math.round(share * 1e6) / 1e6;
        return Math.max(0, Math.min(1, rounded));
    }
}
