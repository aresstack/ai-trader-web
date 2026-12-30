package demo.ui.fx.research.ideas;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Speaks for the two advisors in the demo, where no language model answers: puts what they would lean on into sentences, taken from
 * the same material a model gets. So everything they say stands in the idea.
 */
final class DemoSpeakers implements DebateDesk.Speakers {
    private static final Pattern PRODUCT = Pattern.compile("(?m)^- ([^:,]+), das handelt der Nutzer meist:.*am Ziel etwa .*?\\(\\+(\\d+)\\s%\\), am Stopp etwa .*?\\(−(\\d+)\\s%\\)");
    private static final Pattern RISK = Pattern.compile("Risiko ([\\d,]+\\s%)");
    private static final Pattern VOID = Pattern.compile("(?m)^Hinfällig: (.+)$");
    private static final Pattern WORTH = Pattern.compile("(?m)(?:^| )(Steht die Aktie [^.]*(?:\\.\\d[^.]*)*\\.)");

    @Override public DebateDesk.Price price(String brief, String material) {
        return new DebateDesk.Price("im Demo-Modus kostenlos", true);
    }

    @Override public String answer(String brief, String material) {
        try {
            // Nobody finds good words in no time, and whoever tries the demo sees what waiting looks like.
            Thread.sleep(900);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
        List<String> pro = new ArrayList<>(), contra = new ArrayList<>();
        List<Said> reasons = listed(material, "Dafür"), objections = listed(material, "Dagegen");
        Matcher product = PRODUCT.matcher(material), risk = RISK.matcher(material), end = VOID.matcher(material), worth = WORTH.matcher(material);
        boolean derived = product.find();

        if (!reasons.isEmpty()) {
            Said first = reasons.getFirst();
            pro.add("Am stärksten finde ich das hier: " + first.text());
            // Something of another kind says more than the next one of the same.
            reasons.stream().filter(reason -> !reason.origin().equals(first.origin())).findFirst().ifPresent(reason -> pro.add("Dazu passt: " + reason.text()));
        }
        if (derived) pro.add("Kommt die Aktie ans Ziel, bringt dir dein " + product.group(1) + " etwa " + product.group(2) + " %.");
        else pro.add("Solange sich daran nichts ändert, sehe ich keinen Grund zur Eile.");

        contra.add(objections.isEmpty() ? "Ich frage zuerst, was passiert, wenn es schiefgeht." : "Ich frage zuerst, was schiefgehen kann: " + objections.getFirst().text());
        if (derived) contra.add("Am Stopp verlierst du mit dem " + product.group(1) + " etwa " + product.group(3) + " %" + (risk.find() ? ", mit der Aktie nur " + risk.group(1) : "") + ".");
        else if (worth.find()) contra.add(worth.group(1));
        if (end.find()) contra.add("Woran du merkst, dass es nichts wird: " + end.group(1));
        else if (objections.size() > 1) contra.add("Und noch etwas: " + objections.get(1).text());
        return "DAFÜR\n" + String.join("\n", pro) + "\nDAGEGEN\n" + String.join("\n", contra);
    }

    /** @param origin what kind of reason it is, e.g. "Chart" */
    private record Said(String origin, String text) {
    }

    /** The reasons under a heading, each without what it rests on. */
    private static List<Said> listed(String material, String heading) {
        List<Said> listed = new ArrayList<>();
        boolean in = false;
        for (String line : material.split("\n")) {
            if (line.equals(heading + ":")) in = true;
            else if (in && line.startsWith("- ")) {
                String[] parts = line.substring(2).split(": ", 2);
                String text = parts[parts.length - 1].replaceFirst(" \\[[^\\[]*]$", "");
                // One sentence of each is enough for a talk.
                listed.add(new Said(parts[0], text.split("(?<=[^\\d][.!?])\\s+(?=\\p{Lu})", 2)[0]));
            } else if (in) return listed;
        }
        return listed;
    }
}
