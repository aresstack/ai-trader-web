package com.aresstack.aitrader.application.school;

/** Where the school keeps what it remembers about its user. */
public interface SchoolMemory {
    /** What was kept last; {@link SchoolProgress#NONE} for a new user or when nothing can be read. */
    SchoolProgress read();

    void write(SchoolProgress progress);

    /** Remembers as long as the program runs. */
    static SchoolMemory passing() {
        return new SchoolMemory() {
            private volatile SchoolProgress kept = SchoolProgress.NONE;

            @Override public SchoolProgress read() {
                return kept;
            }

            @Override public void write(SchoolProgress progress) {
                kept = progress;
            }
        };
    }
}
