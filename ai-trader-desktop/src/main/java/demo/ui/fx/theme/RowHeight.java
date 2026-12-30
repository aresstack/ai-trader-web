package demo.ui.fx.theme;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How high the rows of tables and lists are, in the whole program. The style sheets and the few places that give a
 * height in code say it for {@link #NORMAL}; the other heights are derived from that, so a new table needs nothing
 * of its own to follow the choice. Lists that open from a control keep their height, and so do rows that are as
 * high as their content.
 */
public enum RowHeight {
    TIGHT("Eng", 0.85), NORMAL("Normal", 1), WIDE("Weit", 1.25);

    private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern RULE = Pattern.compile("([^{}]+)\\{([^{}]*)}");
    private static final Pattern HEIGHT = Pattern.compile("(-fx-(?:fixed-)?cell-size)\\s*:\\s*([0-9.]+)(?:px)?\\s*(?:;|$)");
    /**
     * The usual height in JavaFX. With exactly this one the cell of a list is as high as its content, and only up to
     * this one the text of a table stands in the middle of its row by itself.
     */
    private static final double USUAL = 24;
    private static final String IN_THE_MIDDLE = ".table-cell, .tree-table-cell { -fx-alignment: center-left; }\n";

    private final String label;
    private final double factor;
    private String sheet;

    RowHeight(String label, double factor) {
        this.label = label;
        this.factor = factor;
    }

    public String label() {
        return label;
    }

    /** The height of a row that normally has this one, in whole pixels. */
    public double of(double normal) {
        return Math.rint(normal * factor);
    }

    /** The style sheets, followed by one that gives their rows this height. */
    List<String> after(List<String> sheets) {
        if (this == NORMAL) return sheets;
        if (sheet == null) {
            StringBuilder rules = new StringBuilder(of(USUAL) > USUAL ? IN_THE_MIDDLE : "");
            for (String each : sheets) rules.append(rules(read(each)));
            sheet = "data:text/css;charset=UTF-8;base64," + Base64.getEncoder().encodeToString(rules.toString().getBytes(StandardCharsets.UTF_8));
        }
        List<String> all = new ArrayList<>(sheets);
        all.add(sheet);
        return all;
    }

    /** The rules of a style sheet that give rows a height, with this one's heights and in the same order. */
    String rules(String css) {
        StringBuilder rules = new StringBuilder();
        Matcher rule = RULE.matcher(COMMENT.matcher(css).replaceAll(" "));
        while (rule.find()) {
            Matcher height = HEIGHT.matcher(rule.group(2));
            while (height.find()) {
                double normal = Double.parseDouble(height.group(2));
                List<String> rows = new ArrayList<>();
                for (String selector : rule.group(1).split(",")) {
                    boolean asContent = normal == USUAL && selector.contains(".list-cell");
                    if (!asContent && !selector.contains("-popup")) rows.add(selector.strip());
                }
                if (!rows.isEmpty()) {
                    rules.append(String.join(", ", rows)).append(" { ").append(height.group(1)).append(": ").append((int) of(normal)).append("; }\n");
                }
            }
        }
        return rules.toString();
    }

    private static String read(String sheet) {
        try (InputStream in = URI.create(sheet).toURL().openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }
}
