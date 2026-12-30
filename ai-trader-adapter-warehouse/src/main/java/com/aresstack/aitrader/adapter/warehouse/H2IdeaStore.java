package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.ideas.IdeaStore;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.CRC32;

/**
 * The idea book in an H2 database file of its own: every idea ever written down, what became of it, and a few
 * named values such as the last board.
 *
 * <p>What is asked for in a query stands in columns, the rest of an idea in one JSON document. The database itself
 * makes sure that the same idea is never open twice: {@code open_key} is unique and empties when the idea ends.
 * An idea is written once and never changed, only its outcome and whether it is hidden.
 *
 * <p>One connection, used by one thread at a time; the ideas are read once and then answered from memory.
 */
public final class H2IdeaStore implements IdeaStore, LiveFiles.LiveFile, AutoCloseable {
    /** The database's file in the folder it was opened in. */
    public static final String FILE = "ideas.mv.db";
    private static final int SCHEMA = 1;
    private static final int UNIQUE_VIOLATION = 23505;
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule()).registerModule(new Jdk8Module())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            // A record says a lot about itself in methods; only what it is made of is stored.
            .setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
            .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
            .setVisibility(PropertyAccessor.CREATOR, JsonAutoDetect.Visibility.ANY)
            .setDefaultPropertyInclusion(JsonInclude.Include.NON_ABSENT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL);

    private final Connection connection;
    private List<IdeaEntry> entries;
    /** The program ends while ideas are being worked out: what they still want to write comes too late, and the next run finds it again. */
    private boolean closed;

    private H2IdeaStore(Connection connection) {
        this.connection = connection;
    }

    /**
     * Opens the book in the given folder and creates it when it is not there yet.
     *
     * @throws IllegalStateException with a message for the user when the file cannot be opened, e.g. because
     *                               another running instance holds it
     */
    public static H2IdeaStore open(Path folder) {
        try {
            Files.createDirectories(folder);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return connect("jdbc:h2:file:" + folder.toAbsolutePath().resolve(FILE.replace(".mv.db", "")).toString().replace('\\', '/') + ";CACHE_SIZE=4096");
    }

    /** A book that lives in memory under the given name, for tests. */
    public static H2IdeaStore inMemory(String name) {
        return connect("jdbc:h2:mem:" + name);
    }

    private static H2IdeaStore connect(String url) {
        try {
            H2IdeaStore store = new H2IdeaStore(DriverManager.getConnection(url, "sa", ""));
            store.createSchema();
            return store;
        } catch (SQLException failure) {
            throw new IllegalStateException("Das Ideenbuch lässt sich nicht öffnen: " + failure.getMessage(), failure);
        }
    }

    private void createSchema() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS schema_version (version INT NOT NULL)");
            try (ResultSet found = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
                found.next();
                int version = found.getInt(1);
                if (version > SCHEMA) {
                    throw new IllegalStateException("Das Ideenbuch stammt von einer neueren Programmversion (Schema " + version + ") und wird nicht angefasst.");
                }
                if (version == SCHEMA) return;
            }
            statement.execute("CREATE TABLE idea (id VARCHAR(80) PRIMARY KEY, open_key VARCHAR(80) UNIQUE, security VARCHAR(40) NOT NULL, "
                    + "name VARCHAR(300) NOT NULL, direction VARCHAR(10) NOT NULL, author VARCHAR(80) NOT NULL, lead_source VARCHAR(80) NOT NULL, "
                    + "created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL, body CLOB NOT NULL)");
            statement.execute("CREATE INDEX idea_created ON idea (created_at)");
            statement.execute("CREATE TABLE idea_outcome (idea_id VARCHAR(80) PRIMARY KEY REFERENCES idea (id), state VARCHAR(20) NOT NULL, "
                    + "on_day DATE NOT NULL, price DECIMAL(38, 10) NOT NULL, percent DOUBLE PRECISION NOT NULL, after_costs DOUBLE PRECISION NOT NULL, "
                    + "market DOUBLE PRECISION, sessions INT NOT NULL, products CLOB NOT NULL, dislike VARCHAR(20), "
                    + "disliked_at TIMESTAMP(6) WITH TIME ZONE)");
            statement.execute("CREATE TABLE named_value (name VARCHAR(80) PRIMARY KEY, body CLOB NOT NULL)");
            statement.execute("DELETE FROM schema_version");
            statement.execute("INSERT INTO schema_version VALUES (" + SCHEMA + ")");
        }
    }

    // ---- ideas

    @Override public synchronized List<IdeaEntry> entries() {
        if (entries == null) entries = closed ? List.of() : List.copyOf(read());
        return entries;
    }

    private List<IdeaEntry> read() {
        List<IdeaEntry> found = new ArrayList<>();
        try (Statement select = connection.createStatement();
             ResultSet row = select.executeQuery("SELECT i.body, o.state, o.on_day, o.price, o.percent, o.after_costs, o.market, o.sessions, "
                     + "o.products, o.dislike, o.disliked_at FROM idea i JOIN idea_outcome o ON o.idea_id = i.id ORDER BY i.created_at DESC, i.id")) {
            while (row.next()) {
                TradeIdea idea = parse(row.getString(1), TradeIdea.class).orElse(null);
                if (idea == null) continue;
                double market = row.getDouble(7);
                boolean compared = !row.wasNull();
                IdeaOutcome outcome = new IdeaOutcome(IdeaOutcome.State.valueOf(row.getString(2)), row.getObject(3, java.time.LocalDate.class),
                        row.getBigDecimal(4).stripTrailingZeros(), row.getDouble(5), row.getDouble(6), compared ? market : null, row.getInt(8),
                        parse(row.getString(9), Products.class).map(Products::products).orElse(List.of()));
                OffsetDateTime dislikedAt = row.getObject(11, OffsetDateTime.class);
                found.add(new IdeaEntry(idea, outcome, row.getString(10) == null ? null : Dislike.valueOf(row.getString(10)),
                        dislikedAt == null ? null : dislikedAt.toInstant()));
            }
            return found;
        } catch (SQLException failure) {
            throw failed("Das Ideenbuch konnte nicht gelesen werden", failure);
        }
    }

    @Override public synchronized boolean add(IdeaEntry entry) {
        if (closed) return false;
        TradeIdea idea = entry.idea();
        String body = write(idea);
        try {
            connection.setAutoCommit(false);
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO idea (id, open_key, security, name, direction, author, "
                    + "lead_source, created_at, body) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                insert.setString(1, idea.id());
                insert.setString(2, entry.open() ? idea.openKey() : null);
                insert.setString(3, idea.security().key());
                insert.setString(4, cut(idea.security().name(), 300));
                insert.setString(5, idea.direction().name());
                insert.setString(6, cut(idea.author(), 80));
                insert.setString(7, cut(idea.leadSource(), 80));
                insert.setObject(8, idea.createdAt().atOffset(ZoneOffset.UTC));
                insert.setString(9, body);
                insert.executeUpdate();
            }
            outcome(entry, "INSERT INTO idea_outcome (state, on_day, price, percent, after_costs, market, sessions, products, dislike, disliked_at, idea_id) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
            connection.commit();
            entries = null;
            return true;
        } catch (SQLException failure) {
            rollback(failure);
            if (failure.getErrorCode() == UNIQUE_VIOLATION) return false;
            throw failed("Eine Idee konnte nicht gespeichert werden", failure);
        } finally {
            autoCommit();
        }
    }

    @Override public synchronized void update(IdeaEntry entry) {
        if (closed) return;
        try {
            connection.setAutoCommit(false);
            // An idea that has ended makes room for a new one about the same security.
            try (PreparedStatement update = connection.prepareStatement("UPDATE idea SET open_key = ? WHERE id = ?")) {
                update.setString(1, entry.open() ? entry.idea().openKey() : null);
                update.setString(2, entry.idea().id());
                update.executeUpdate();
            }
            outcome(entry, "UPDATE idea_outcome SET state = ?, on_day = ?, price = ?, percent = ?, after_costs = ?, market = ?, sessions = ?, "
                    + "products = ?, dislike = ?, disliked_at = ? WHERE idea_id = ?");
            connection.commit();
            entries = null;
        } catch (SQLException failure) {
            rollback(failure);
            throw failed("Der Stand einer Idee konnte nicht gespeichert werden", failure);
        } finally {
            autoCommit();
        }
    }

    private void outcome(IdeaEntry entry, String sql) throws SQLException {
        IdeaOutcome outcome = entry.outcome();
        try (PreparedStatement write = connection.prepareStatement(sql)) {
            write.setString(1, outcome.state().name());
            write.setObject(2, outcome.day());
            write.setBigDecimal(3, outcome.price());
            write.setDouble(4, outcome.percent());
            write.setDouble(5, outcome.afterCosts());
            if (outcome.market() == null) write.setNull(6, Types.DOUBLE);
            else write.setDouble(6, outcome.market());
            write.setInt(7, outcome.sessions());
            write.setString(8, write(new Products(outcome.products())));
            write.setString(9, entry.dislike() == null ? null : entry.dislike().name());
            write.setObject(10, entry.dislikedAt() == null ? null : entry.dislikedAt().atOffset(ZoneOffset.UTC));
            write.setString(11, entry.idea().id());
            write.executeUpdate();
        }
    }

    /** What the products of an idea brought, as one document. */
    private record Products(List<com.aresstack.aitrader.domain.ideas.ProductOutcome> products) {
    }

    // ---- values

    @Override public synchronized <T> Optional<T> value(String name, Class<T> type) {
        if (closed) return Optional.empty();
        try (PreparedStatement select = connection.prepareStatement("SELECT body FROM named_value WHERE name = ?")) {
            select.setString(1, name);
            try (ResultSet row = select.executeQuery()) {
                return row.next() ? parse(row.getString(1), type) : Optional.empty();
            }
        } catch (SQLException failure) {
            throw failed("Ein gespeicherter Wert der Handelsideen konnte nicht gelesen werden", failure);
        }
    }

    @Override public synchronized void keep(String name, Object value) {
        if (closed) return;
        try {
            if (value == null) {
                try (PreparedStatement delete = connection.prepareStatement("DELETE FROM named_value WHERE name = ?")) {
                    delete.setString(1, name);
                    delete.executeUpdate();
                }
                return;
            }
            try (PreparedStatement merge = connection.prepareStatement("MERGE INTO named_value (name, body) KEY (name) VALUES (?, ?)")) {
                merge.setString(1, name);
                merge.setString(2, write(value));
                merge.executeUpdate();
            }
        } catch (SQLException failure) {
            throw failed("Ein Wert der Handelsideen konnte nicht gespeichert werden", failure);
        }
    }

    // ---- the copy of the day

    @Override public synchronized void copyTo(Path target) throws IOException {
        H2Copy.of(connection, FILE, target);
    }

    @Override public synchronized String fingerprint() throws IOException {
        CRC32 content = new CRC32();
        try (Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery("SELECT idea_id, state, on_day, price, dislike, sessions, '' FROM idea_outcome UNION ALL "
                     + "SELECT name, '', NULL, NULL, '', 0, body FROM named_value ORDER BY 1")) {
            while (row.next()) for (int column = 1; column <= 7; column++) content.update(String.valueOf(row.getString(column)).getBytes(StandardCharsets.UTF_8));
            return "ideas/" + SCHEMA + ":" + Long.toHexString(content.getValue());
        } catch (SQLException failure) {
            throw new IOException("Das Ideenbuch lässt sich nicht lesen.", failure);
        }
    }

    @Override public synchronized void close() {
        closed = true;
        try {
            connection.close();
        } catch (SQLException alreadyClosed) {
            // Nothing is left to be written.
        }
    }

    // ---- helpers

    private static String write(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Not storable: " + value.getClass().getSimpleName(), failure);
        }
    }

    /** Empty for a document of another version that can no longer be read; the rest of the book stays usable. */
    private static <T> Optional<T> parse(String body, Class<T> type) {
        try {
            return Optional.ofNullable(JSON.readValue(body, type));
        } catch (JsonProcessingException unreadable) {
            System.getLogger(H2IdeaStore.class.getName()).log(System.Logger.Level.WARNING, "Ein Eintrag des Ideenbuchs ist nicht lesbar.", unreadable);
            return Optional.empty();
        }
    }

    private void rollback(SQLException cause) {
        try {
            connection.rollback();
        } catch (SQLException second) {
            cause.addSuppressed(second);
        }
    }

    private void autoCommit() {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException closed) {
            // The next call reports it.
        }
    }

    private static IllegalStateException failed(String what, SQLException failure) {
        return new IllegalStateException(what + ": " + failure.getMessage(), failure);
    }

    private static String cut(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length);
    }
}
