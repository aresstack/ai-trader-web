package com.aresstack.aitrader.application.journal;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalNote;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import com.aresstack.aitrader.domain.journal.JournalTrades;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * The trading journal. It writes itself: practice accounts and the real depot hand in what was bought and sold, a file of
 * the bank fills in what lies before. The user only adds two sentences. Every account is a book of its own.
 *
 * <p>May be used from any thread; listeners hear of a change on the thread that made it.
 */
public final class Journal {
    /** One book with its trades. */
    public record Page(JournalBook book, JournalTrades trades) {
        /** The finished trades with a known result, the latest first. */
        public List<JournalTrade> counted() {
            return trades.trades().stream().filter(JournalTrade::counted).toList();
        }
    }

    private final JournalStore store;
    private final CurrencyRates rates;
    private final Supplier<List<JournalExecution>> imported;
    private final Executor worker;
    private final Map<String, JournalStore.Kept> books = new LinkedHashMap<>();
    private final Map<String, JournalNote> notes = new LinkedHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean waiting = new AtomicBoolean();
    private volatile List<Page> pages = List.of();
    private volatile boolean ready;

    /**
     * @param imported trades from files of the bank; asked on the worker each time the journal is put together
     * @param worker   runs one task after another or several at once, the journal copes with both
     */
    public Journal(JournalStore store, CurrencyRates rates, Supplier<List<JournalExecution>> imported, Executor worker) {
        this.store = store;
        this.rates = rates;
        this.imported = imported;
        this.worker = worker;
        rates.onChange(this::refresh);
        worker.execute(() -> {
            JournalStore.Content content = store.load();
            synchronized (this) {
                // What was handed in or written before the file was read is newer.
                content.books().forEach(kept -> books.merge(kept.book().id(), new JournalStore.Kept(kept.book().asPast(), kept.executions()),
                        (now, before) -> now.book().practice() ? now : union(now.book(), before, now)));
                content.notes().forEach(notes::putIfAbsent);
                ready = true;
            }
            compose();
        });
    }

    /** All books: those in use first, practice after real. */
    public List<Page> pages() {
        return pages;
    }

    public Optional<Page> page(String bookId) {
        return pages.stream().filter(page -> page.book().id().equals(bookId)).findFirst();
    }

    public Optional<JournalTrade> trade(String id) {
        return pages.stream().flatMap(page -> page.trades().trades().stream()).filter(trade -> trade.id().equals(id)).findFirst();
    }

    /** Whether the stored journal has been read; before that an empty one says nothing. */
    public boolean ready() {
        return ready;
    }

    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Everything that ever happened in an account; replaces what was known of it. */
    public void complete(JournalBook book, List<JournalExecution> executions) {
        hand(new JournalStore.Kept(book, executions));
    }

    /** What an account reports at the moment, possibly only its latest orders; earlier ones stay known. */
    public void latest(JournalBook book, List<JournalExecution> executions) {
        JournalStore.Kept now = new JournalStore.Kept(book, executions);
        synchronized (this) {
            JournalStore.Kept before = books.get(book.id());
            if (before != null) now = union(book, before, now);
        }
        hand(now);
    }

    /** The practice accounts that still exist; the trades of the others stay to look back at. */
    public void practising(List<String> bookIds) {
        synchronized (this) {
            books.replaceAll((id, kept) -> kept.book().practice() && !kept.book().past() && !bookIds.contains(id)
                    ? new JournalStore.Kept(kept.book().asPast(), kept.executions()) : kept);
        }
        refresh();
    }

    private static JournalStore.Kept union(JournalBook book, JournalStore.Kept before, JournalStore.Kept now) {
        Map<String, JournalExecution> all = new LinkedHashMap<>();
        before.executions().forEach(execution -> all.put(execution.id(), execution));
        now.executions().forEach(execution -> all.put(execution.id(), execution));
        return new JournalStore.Kept(book, List.copyOf(all.values()));
    }

    private void hand(JournalStore.Kept kept) {
        synchronized (this) {
            if (kept.equals(books.put(kept.book().id(), kept))) return;
        }
        save();
        refresh();
    }

