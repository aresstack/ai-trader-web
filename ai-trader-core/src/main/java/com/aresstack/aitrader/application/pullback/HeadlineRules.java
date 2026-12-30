package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseKind;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads from a German or English headline what kind of reason for a fall it names. It knows the
 * wording of financial news, nothing of the company; what it does not recognise stays a plain
 * report. It never invents: the headline itself is what the user gets to see.
 */
public final class HeadlineRules {
    /**
     * @param kind   what the headline speaks of; {@link CauseKind#REPORT} when it names no known reason
     * @param weight 0 to 1: how well a headline of this kind explains a fall; 0 when it cannot
     */
    public record Reading(CauseKind kind, double weight) { }

    private static final Reading NOTHING = new Reading(CauseKind.REPORT, 0);
    /** Grave news that may be somebody else's: the headline is shown, not interpreted. */
    static final Reading TROUBLE = new Reading(CauseKind.REPORT, 0.6);

    /** How well a headline of each kind explains a fall. */
    private static final Map<CauseKind, Double> WEIGHTS = Map.ofEntries(
            Map.entry(CauseKind.INSOLVENCY, 0.96), Map.entry(CauseKind.CAPITAL, 0.95), Map.entry(CauseKind.GUIDANCE, 0.95), Map.entry(CauseKind.ACCOUNTS, 0.93),
            Map.entry(CauseKind.DRUG, 0.92), Map.entry(CauseKind.SHORT_SELLER, 0.9), Map.entry(CauseKind.DEAL, 0.9), Map.entry(CauseKind.ORDER_LOST, 0.9),
            Map.entry(CauseKind.DIVIDEND_CUT, 0.9), Map.entry(CauseKind.EARNINGS, 0.88), Map.entry(CauseKind.SPIN_OFF, 0.85), Map.entry(CauseKind.WRITE_DOWN, 0.84),
            Map.entry(CauseKind.LEGAL, 0.82), Map.entry(CauseKind.DELAY, 0.82), Map.entry(CauseKind.INCIDENT, 0.8), Map.entry(CauseKind.DOWNGRADE, 0.8),
            Map.entry(CauseKind.INDEX_EXIT, 0.75), Map.entry(CauseKind.MANAGEMENT, 0.72), Map.entry(CauseKind.POLITICS, 0.7), Map.entry(CauseKind.PURCHASE, 0.7),
            Map.entry(CauseKind.COMPETITION, 0.65), Map.entry(CauseKind.SECTOR, 0.5), Map.entry(CauseKind.INSIDER, 0.45), Map.entry(CauseKind.MARKET, 0.35));
    /** Of a headline without a known kind: it names the fall, it tells of something weighty, or neither. */
    private static final double NAMES_THE_FALL = 0.45, NOTABLE = 0.4, PLAIN = 0.2;

    private static final Pattern QUESTION = Pattern.compile("[^.!?:;–—]*\\?"), ASKED = Pattern.compile("^[^.!?:;–—]*\\?");
    /** "Insolvenz von Südstahl", "bankruptcy of its landlord". */
    private static final Pattern OF_ANOTHER = Pattern.compile("^\\S*\\s(of|at|von|des|der|bei)\\s(?!…)", Pattern.CASE_INSENSITIVE);
    /** Where a new thought begins, of which somebody else may be the subject. */
    private static final Pattern CLAUSE = Pattern.compile("[:;,–—]|(?<![\\p{L}])(after|as|when|while|on|amid|over|following|by|from|with|for|to|in|nach|wegen|weil|da|als|durch|von|mit|um|zu|vor)\\s", Pattern.CASE_INSENSITIVE);
    /** What may stand between there and "bankruptcy" while this company is meant; any other word is taken for a name. */
    private static final Set<String> ITS_OWN = Set.copyOf(List.of("""
            's a an the it its company airline retailer maker chipmaker carmaker automaker drugmaker lender firm group parent board management court
            file files filed filing seek seeks seeking sought enter enters entering face faces facing near nears consider considers considering weighs mulls explores prepares preparing plans planning
            warn warns warned warning flags cites raises raised possible potential looming imminent voluntary substantial doubt doubts risk risks fears missing missed debt loan loans interest new fresh
            says said may might could would will has have had is are was be reportedly just now officially and or into at of about ability continue sounds alarm avoid avoids races heads headed close closer under stock shares
            dem der den die das des ein eine einem einer eigenem eigener mögliche möglicher möglichen drohende drohender drohenden angekündigter antrag auf sorge angst furcht vor
            stellt stellte beantragt meldet meldete droht prüft erwägt plant eröffnet gericht amtsgericht vorstand unternehmen firma konzern gesellschaft hersteller
            muss will kann könnte hat ist wird jetzt nun offenbar doch auch schon kurz steht steuert rutscht geht vorläufiges vorläufige aktie
            """.strip().split("\\s+")));

    private HeadlineRules() {
    }

    static double weight(CauseKind kind) {
        return WEIGHTS.get(kind);
    }

