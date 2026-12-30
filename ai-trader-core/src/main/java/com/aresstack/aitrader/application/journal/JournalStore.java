package com.aresstack.aitrader.application.journal;

import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalNote;

import java.util.List;
import java.util.Map;

/** Keeps the journal on the user's machine. */
public interface JournalStore {
    /** The executions of one account as they were last seen. */
    record Kept(JournalBook book, List<JournalExecution> executions) {
        public Kept {
            executions = List.copyOf(executions);
        }
    }

    /** @param notes by the id of the trade */
    record Content(List<Kept> books, Map<String, JournalNote> notes) {
        public static final Content EMPTY = new Content(List.of(), Map.of());

        public Content {
            books = List.copyOf(books);
            notes = Map.copyOf(notes);
        }
    }

    Content load();

    void save(Content content);

    static JournalStore inMemory() {
        return new JournalStore() {
            private volatile Content content = Content.EMPTY;

            @Override public Content load() {
                return content;
            }

            @Override public void save(Content changed) {
                content = changed;
            }
        };
    }
}
