package com.aresstack.aitrader.adapter.comdirect.history;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Text handling shared by the export readers: character set detection, semicolon-separated lines
 * with quoted fields, German numbers and dates. Nothing here knows a column.
 */
final class ExportText {
    private static final Charset WINDOWS = Charset.forName("windows-1252");
    private static final Pattern THOUSANDS = Pattern.compile("-?\\d{1,3}(\\.\\d{3})+");
    private static final List<DateTimeFormatter> DATES = List.of(DateTimeFormatter.ofPattern("dd.MM.uuuu"),
            DateTimeFormatter.ofPattern("dd.MM.uu"), DateTimeFormatter.ISO_LOCAL_DATE);
    private static final List<DateTimeFormatter> TIMES = List.of(DateTimeFormatter.ofPattern("HH:mm:ss"),
            DateTimeFormatter.ofPattern("HH:mm"));

    /** Decoded content with the character set that was detected. */
    record Decoded(String text, String charset) {
    }

    private ExportText() {
    }

    /**
     * Decode by byte order mark, then strict UTF-8, then Windows-1252, the character set of the
     * broker's downloads. Strict decoding keeps a Windows file from being misread as UTF-8.
     */
    static Decoded decode(byte[] content) {
        if (startsWith(content, 0xEF, 0xBB, 0xBF)) {
            return new Decoded(new String(content, 3, content.length - 3, StandardCharsets.UTF_8), "UTF-8");
        }
        if (startsWith(content, 0xFF, 0xFE)) {
            return new Decoded(new String(content, 2, content.length - 2, StandardCharsets.UTF_16LE), "UTF-16LE");
        }
        if (startsWith(content, 0xFE, 0xFF)) {
            return new Decoded(new String(content, 2, content.length - 2, StandardCharsets.UTF_16BE), "UTF-16BE");
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(content)).toString();
            return new Decoded(text, "UTF-8");
        } catch (CharacterCodingException notUtf8) {
            return new Decoded(new String(content, WINDOWS), WINDOWS.name());
        }
    }

    private static boolean startsWith(byte[] content, int... bytes) {
        if (content.length < bytes.length) return false;
        for (int i = 0; i < bytes.length; i++) {
            if ((content[i] & 0xFF) != bytes[i]) return false;
        }
        return true;
    }

    static List<String> lines(String text) {
        return List.of(text.split("\\r\\n|\\r|\\n", -1));
    }

    /** Split one line at semicolons; a quoted field may contain semicolons and doubled quotes. */
    static List<String> cells(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ';') {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().strip());
        // A trailing semicolon ends the line and opens no further column.
        while (cells.size() > 1 && cells.get(cells.size() - 1).isEmpty()) cells.remove(cells.size() - 1);
        return cells;
    }

    /** Heading reduced to letters and digits in lower case, so "Stück / Nom." equals "Stück/Nom". */
    static String normalise(String heading) {
        StringBuilder out = new StringBuilder();
        for (char c : heading.toLowerCase(Locale.GERMAN).toCharArray()) {
            if (Character.isLetterOrDigit(c)) out.append(c);
        }
        return out.toString();
    }

    /**
     * A German number: "1.234,56", "-12,5", "12,50-", optionally followed by a currency or a
     * percent sign. Empty for a blank cell or a dash.
     *
     * @throws NumberFormatException when the cell holds something else
     */
    static Optional<BigDecimal> number(String cell) {
        String text = cell == null ? "" : cell.replace("\u00a0", " ").strip();
        text = text.replaceAll("(?i)\\s*(eur|usd|chf|gbp|€|\\$|%|stk\\.?|st\\.?)$", "").strip();
        if (text.isEmpty() || text.matches("-+")) return Optional.empty();
        boolean trailingMinus = text.endsWith("-");
        if (trailingMinus) text = text.substring(0, text.length() - 1).strip();
        if (text.startsWith("+")) text = text.substring(1);
        text = text.replace(" ", "");
        if (text.contains(",")) {
            text = text.replace(".", "").replace(',', '.');
        } else if (THOUSANDS.matcher(text).matches()) {
            text = text.replace(".", "");
        }
        BigDecimal value = new BigDecimal(text);
        return Optional.of(trailingMinus ? value.negate() : value);
    }

    /** Date and, when the cell carries one, time. Empty for a blank cell. */
    record Moment(LocalDate date, Optional<LocalTime> time) {
    }

    /** @throws DateTimeParseException when the cell holds something else */
    static Optional<Moment> moment(String cell) {
        String text = cell == null ? "" : cell.strip();
        if (text.isEmpty() || text.matches("-+")) return Optional.empty();
        String[] parts = text.split("[ T]+", 2);
        LocalDate date = null;
        for (DateTimeFormatter format : DATES) {
            try {
                date = LocalDate.parse(parts[0], format);
                break;
            } catch (DateTimeParseException next) {
                // try the next pattern
            }
        }
        if (date == null) throw new DateTimeParseException("No date", text, 0);
        Optional<LocalTime> time = parts.length > 1 ? time(parts[1].replaceAll("(?i)\\s*uhr$", "")) : Optional.empty();
        return Optional.of(new Moment(date, time));
    }

    static Optional<LocalTime> time(String cell) {
        String text = cell == null ? "" : cell.strip();
        if (text.isEmpty()) return Optional.empty();
        for (DateTimeFormatter format : TIMES) {
            try {
                return Optional.of(LocalTime.parse(text, format));
            } catch (DateTimeParseException next) {
                // try the next pattern
            }
        }
        throw new DateTimeParseException("No time", text, 0);
    }

    static Optional<LocalDateTime> at(LocalDate date, Optional<LocalTime> time) {
        return date == null ? Optional.empty() : time.map(date::atTime);
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String sha256(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }
}
