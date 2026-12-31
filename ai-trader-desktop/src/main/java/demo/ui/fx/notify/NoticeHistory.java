package demo.ui.fx.notify;

import com.aresstack.aitrader.adapter.local.SecurityJson;
import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What the program told the user, also in earlier runs, and what of it was not read yet. Thread-safe; the file is
 * read and written on the worker, never on the thread that asks.
 *
 * <p>Where a click leads is not written down. A notice of an earlier run gets it back from whoever told it
 * ({@code opener}), so it may have none.</p>
 */
public final class NoticeHistory {
    /** @param read the user has looked at it, so the bell says nothing about it any more */
    public record Entry(Notice notice, boolean read) {
    }

    private static final System.Logger LOG = System.getLogger(NoticeHistory.class.getName());

    private final VersionedJsonFile file;
    private final Executor worker;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean writing = new AtomicBoolean();
    private volatile Function<Notice, Runnable> opener = notice -> null;
    private List<Entry> entries = List.of();
    /** What was read before the file was; ids of notices. */
    private final Set<String> readEarly = new HashSet<>();
    private boolean loaded;

    /** @param file where the notices are kept; null keeps them only until the program ends */
    public NoticeHistory(Path file, Executor worker) {
        this.file = file == null ? null : new VersionedJsonFile(file, 1, "1.0.0", null);
        this.worker = worker;
        if (file == null) loaded = true;
        else worker.execute(this::load);
    }

    /** Says where a click on a notice of an earlier run leads; the answer may be null. Asked when it is shown. */
    public void openWith(Function<Notice, Runnable> opener) {
        this.opener = opener;
    }

    /** Where a click on this notice leads, or null. */
    public Runnable open(Notice notice) {
        return notice.open() != null ? notice.open() : opener.apply(notice);
    }

    /** Every notice kept, the newest first. */
    public synchronized List<Entry> entries() {
        return entries;
    }

    /** So many were not read yet. */
    public synchronized int unread() {
        return (int) entries.stream().filter(entry -> !entry.read()).count();
    }

    /** Puts a notice on top; it takes the place of an earlier one about the same matter. */
    public void add(Notice notice, boolean read) {
        change(all -> {
            all.removeIf(entry -> replaces(notice, entry));
            int at = 0;
            while (at < all.size() && all.get(at).notice().time().isAfter(notice.time())) at++;
            all.add(at, new Entry(notice, read));
            while (all.size() > Notifications.KEPT) all.removeLast();
            return true;
        });
    }

    /**
     * Of the same id is the same matter, and only the newest word on it counts. An alarm that goes off again after the user
     * has seen it is something else: it stays to be looked up that it went off before as well.
     */
    private static boolean replaces(Notice later, Entry earlier) {
        Notice before = earlier.notice();
        return before.id().equals(later.id()) && !(earlier.read() && before.kind() == Notice.Kind.ALARM && before.time().isBefore(later.time()));
    }

    /** More is known about a notice; it stays in its place, and read when it was read. */
    public void amend(Notice notice) {
        change(all -> {
            for (int at = 0; at < all.size(); at++) {
                Entry entry = all.get(at);
                if (!entry.notice().id().equals(notice.id())) continue;
                all.set(at, new Entry(notice, entry.read()));
                return true;
            }
            return false;
        });
    }

    public void read(String id) {
        synchronized (this) {
            if (!loaded) readEarly.add(id);
        }
        mark(entry -> entry.notice().id().equals(id));
    }

    public void readAll() {
        mark(entry -> true);
    }

    public void clear() {
        change(all -> {
            boolean any = !all.isEmpty();
            all.clear();
            return any;
        });
    }

    /** Told after every change, on whatever thread changed it. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void mark(Predicate<Entry> which) {
        change(all -> {
            boolean any = false;
            for (int at = 0; at < all.size(); at++) {
                Entry entry = all.get(at);
                if (entry.read() || !which.test(entry)) continue;
                all.set(at, new Entry(entry.notice(), true));
                any = true;
            }
            return any;
        });
    }

    private void change(Predicate<List<Entry>> change) {
        synchronized (this) {
            List<Entry> next = new ArrayList<>(entries);
            if (!change.test(next)) return;
            entries = List.copyOf(next);
        }
        listeners.forEach(Runnable::run);
        save();
    }

    private void load() {
        List<Entry> stored = new ArrayList<>();
        for (JsonNode node : file.read().map(data -> data.path("notices")).orElseGet(() -> VersionedJsonFile.mapper().createArrayNode())) {
            Entry entry = read(node);
            if (entry != null) stored.add(entry);
        }
        boolean more;
        synchronized (this) {
            loaded = true;
            // What was told while the file was being read is newer and stays on top.
            List<Entry> all = new ArrayList<>(entries);
            more = !all.isEmpty() || !readEarly.isEmpty();
            for (Entry found : stored) {
                Entry entry = readEarly.contains(found.notice().id()) ? new Entry(found.notice(), true) : found;
                if (entries.stream().noneMatch(known -> replaces(known.notice(), entry))) all.add(entry);
            }
            readEarly.clear();
            all.sort(Comparator.comparing((Entry entry) -> entry.notice().time()).reversed());
            entries = List.copyOf(all.size() > Notifications.KEPT ? all.subList(0, Notifications.KEPT) : all);
        }
        listeners.forEach(Runnable::run);
        if (more) save();
    }

    /** Writes the newest state once, however many changes came while the last one was being written. */
    private void save() {
        synchronized (this) {
            if (file == null || !loaded) return;
        }
        if (!writing.compareAndSet(false, true)) return;
        worker.execute(this::write);
    }

    /** One after the other, and each with what counts by then, so that no earlier state is written last. */
    private void write() {
        synchronized (file) {
            writing.set(false);
            ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
            ArrayNode nodes = data.putArray("notices");
            for (Entry entry : entries()) nodes.add(write(entry));
            try {
                file.write(data);
            } catch (RuntimeException unwritten) {
                LOG.log(System.Logger.Level.WARNING, "Verlauf der Meldungen nicht gespeichert", unwritten);
            }
        }
    }

    private static ObjectNode write(Entry entry) {
        Notice notice = entry.notice();
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode().put("id", notice.id()).put("kind", notice.kind().name())
                .put("time", notice.time().toString()).put("title", notice.title()).put("text", notice.text()).put("read", entry.read());
        if (notice.instrument() != null) node.set("instrument", SecurityJson.write(notice.instrument()));
        return node;
    }

    /** @return null when it cannot be read */
    private static Entry read(JsonNode node) {
        try {
            return new Entry(new Notice(node.path("id").asText(), Notice.Kind.valueOf(node.path("kind").asText()), node.path("title").asText(),
                    node.path("text").asText(""), SecurityJson.instrument(node.get("instrument")), Instant.parse(node.path("time").asText()), null),
                    node.path("read").asBoolean());
        } catch (DateTimeException | IllegalArgumentException damaged) {
            return null;
        }
    }
}
