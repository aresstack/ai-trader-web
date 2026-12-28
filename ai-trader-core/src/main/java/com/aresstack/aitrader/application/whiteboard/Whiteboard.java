package com.aresstack.aitrader.application.whiteboard;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The whiteboard: one sheet the advisors and the user draw on together. It is a list of SVG elements in drawing
 * order, kept as an SVG file, so it can be handed to a model as it is and read back from one.
 *
 * <p>An advisor adds elements and changes or removes its own; what the user drew stays out of its reach. The
 * user may change everything, and every change, an advisor's included, can be undone.</p>
 *
 * <p>Safe to call from any thread; listeners are called on the thread that made the change.</p>
 */
public final class Whiteboard {
    /** The sheet in its own units, 16:9 like a slide. */
    public static final double WIDTH = 1600, HEIGHT = 900;
    private static final int UNDO_STEPS = 100;

    private final Path file;
    private List<BoardElement> elements = List.of();
    private final Deque<List<BoardElement>> undo = new ArrayDeque<>();
    private final Deque<List<BoardElement>> redo = new ArrayDeque<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private int drawing;
    private int counter;

    /** A board that lives only as long as the program, e.g. in tests. */
    public Whiteboard() {
        this(null);
    }

    /** A board kept in the given SVG file; what the file holds is read once, now. */
    public Whiteboard(Path file) {
        this.file = file;
        if (file != null && Files.isRegularFile(file)) {
            try {
                elements = List.copyOf(named(SvgReader.read(Files.readString(file, StandardCharsets.UTF_8),
                        BoardElement.Author.USER, true).elements(), List.of(), null));
            } catch (IOException | RuntimeException unreadable) {
                // A broken file is an empty board; the next change writes a good one.
                elements = List.of();
            }
        }
    }

    public synchronized List<BoardElement> elements() {
        return elements;
    }

    public synchronized java.util.Optional<BoardElement> element(String id) {
        return elements.stream().filter(element -> element.id().equals(id)).findFirst();
    }

    /** The board as one SVG document; with {@code authors} every element says who drew it. */
    public synchronized String svg(boolean authors) {
        return SvgWriter.write(elements, WIDTH, HEIGHT, authors);
    }

    /**
     * Puts elements on the board, on top of what is there. An element that carries the id of one the same author
     * drew takes its place, where it lies; an id that belongs to the other author, or none, gets a new one.
     *
     * @return the elements as they now are on the board, with their ids
     */
    public List<BoardElement> draw(List<BoardElement> incoming, BoardElement.Author author) {
        List<BoardElement> placed;
        synchronized (this) {
            if (incoming.isEmpty()) return List.of();
            List<BoardElement> next = new ArrayList<>(elements);
            placed = named(incoming.stream().map(element -> element.by(author)).toList(), next, author);
            for (BoardElement element : placed) {
                int at = indexOf(next, element.id());
                if (at >= 0) next.set(at, element);
                else next.add(element);
            }
            commit(next);
        }
        changed();
        return placed;
    }

    /** Changes one element in place, e.g. after the user moved it. Nothing happens when it is gone. */
    public void replace(BoardElement element) {
        synchronized (this) {
            int at = indexOf(elements, element.id());
            if (at < 0 || elements.get(at).equals(element)) return;
            List<BoardElement> next = new ArrayList<>(elements);
            next.set(at, element);
            commit(next);
        }
        changed();
    }

    /**
     * Removes elements by id. An advisor removes only its own.
     *
     * @return how many went
     */
    public int erase(Collection<String> ids, BoardElement.Author by) {
        int gone;
        synchronized (this) {
            Set<String> wanted = new HashSet<>(ids);
            List<BoardElement> next = elements.stream().filter(element -> !(wanted.contains(element.id())
                    && (by == BoardElement.Author.USER || element.author() == by))).toList();
            gone = elements.size() - next.size();
            if (gone == 0) return 0;
            commit(next);
        }
        changed();
        return gone;
    }

    /** Wipes the board: everything for the user, its own drawing for an advisor. */
    public int clear(BoardElement.Author by) {
        int gone;
        synchronized (this) {
            List<BoardElement> next = by == BoardElement.Author.USER ? List.of()
                    : elements.stream().filter(element -> element.author() != by).toList();
            gone = elements.size() - next.size();
            if (gone == 0) return 0;
            commit(next);
        }
        changed();
        return gone;
    }

    public synchronized boolean canUndo() {
        return !undo.isEmpty();
    }

    public synchronized boolean canRedo() {
        return !redo.isEmpty();
    }

    public void undo() {
        synchronized (this) {
            if (undo.isEmpty()) return;
            redo.push(elements);
            elements = undo.pop();
            save();
        }
        changed();
    }

    public void redo() {
        synchronized (this) {
            if (redo.isEmpty()) return;
            undo.push(elements);
            elements = redo.pop();
            save();
        }
        changed();
    }

    /**
     * Says that an advisor is at work on a drawing, which may take a while; the window shows it. Every call with
     * true needs one with false.
     */
    public void drawing(boolean begun) {
        synchronized (this) {
            drawing = Math.max(0, drawing + (begun ? 1 : -1));
        }
        changed();
    }

    public synchronized boolean drawing() {
        return drawing > 0;
    }

    /** Calls back after every change; the returned handle ends that. */
    public Runnable listen(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void commit(List<BoardElement> next) {
        undo.push(elements);
        while (undo.size() > UNDO_STEPS) undo.removeLast();
        redo.clear();
        elements = List.copyOf(next);
        save();
    }

    private void changed() {
        for (Runnable listener : listeners) listener.run();
    }

    /**
     * Gives every element an id that is unique on the board. An id is kept when it is free, or when it names an
     * element of the same author, which the new one then replaces.
     */
    private List<BoardElement> named(List<BoardElement> incoming, List<BoardElement> present, BoardElement.Author replacing) {
        Set<String> taken = new HashSet<>();
        Set<String> replaceable = new HashSet<>();
        for (BoardElement element : present) {
            taken.add(element.id());
            if (element.author() == replacing) replaceable.add(element.id());
        }
        List<BoardElement> result = new ArrayList<>();
        Set<String> given = new HashSet<>();
        for (BoardElement element : incoming) {
            String id = element.id();
            boolean free = !id.isEmpty() && !given.contains(id) && (!taken.contains(id) || replaceable.contains(id));
            if (!free) {
                String prefix = element.author() == BoardElement.Author.USER ? "u" : "b";
                do {
                    id = prefix + (++counter);
                } while (taken.contains(id) || given.contains(id));
            }
            given.add(id);
            result.add(id.equals(element.id()) ? element : element.withId(id));
        }
        return result;
    }

    private static int indexOf(List<BoardElement> list, String id) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(id)) return i;
        }
        return -1;
    }

    /** Written at once and whole: the file is small, and nothing is left to write when the program closes. */
    private void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path draft = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(draft, SvgWriter.write(elements, WIDTH, HEIGHT, true), StandardCharsets.UTF_8);
            Files.move(draft, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            // The board on screen stays right; only the copy on disk is behind until the next change.
        }
    }
}
