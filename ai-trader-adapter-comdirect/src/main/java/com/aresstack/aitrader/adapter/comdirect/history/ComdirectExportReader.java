package com.aresstack.aitrader.adapter.comdirect.history;

import com.aresstack.aitrader.application.trading.history.TradeExportReader;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.history.ImportPreview;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one export type of the broker's depot: finds the heading line behind a preamble of any
 * length, maps the columns by their titles, parses German numbers and dates and derives buy or
 * sell from the signed quantity. The file is only read; nothing leaves the machine.
 *
 * <p>The column titles are matched by a list of known spellings, because the export layout is
 * not confirmed against a real download yet. A column that is not found stays empty; a required
 * one blocks the import with a finding that names it.
 */
abstract class ComdirectExportReader implements TradeExportReader {
    /** Version of the parsing rules; stored with every imported row. */
    static final String VERSION = "1";

    static final String COLUMN_MISSING = "IMPORT_COLUMN_MISSING";
    static final String COLUMN_UNKNOWN = "IMPORT_COLUMN_UNKNOWN";
    static final String LINE_UNREADABLE = "IMPORT_LINE_UNREADABLE";
    static final String SIGN_AMBIGUOUS = "IMPORT_SIGN_AMBIGUOUS";
    static final String NOT_RECOGNISED = "IMPORT_NOT_RECOGNISED";
    static final String NO_ROWS = "IMPORT_NO_ROWS";

    private static final int PREAMBLE_LIMIT = 60;
    private static final Pattern DEPOT = Pattern.compile("(?i)depot[^0-9;\"]{0,30}([0-9]{5,12})");

    /** The columns a reader may find; the spellings are normalised headings, see {@link ExportText#normalise}. */
    enum Column {
        BOOKING_DATE("buchungstag", "buchungsdatum", "buchung"),
        TRADE_DATE("geschäftstag", "handelstag", "ausführungstag", "schlusstag", "handelsdatum", "geschäftsdatum", "veräußerungsdatum", "datum"),
        TAX_DATE("steuerdatum", "steuerlichesdatum", "steuertag", "steuerlichezuordnung", "zuflussdatum"),
        TIME("ausführungszeit", "uhrzeit", "handelszeit", "zeit"),
        QUANTITY("stücknom", "stücknominale", "stücknominal", "stück", "nominale", "nominal", "anzahl", "menge", "stückzahl"),
        NAME("bezeichnung", "wertpapierbezeichnung", "wertpapier", "wertpapiername", "name"),
        WKN("wkn"),
        ISIN("isin"),
        CURRENCY("währung", "whg"),
        PRICE("ausführungskurs", "kurs", "preis", "veräußerungskurs", "kurspreis"),
        TURNOVER("umsatzineur", "umsatz", "kurswert", "kurswertineur", "betrag", "betragineur", "veräußerungserlös", "erlös", "veräußerungspreis"),
        COSTS("kosten", "gebühren", "entgelt", "entgelte", "provision", "spesen", "kostenineur", "transaktionskosten"),
        TAXES("steuern", "steuer", "kapitalertragsteuer", "kest", "einbehaltenesteuern", "einbehaltenesteuer", "steuernineur"),
        TAX_RESULT("gewinnverlust", "guv", "steuerlicheguv", "steuerlichesergebnis", "ergebnis", "veräußerungsgewinn", "veräußerungsergebnis", "gewinnverlustineur"),
        ORDER_ID("ordernummer", "ordernr", "auftragsnummer", "auftragsnr", "referenz", "referenznummer", "abrechnungsnummer", "geschäftsnummer", "transaktionsnummer"),
        ACCOUNT("depot", "depotnummer", "depotnr", "konto"),
        KIND("geschäftsart", "vorgang", "umsatzart", "art", "transaktionsart", "typ");

        private final List<String> spellings;

        Column(String... spellings) {
            this.spellings = List.of(spellings);
        }

        static Optional<Column> of(String heading) {
            String key = ExportText.normalise(heading);
            for (Column column : values()) {
                if (column.spellings.contains(key)) return Optional.of(column);
            }
            return Optional.empty();
        }
    }

    private final Clock clock;

    ComdirectExportReader(Clock clock) {
        this.clock = clock;
    }

    /** Whether a heading line with these columns belongs to this export type. */
    abstract boolean matches(Map<Column, Integer> columns);

    /**
     * Side of a row from the signed quantity of this export type.
     *
     * @return {@code null} when the sign decides nothing
     */
    abstract OrderDraft.Side sideOf(BigDecimal signedQuantity, Optional<BigDecimal> taxResult);

    /** What the sign convention of this export type is, for the finding that explains a contradiction. */
    abstract String signRule();

    @Override public boolean recognises(byte[] content) {
        List<String> lines = ExportText.lines(ExportText.decode(content).text());
        return heading(lines) >= 0;
    }

