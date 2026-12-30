package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.practice.PracticeSettings;

import java.util.List;

/** Keeps the practice accounts between two starts of the program. */
public interface PracticeStore {
    /** Every stored account, by number. An account that cannot be read is left out and stays on disk. */
    List<PracticeAccount> load();

    /** A number no account has or had, unreadable and archived ones included. */
    int nextNumber();

    void save(PracticeAccount account);

    /** Put the account's present state aside before it is started over or deleted; it is never thrown away. */
    void archive(PracticeAccount account);

    /** Take an account out of {@link #load()}; archive it first. */
    void remove(PracticeAccount account);

    PracticeSettings settings();

    void save(PracticeSettings settings);

    /** A store that forgets everything at the end, for tests and for a folder that cannot be written. */
    static PracticeStore inMemory() {
        return new PracticeStore() {
            private final java.util.Map<String, PracticeAccount> accounts = new java.util.TreeMap<>();
            private int numbers;
            private PracticeSettings settings = PracticeSettings.USUAL;

            @Override public synchronized List<PracticeAccount> load() { return List.copyOf(accounts.values()); }
            @Override public synchronized int nextNumber() { return numbers + 1; }
            @Override public synchronized void save(PracticeAccount account) {
                accounts.put(account.id(), account);
                numbers = Math.max(numbers, com.aresstack.aitrader.domain.practice.PracticeAccounts.numberOf(account.accountId()));
            }
            @Override public void archive(PracticeAccount account) { }
            @Override public synchronized void remove(PracticeAccount account) { accounts.remove(account.id()); }
            @Override public synchronized PracticeSettings settings() { return settings; }
            @Override public synchronized void save(PracticeSettings value) { settings = value; }
        };
    }
}