    /** Change what is written about a trade. */
    public void note(String tradeId, UnaryOperator<JournalNote> change) {
        synchronized (this) {
            JournalNote before = trade(tradeId).map(JournalTrade::note).orElseGet(() -> notes.getOrDefault(tradeId, JournalNote.EMPTY));
            JournalNote after = change.apply(before);
            if (after.equals(before)) return;
            notes.put(tradeId, after);
            // At once, so whoever reads next sees the sentence; the file follows.
            pages = pages.stream().map(page -> new Page(page.book(), new JournalTrades(page.trades().trades().stream()
                    .map(trade -> trade.id().equals(tradeId) ? trade.with(after) : trade).toList(), page.trades().unmatched()))).toList();
        }
        save();
        listeners.forEach(Runnable::run);
    }

    /** Put the journal together again, soon and in the background. */
    public void refresh() {
        if (waiting.compareAndSet(false, true)) worker.execute(this::compose);
    }

    private void compose() {
        waiting.set(false);
        if (!ready) return;
        List<JournalExecution> fromFiles = valued(imported.get());
        List<Page> composed;
        boolean planned = false;
        synchronized (this) {
            List<JournalStore.Kept> practice = books.values().stream().filter(kept -> kept.book().practice()).toList();
            List<JournalStore.Kept> real = RealBooks.with(books.values().stream().filter(kept -> !kept.book().practice()).toList(), fromFiles);
            List<Page> all = new ArrayList<>();
            for (JournalStore.Kept kept : join(real, practice)) {
                if (kept.executions().isEmpty() && kept.book().past()) continue;
                JournalTrades trades = JournalTrades.of(valued(kept.executions()));
                List<JournalTrade> noted = new ArrayList<>();
                for (JournalTrade trade : trades.trades()) {
                    JournalNote note = notes.get(trade.id());
                    // The first plan counts: a stop that is moved later must not look as if it had always been there.
                    if (note == null && trade.note().stop() != null || note != null && note.stop() == null && note.target() == null && trade.note().stop() != null) {
                        note = (note == null ? JournalNote.EMPTY : note).planned(trade.note().stop(), trade.note().target());
                        notes.put(trade.id(), note);
                        planned = true;
                    }
                    noted.add(note == null ? trade : trade.with(note));
                }
                all.add(new Page(kept.book(), new JournalTrades(noted, trades.unmatched())));
            }
            composed = List.copyOf(all);
            pages = composed;
        }
        if (planned) save();
        listeners.forEach(Runnable::run);
    }

    private static List<JournalStore.Kept> join(List<JournalStore.Kept> real, List<JournalStore.Kept> practice) {
        List<JournalStore.Kept> all = new ArrayList<>(real);
        practice.stream().filter(kept -> !kept.book().past()).forEach(all::add);
        practice.stream().filter(kept -> kept.book().past()).forEach(all::add);
        return all;
    }

    /** Fills in the value in euros where only the price in another currency is known, at the rate of that day. */
    private List<JournalExecution> valued(List<JournalExecution> executions) {
        return executions.stream().map(execution -> {
            if (execution.euros() != null || execution.price() == null) return execution;
            BigDecimal value = execution.price().multiply(execution.quantity());
            LocalDate day = LocalDate.ofInstant(execution.time(), JournalTrades.ZONE);
            BigDecimal euros = execution.currency().equals("EUR") ? value
                    : rates.convertOn(new Money(value, execution.currency()), "EUR", day).map(Money::amount).orElse(null);
            return new JournalExecution(execution.id(), execution.book(), execution.instrument(), execution.product(), execution.kind(), execution.time(),
                    execution.timeKnown(), execution.quantity(), execution.price(), execution.currency(), euros, execution.fee(), execution.origin(),
                    execution.stop(), execution.target());
        }).toList();
    }

    private void save() {
        worker.execute(() -> {
            // Never write over a journal that has not been read yet.
            if (!ready) return;
            synchronized (store) {
                JournalStore.Content content;
                synchronized (this) {
                    content = new JournalStore.Content(List.copyOf(books.values()), notes);
                }
                store.save(content);
            }
        });
    }
}