    @Override public ImportPreview read(String fileName, byte[] content) {
        ExportText.Decoded decoded = ExportText.decode(content);
        String checksum = ExportText.sha256(content);
        ImportSource source = new ImportSource(kind(), fileName, checksum, VERSION, decoded.charset(), clock.instant());
        List<String> lines = ExportText.lines(decoded.text());
        List<Finding> problems = new ArrayList<>();
        int headingLine = heading(lines);
        if (headingLine < 0) {
            Map<Column, Integer> best = bestCandidate(lines);
            List<String> missing = missing(best);
            if (best.isEmpty() || missing.isEmpty()) {
                problems.add(Finding.blocking(NOT_RECOGNISED, "Die Datei sieht nicht nach einer " + kind().label() + " aus."));
            } else {
                problems.add(Finding.blocking(COLUMN_MISSING, "Für eine " + kind().label() + " fehlen Spalten: " + String.join(", ", missing) + "."));
            }
            return new ImportPreview(source, List.of(), List.of(), 0, 0, problems);
        }
        List<String> headings = ExportText.cells(lines.get(headingLine));
        Map<Column, Integer> columns = columns(headings);
        List<String> unknown = new ArrayList<>();
        for (String heading : headings) {
            if (!heading.isBlank() && Column.of(heading).isEmpty()) unknown.add(heading);
        }
        if (!unknown.isEmpty()) {
            problems.add(Finding.info(COLUMN_UNKNOWN, "Nicht ausgewertete Spalten: " + String.join(", ", unknown) + "."));
        }
        String account = accountFromPreamble(lines, headingLine);
        List<ImportedTrade> rows = new ArrayList<>();
        int skipped = 0;
        for (int i = headingLine + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank()) continue;
            List<String> cells = ExportText.cells(line);
            if (ignorable(cells, columns)) continue;
            try {
                rows.add(row(source, i + 1, line, cells, columns, account, problems));
            } catch (RuntimeException unreadable) {
                skipped++;
                problems.add(Finding.warning(LINE_UNREADABLE, "Zeile " + (i + 1) + " nicht lesbar: " + unreadable.getMessage()));
            }
        }
        if (rows.isEmpty() && skipped == 0) {
            problems.add(Finding.info(NO_ROWS, "Die Datei enthält keine Umsätze."));
        }
        return new ImportPreview(source, headings, rows, skipped, 0, problems);
    }

    private int heading(List<String> lines) {
        for (int i = 0; i < Math.min(lines.size(), PREAMBLE_LIMIT); i++) {
            Map<Column, Integer> columns = columns(ExportText.cells(lines.get(i)));
            if (missing(columns).isEmpty() && matches(columns)) return i;
        }
        return -1;
    }

    /** The line of the preamble area that looks most like a heading, to name what is missing. */
    private Map<Column, Integer> bestCandidate(List<String> lines) {
        Map<Column, Integer> best = Map.of();
        for (int i = 0; i < Math.min(lines.size(), PREAMBLE_LIMIT); i++) {
            Map<Column, Integer> columns = columns(ExportText.cells(lines.get(i)));
            if (columns.size() > best.size() && columns.size() >= 3) best = columns;
        }
        return best;
    }

    private static Map<Column, Integer> columns(List<String> headings) {
        Map<Column, Integer> columns = new EnumMap<>(Column.class);
        for (int i = 0; i < headings.size(); i++) {
            int index = i;
            Column.of(headings.get(i)).ifPresent(column -> columns.putIfAbsent(column, index));
        }
        return columns;
    }

    private static List<String> missing(Map<Column, Integer> columns) {
        List<String> missing = new ArrayList<>();
        if (!columns.containsKey(Column.QUANTITY)) missing.add("Stück/Nominale");
        if (!columns.containsKey(Column.WKN) && !columns.containsKey(Column.ISIN)) missing.add("WKN oder ISIN");
        if (!columns.containsKey(Column.TRADE_DATE) && !columns.containsKey(Column.BOOKING_DATE) && !columns.containsKey(Column.TAX_DATE)) {
            missing.add("Geschäftstag oder Buchungstag");
        }
        return missing;
    }

    private static String accountFromPreamble(List<String> lines, int headingLine) {
        for (int i = 0; i < headingLine; i++) {
            Matcher matcher = DEPOT.matcher(lines.get(i));
            if (matcher.find()) return matcher.group(1);
        }
        return "";
    }

    /** Sum lines and notes below the table carry neither an identifier nor a quantity. */
    private static boolean ignorable(List<String> cells, Map<Column, Integer> columns) {
        boolean noIdentifier = cell(cells, columns, Column.WKN).isEmpty() && cell(cells, columns, Column.ISIN).isEmpty();
        return noIdentifier && cell(cells, columns, Column.QUANTITY).isEmpty();
    }

    private ImportedTrade row(ImportSource source, int lineNumber, String line, List<String> cells, Map<Column, Integer> columns,
                              String preambleAccount, List<Finding> problems) {
        String wkn = cell(cells, columns, Column.WKN);
        String isin = cell(cells, columns, Column.ISIN);
        if (wkn.isEmpty() && isin.isEmpty()) throw new IllegalArgumentException("WKN und ISIN fehlen");
        BigDecimal signed = number(cells, columns, Column.QUANTITY).orElseThrow(() -> new IllegalArgumentException("Stückzahl fehlt"));
        if (signed.signum() == 0) throw new IllegalArgumentException("Stückzahl ist null");
        Optional<ExportText.Moment> trade = moment(cells, columns, Column.TRADE_DATE);
        Optional<ExportText.Moment> booking = moment(cells, columns, Column.BOOKING_DATE);
        Optional<ExportText.Moment> tax = moment(cells, columns, Column.TAX_DATE);
        if (trade.isEmpty() && booking.isEmpty() && tax.isEmpty()) throw new IllegalArgumentException("Datum fehlt");
        Optional<LocalTime> time = trade.flatMap(ExportText.Moment::time);
        if (time.isEmpty()) {
            try {
                time = ExportText.time(cell(cells, columns, Column.TIME));
            } catch (DateTimeParseException noTime) {
                throw new IllegalArgumentException("Uhrzeit nicht lesbar");
            }
        }
        String currency = cell(cells, columns, Column.CURRENCY).toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) currency = "EUR";
        Optional<BigDecimal> taxResult = number(cells, columns, Column.TAX_RESULT);
        OrderDraft.Side side = side(lineNumber, signed, taxResult, cell(cells, columns, Column.KIND), problems);
        // The turnover column of the export is in the account currency; the price keeps the quotation currency.
        String amountCurrency = "EUR";
        LocalDate tradeDate = trade.map(ExportText.Moment::date).orElse(null);
        String account = cell(cells, columns, Column.ACCOUNT);
        String id = ExportText.sha256(source.sha256() + '|' + lineNumber + '|' + line).substring(0, 32);
        return new ImportedTrade(id, source, lineNumber, account.isEmpty() ? preambleAccount : account,
                new InstrumentRef("", wkn, isin, cell(cells, columns, Column.NAME)), side, signed.abs(),
                number(cells, columns, Column.PRICE).map(BigDecimal::abs).orElse(null),
                number(cells, columns, Column.TURNOVER).map(amount -> new Money(amount.abs(), amountCurrency)).orElse(null),
                tradeDate, booking.map(ExportText.Moment::date).orElse(null), tax.map(ExportText.Moment::date).orElse(null),
                ExportText.at(tradeDate, time), number(cells, columns, Column.COSTS).map(amount -> new Money(amount.abs(), amountCurrency)),
                number(cells, columns, Column.TAXES).map(amount -> new Money(amount, amountCurrency)),
                taxResult.map(amount -> new Money(amount, amountCurrency)), cell(cells, columns, Column.ORDER_ID));
    }

    /**
     * The side from the sign; a transaction-kind column that says the opposite wins and is
     * reported, because then the file's quantities are evidently not signed the expected way.
     */
    private OrderDraft.Side side(int lineNumber, BigDecimal signed, Optional<BigDecimal> taxResult, String kindText,
                                 List<Finding> problems) {
        OrderDraft.Side bySign = sideOf(signed, taxResult);
        OrderDraft.Side byText = sideOfText(kindText);
        if (byText != null && bySign != null && byText != bySign) {
            problems.add(Finding.warning(SIGN_AMBIGUOUS, "Zeile " + lineNumber + ": Vorzeichen der Stückzahl und Geschäftsart \""
                    + kindText + "\" widersprechen sich (" + signRule() + "). Die Geschäftsart wurde übernommen."));
            return byText;
        }
        if (bySign != null) return bySign;
        if (byText != null) return byText;
        throw new IllegalArgumentException("Kauf oder Verkauf nicht erkennbar");
    }

    private static OrderDraft.Side sideOfText(String text) {
        String kind = text.toLowerCase(Locale.GERMAN);
        if (kind.contains("verkauf") || kind.contains("veräußerung") || kind.contains("abgang") || kind.contains("einlösung")
                || kind.contains("rückzahlung") || kind.contains("tilgung")) return OrderDraft.Side.SELL;
        if (kind.contains("kauf") || kind.contains("zugang") || kind.contains("zeichnung") || kind.contains("anschaffung")) return OrderDraft.Side.BUY;
        return null;
    }

    private static String cell(List<String> cells, Map<Column, Integer> columns, Column column) {
        Integer index = columns.get(column);
        return index == null || index >= cells.size() ? "" : cells.get(index);
    }

    private static Optional<BigDecimal> number(List<String> cells, Map<Column, Integer> columns, Column column) {
        try {
            return ExportText.number(cell(cells, columns, column));
        } catch (NumberFormatException noNumber) {
            throw new IllegalArgumentException("Zahl in Spalte " + column.spellings.get(0) + " nicht lesbar");
        }
    }

    private static Optional<ExportText.Moment> moment(List<String> cells, Map<Column, Integer> columns, Column column) {
        try {
            return ExportText.moment(cell(cells, columns, column));
        } catch (DateTimeParseException noDate) {
            throw new IllegalArgumentException("Datum in Spalte " + column.spellings.get(0) + " nicht lesbar");
        }
    }
}