    /** The same for a headline about this company, whose own name says nothing: what "Demo Bank shares" do is no matter of the banks. */
    public static Reading read(String headline, String company) {
        List<String> words = new ArrayList<>();
        for (String part : plain(company).split(" ")) if (!part.isEmpty() && !LEGAL_FORMS.contains(part)) words.add(Pattern.quote(part));
        if (headline == null || words.isEmpty()) return read(headline);
        // Headlines shorten a name from its end; its first word alone may be an ordinary one.
        boolean ordinary = words.size() > 1 && COMMON.contains(plain(company).split(" ")[0]);
        StringBuilder name = new StringBuilder("(?<![\\p{L}\\p{N}])").append(words.getFirst());
        for (int i = 1; i < words.size(); i++) name.append(i == 1 && ordinary ? "[\\s-]+" + words.get(i) : "(?:[\\s-]+" + words.get(i) + ")?");
        return read(Pattern.compile(name.append("(?![\\p{L}\\p{N}])").toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(headline).replaceAll("…"));
    }

    /** @param headline as it was published, or with "…" where it names the company */
    public static Reading read(String headline) {
        String text = headline == null ? "" : headline.strip().replace('’', '\'').replaceAll("\\s+", " ");
        if (text.isEmpty() || HeadlineWords.NOISE.matcher(text).find()) return NOTHING;
        // What a question asks nobody has said, except that "why is it falling?" says that it does.
        String said = QUESTION.matcher(text).replaceAll("");
        boolean falling = HeadlineWords.FALLING.matcher(said).find() || HeadlineWords.WHY.matcher(text).find();
        // Yesterday's good news is no reason for today's fall.
        if (!falling && HeadlineWords.RISING.matcher(said).find()) return NOTHING;
        // "Chip stocks tumble after a rival's weak outlook" is about the sector, whoever cut the outlook.
        Matcher sector = HeadlineWords.KINDS.get(CauseKind.SECTOR).matcher(text);
        boolean others = sector.find() && sector.start() < 25;
        boolean trouble = false;
        for (Map.Entry<CauseKind, Pattern> entry : HeadlineWords.KINDS.entrySet()) {
            CauseKind kind = entry.getKey();
            if (others && kind.reach() != CauseKind.Reach.PASSING && kind != CauseKind.POLITICS && kind != CauseKind.LEGAL) continue;
            // "Cuts price target" is an analyst's view, not the company's own outlook.
            if ((kind == CauseKind.GUIDANCE || kind == CauseKind.DIVIDEND_CUT) && HeadlineWords.PRICE_TARGET.matcher(text).find()) continue;
            Matcher found = entry.getValue().matcher(text);
            if (!found.find()) continue;
            // The weak outlook of a rival is not this company's own.
            boolean rival = HeadlineWords.RIVAL.matcher(text).find();
            if (kind.grave() && !(kind == CauseKind.INSOLVENCY ? ofItself(text, found) : text.contains("…") && !rival)) {
                trouble = !ASKED.matcher(text.substring(found.end())).find();
                continue;
            }
            if (rival && (kind == CauseKind.GUIDANCE || kind == CauseKind.EARNINGS)) kind = CauseKind.COMPETITION;
            return new Reading(kind, Math.min(1, weight(kind) + (falling ? 0.04 : 0)));
        }
        if (trouble) return TROUBLE;
        return new Reading(CauseKind.REPORT, falling ? NAMES_THE_FALL : HeadlineWords.NOTABLE.matcher(text).find() ? NOTABLE : PLAIN);
    }

    /**
     * Whether money trouble is this company's own. Customers, suppliers and rivals go bankrupt too, and nothing would be
     * worse than to warn of the wrong one: in doubt the headline is shown as it stands.
     */
    private static boolean ofItself(String text, Matcher trouble) {
        if (!text.contains("…") || HeadlineWords.THIRD.matcher(text).find()) return false;
        String before = text.substring(0, trouble.start()), after = text.substring(trouble.end());
        if (ASKED.matcher(after).find() || OF_ANOTHER.matcher(after).find()) return false;
        Matcher clause = CLAUSE.matcher(before);
        int from = before.lastIndexOf('…') + 1;
        while (clause.find()) from = Math.max(from, clause.end());
        for (String word : before.substring(from).toLowerCase(Locale.ROOT).split("[^\\p{L}']+")) if (!word.isEmpty() && !ITS_OWN.contains(word)) return false;
        return true;
    }

    /** Whether a headline names this company, as far as its name is distinctive enough to tell. */
    public static boolean names(String headline, String company) {
        String text = " " + plain(headline) + " ";
        String[] parts = plain(company).split(" ");
        StringBuilder start = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || LEGAL_FORMS.contains(part)) continue;
            start.append(start.isEmpty() ? "" : " ").append(part);
            if (start.length() >= 4 && !COMMON.contains(start.toString())) return text.contains(" " + start + " ") || text.contains(" " + start + "s ");
        }
        return !start.isEmpty() && text.contains(" " + start + " ");
    }

    private static final Set<String> LEGAL_FORMS = Set.of("inc", "corp", "corporation", "co", "company", "plc", "ltd", "limited", "ag",
            "se", "sa", "nv", "n", "v", "kgaa", "gmbh", "the", "group", "holding", "holdings", "class", "a", "registered", "shares", "dl", "o", "st", "on", "vz", "na", "eo");
    /** First words that many companies share. */
    private static final Set<String> COMMON = Set.of("american", "general", "united", "first", "international", "national", "deutsche", "global",
            "advanced", "applied", "digital", "energy", "north", "south", "west", "public", "standard", "royal", "best", "home", "data", "capital", "union", "texas", "southern",
            "norwegian", "live", "american international", "bank of", "bank", "real", "constellation", "consolidated", "universal", "delta", "target", "gap", "block", "match", "ball",
            // The invented companies of the demo mode.
            "demo");

    private static String plain(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}&]+", " ").strip();
    }
}
