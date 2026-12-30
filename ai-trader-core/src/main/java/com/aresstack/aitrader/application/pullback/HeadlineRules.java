package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseKind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    /** Law firms looking for clients after a fall, and lists of a hundred stocks; they explain nothing. */
    private static final Pattern NOISE = words("""
            shareholder alert|investor alert|class action (lawsuit )?(reminder|filed on behalf|alert|notice)|reminds (investors|shareholders)
            |encourages (investors|shareholders)|investors who (lost|suffered)|lead plaintiff|(rosen|pomerantz|levi & korsinsky|bragar|glancy|faruqi|kessler topaz|hagens berman|schall|robbins geller|bronstein|gross law)\\b.{0,40}(law|firm|llp|investor|class|announce|remind|lawsuit)
            |law (firm|offices).{0,60}(investigat|remind|announce|alert)|deadline (alert|reminder)|lost money (on|in)
            |technische analyse|chartanalyse|stocks to (watch|buy)|tops und flops|gewinner und verlierer|horoskop|original-research
            """);
    private static final Pattern RISING = words("""
            (aktien?|kurs|papiere?|titel).{0,30}(steigt|steigen|springt|springen|klettert|klettern|zieht an|ziehen an|legt zu|legen zu|haussier\\w*|auf rekordhoch)
            |(stock|shares).{0,30}(rise|rises|jump|jumps|surge|surges|soar|soars|gain|gains|rally|rallies|climb|climbs|pop|pops|higher|record high|upgraded)
            """);
    private static final Pattern FALLING = words("""
            (aktien?|kurs|papiere?|titel|anteilsschein\\w*).{0,50}(fällt|fallen|bricht|brechen|stürzt|stürzen|rutscht|rutschen|sackt|verliert|verlieren|gibt nach|geben nach|unter druck|sinkt|sinken|im minus|knickt|einbruch|kursrutsch|kurssturz|talfahrt|tiefer|schwach|abverkauf)
            |kursrutsch|kurssturz|kurseinbruch|ausverkauf
            |(stock|shares).{0,50}(fall|falls|falling|fell|drop|drops|dropped|plunge\\w*|slump\\w*|tumble\\w*|sink|sinks|sank|slide|slides|slid|crash\\w*|dive|dives|down|lower|sell[- ]?off|tank\\w*|sheds?|hit)
            |why .{0,60}(stock|shares).{0,30}(down|fall|drop|plung|slid|sink|tumbl)
            """);
    private static final Pattern PRICE_TARGET = words("price targets?|target price|\\bpt\\b|kursziele?s?|(senkt|kappt|kürzt|reduziert) .{0,40}\\bziel (für|auf)|auf .?(neutral|hold|sell|underweight|underperform|reduce|equal[- ]?weight)");

    /** From the narrowest to the widest: a court that stops a merger is about the merger. */
    private static final Map<CauseKind, Pattern> KINDS = new LinkedHashMap<>();
    private static final Map<CauseKind, Double> WEIGHTS = Map.ofEntries(
            Map.entry(CauseKind.CAPITAL, 0.95), Map.entry(CauseKind.GUIDANCE, 0.95), Map.entry(CauseKind.DEAL, 0.9),
            Map.entry(CauseKind.EARNINGS, 0.88), Map.entry(CauseKind.LEGAL, 0.82), Map.entry(CauseKind.DOWNGRADE, 0.8),
            Map.entry(CauseKind.MANAGEMENT, 0.72), Map.entry(CauseKind.POLITICS, 0.7), Map.entry(CauseKind.INSIDER, 0.45),
            Map.entry(CauseKind.SECTOR, 0.5), Map.entry(CauseKind.MARKET, 0.35));

    static {
        KINDS.put(CauseKind.CAPITAL, words("""
                kapitalerhöhung\\w*|bezugsrecht\\w*|junge aktien|neue(r|n)? aktien|wandelanleihen?|wandelschuldverschreibung\\w*|aktienplatzierung|platziert .{0,40}aktien|verwässer\\w*|platzierungsverfahren
                |((public|secondary|stock|share|equity|registered direct|underwritten|follow[- ]on|at[- ]the[- ]market|atm|direct) )+offering|(price[sd]?|pricing|announces?|launch\\w*|propos\\w*|upsize\\w*).{0,60}\\boffering
                |offering of .{0,40}(shares|stock|notes)|convertible (senior )?notes|capital (raise|increase)|raises? .{0,20}(million|billion|\\bmln|\\bbln).{0,40}(stock|share|equity)|dilut\\w+|(sells?|issu\\w+) new shares|private placement|block trade
                """));
        KINDS.put(CauseKind.DEAL, words("""
                (übernahme\\w*|fusion|zusammenschluss|verkauf der|verkauf des).{0,60}(geplatzt|platzt|gescheitert|scheitert|abgesagt|untersagt|vom tisch|abgelehnt|beendet|zurückgezogen|blockiert|abgeblasen|auf eis)
                |(platzt|scheitert|sagt|bläst|zieht|untersagt|blockiert|stoppt|lehnt).{0,60}(übernahme\\w*|fusion|zusammenschluss)
                |(merger|takeover|acquisition|buyout|buy-out|\\bbid\\b|deal talks|sale process|tie-up|\\bdeal\\b).{0,60}(terminat\\w*|collaps\\w*|call(s|ed)? off|scrap\\w*|abandon\\w*|fail\\w*|block\\w*|reject\\w*|withdr\\w*|fall(s|en)? (through|apart)|fell (through|apart)|drop(s|ped)?|off the table|at risk)
                |(terminat\\w*|collaps\\w*|call(s|ed)? off|scrap\\w*|abandon\\w*|block\\w*|reject\\w*|withdr\\w*|walk(s|ed)? away from|drop(s|ped)?).{0,60}(merger|takeover|acquisition|buyout|buy-out|\\bbid\\b|\\bdeal\\b|tie-up)
                """));
        KINDS.put(CauseKind.GUIDANCE, words("""
                gewinnwarnung|umsatzwarnung|(senkt|kappt|kürzt|reduziert|streicht|kassiert|schraubt|nimmt|dampft|stutzt|korrigiert|verfehlt).{0,60}(prognosen?|ausblick|jahresziele?|jahresprognose|gewinnziele?|umsatzziele?|erwartungen für|guidance)
                |(schwache[rsn]?|enttäuschende[rsn]?|trübe[rsn]?|vorsichtige[rsn]?|verhaltene[rsn]?|pessimistische[rsn]?|gesenkte[rsn]?|gekürzte[rsn]?|düstere[rsn]?).{0,20}(ausblick|prognose|jahresziel)
                |(ausblick|prognose|jahresziele?).{0,40}(enttäusch\\w*|unter (den )?erwartungen|gesenkt|gekürzt|gekappt|schwach|verfehlt|zurückgenommen|gestrichen|belastet)
                |profit warning|(warns?|warned|warning) (on|of|about|that).{0,50}(profit|sales|revenue|demand|margins?|earnings|results|outlook)
                |(cuts?|lower(s|ed)?|slash(es|ed)?|trims?|trimmed|reduc(es|ed)|withdr(aws?|ew)|pulls?|suspend(s|ed)?|scraps?|narrows?|misses).{0,50}(guidance|outlook|forecasts?|full[- ]year|fy ?\\d*|expectations for|(sales|revenue|profit|earnings|eps|delivery|margin) (view|targets?))
                |(weak|soft|disappointing|downbeat|gloomy|light|cautious|tepid|lackluster|lower|below[- ]consensus|underwhelming|conservative|dim|bleak).{0,30}(guidance|outlook|forecasts?)
                |(guidance|outlook|forecasts?).{0,40}(disappoint\\w*|miss(es|ed)?|below|falls? short|fell short|weigh\\w*|cut\\b|lowered|weak|trail\\w*|underwhelm\\w*)
                |(sees|expects|guides|forecasts?|projects) .{0,40}(below|under|short of).{0,30}(estimates?|expectations|consensus|street)
                """));
        KINDS.put(CauseKind.DOWNGRADE, words("""
                herabgestuft|herabstufung\\w*|(senkt|kappt|kürzt|reduziert|stutzt).{0,60}(\\bziel\\b|auf .?(neutral|halten|hold|sell|verkaufen|underweight|underperform|reduce|equal[- ]?weight|market[- ]?perform|sector[- ]?perform|untergewichten|reduzieren))|(\\bziel\\b).{0,20}(gesenkt|gekappt|gekürzt)|herunter ?gestuft|abgestuft|stuft .{0,50}(ab|herab|herunter)\\b|(senkt|kappt|kürzt|reduziert|stutzt).{0,40}(kursziele?|rating|einstufung|votum|empfehlung)|(kursziele?|rating).{0,30}(gesenkt|gekappt|reduziert|gekürzt|runter)
                |downgrad(e|es|ed|ing)\\b|(cuts?|lower(s|ed)?|trims?|trimmed|reduc(es|ed)|slash(es|ed)?).{0,60}(price targets?|target price|\\bpt\\b|rating)|(price targets?|rating|\\bpt\\b).{0,30}(cut|lowered|reduced|trimmed|slashed)
                |(to|at|with) .{0,3}(sell|underweight|underperform|reduce)\\b|(initiat|start|resum|reiterat)\\w* .{0,60}(underperform|sell|underweight|reduce)\\b|cut to (hold|neutral|sell|underweight|equal[- ]weight|market perform)
                """));
        KINDS.put(CauseKind.EARNINGS, words("""
                (nach|vor|mit|zu) .{0,20}\\bzahlen\\b|quartals(zahlen|bericht|ergebnis\\w*|gewinn|umsatz|verlust|bilanz)|halbjahreszahlen|jahreszahlen|geschäftszahlen|neunmonatszahlen|eckdaten|vorläufige zahlen|(q[1-4]|(ersten?|zweiten?|dritten?|vierten?) quartal|geschäftsjahr|1\\. halbjahr).{0,70}(gewinn|umsatz|ergebnis|zahlen|verlust|absatz|marge|auslieferungen)
                |(gewinn|umsatz|ergebnis|marge|absatz|ebit\\w*|auslieferungen|auftragseingang).{0,60}(bricht .{0,40}ein|brechen .{0,40}ein|sinkt|sinken|fällt|fallen|schrumpft|unter (den )?erwartungen|verfehl\\w*|rückgang|eingebrochen|gesunken|enttäusch\\w*|geringer|schwächer|halbiert)
                |(verfehlt|enttäuscht).{0,40}(erwartungen|analystenschätzungen|prognosen der analysten)
                |(q[1-4]|first[- ]quarter|second[- ]quarter|third[- ]quarter|fourth[- ]quarter|quarterly|half[- ]year|full[- ]year|fiscal|annual).{0,70}(results?|earnings|profits?|loss(es)?|revenues?|sales|eps|deliveries|bookings)
                |earnings (miss|beat|report|call|results?|preview|release|snapshot)|results? (miss|disappoint|fall short|top|beat)|(miss(es|ed)?|beats?|tops?|topped|falls? short of|fell short of|trail(s|ed)?).{0,50}(estimates?|expectations|consensus|eps|revenue|street|forecasts?)
                |reports? .{0,50}(results|earnings|net loss|net income|wider loss|lower profit)|(profits?|revenues?|sales|earnings|margins?|deliveries|orders|bookings) (fall|falls|fell|drop|drops|dropped|slump\\w*|slid\\w*|slide\\w*|declin\\w*|shr(ink|inks|ank)|miss(es|ed)?|plung\\w*|tumbl\\w*|weaken\\w*)
                |geschäftsergebnisse
                """));
        KINDS.put(CauseKind.MANAGEMENT, words("""
                (vorstandschef\\w*|finanzchef\\w*|konzernchef\\w*|firmenchef\\w*|\\bceo\\b|\\bcfo\\b|vorstandsvorsitzende\\w*|aufsichtsratschef\\w*|gründer\\w*|finanzvorstand).{0,70}(tritt (.{0,25} )?(zurück|ab\\b)|rücktritt|geht\\b|verlässt|abberufen|legt .{0,30}nieder|scheidet|hört auf|wirft hin|muss gehen|entlassen|gefeuert|zurückgetreten)
                |(rücktritt|abgang|abberufung|entlassung).{0,50}(vorstand\\w*|chef\\w*|\\bceo\\b|\\bcfo\\b)|wechsel in vorstand oder aufsichtsrat
                |(\\bceo\\b|\\bcfo\\b|\\bcoo\\b|chief (executive|financial|operating)|chairman|president|founder).{0,70}(resign\\w*|step(s|ping|ped)? down|depart\\w*|leav(es|ing)|left|exit\\w*|retir\\w*|oust\\w*|fired|replac\\w*|quit\\w*|dies|death|terminated|to go)
                |(resign\\w*|oust\\w*|fires|replaces|departure of|exit of).{0,50}(\\bceo\\b|\\bcfo\\b|chief (executive|financial))
                """));
        KINDS.put(CauseKind.INSIDER, words("""
                insider\\w*.{0,40}(verkauf\\w*|verkäufe\\w*|trennen|stoßen .{0,20}ab)|(vorstand\\w*|aufsichtsrat\\w*|gründer\\w*|großaktionär\\w*|ankeraktionär\\w*).{0,60}(verkauft|verkaufen|trennt sich|stößt .{0,30}ab).{0,40}(aktien|anteile|paket)
                |insiders? .{0,20}(sell(s|ing)?|sales?|sold|dump\\w*|unload\\w*)|(\\bceo\\b|\\bcfo\\b|director|executive|chairman|founder|major shareholder|top holder).{0,50}(sells|sold|unload\\w*|dump\\w*|cuts stake|sells stake).{0,40}(shares|stock|stake)
                """));
        KINDS.put(CauseKind.LEGAL, words("""
                (sammel|patent|kartell|schadenersatz|schadensersatz|milliarden|verbraucher)?klagen?\\b|verklagt|kartell\\w*|ermittl\\w*|ermittelt|razzia|durchsuchung\\w*|staatsanwalt\\w*|bafin|aufsichtsbehörde\\w*|finanzaufsicht|strafzahlung\\w*|geldstrafe|bußgeld\\w*|gericht\\w*|urteil\\w*|rückruf\\w*|(zulassung|genehmigung).{0,40}(verweigert|abgelehnt|verzögert|entzogen|gestoppt)|betrug\\w*|bilanzfälschung|bilanzskandal|patentstreit|rechtsstreit|untersuchung (gegen|der behörde|wegen|eingeleitet)|testat|abschlüsse nicht mehr verlässlich|studie .{0,40}(scheitert|gescheitert|abgebrochen|verfehlt)
                |lawsuits?|\\bsue[sd]?\\b|litigation|antitrust|investigat\\w*|\\bprobes?\\b|subpoena\\w*|\\bdoj\\b|justice department|\\bftc\\b|sec (charges|probe|investigat\\w*|inquiry)|fda .{0,40}(reject\\w*|warn\\w*|hold|declin\\w*|delay\\w*|refus\\w*|panel|against|concerns?)|complete response letter|clinical hold|recalls?|recalled|\\bfine[sd]?\\b|penalt(y|ies)|settle[sd]? (with|charges|claims|lawsuit)|settlement|\\bfraud\\w*|regulators?|indict\\w*|court|jury|verdict|patent (ruling|loss|infring\\w*|suit)|\\bnhtsa\\b|\\bfaa\\b|\\bcfpb\\b|restat(e|es|ed|ement)|accounting (irregularit\\w*|errors?|issues?|probe)|delist\\w*|(trial|study|drug|phase [123]\\w*) .{0,50}(fail\\w*|halt\\w*|miss\\w*|disappoint\\w*)|failed (trial|study)|data breach|cyberattack|safety concerns?
                """));
        KINDS.put(CauseKind.POLITICS, words("""
                \\bzoll\\b|\\bzölle\\w*|strafz[oö]ll\\w*|zollstreit|handelsstreit|handelskrieg|sanktion\\w*|export(beschränkung\\w*|kontroll\\w*|verbot\\w*|stopp)|embargo|weiße[sn]? haus|trump\\w*|bundesregierung|eu-kommission|brüssel|subvention\\w*|förderung.{0,30}(gestrichen|gekürzt|endet)|regierung\\w*.{0,40}(verbiet\\w*|kürzt|streicht|plant|beschließt)|preisdeckel|übergewinnsteuer|sondersteuer
                |tariffs?|trade war|sanctions?|export (curbs?|controls?|bans?|restrictions?|licen[sc]e)|white house|executive order|import dut(y|ies)|beijing|(china|chinese|u\\.?s\\.?) .{0,30}(bans?|curbs?|restrict\\w*|blocks?)|(medicare|medicaid) .{0,40}(cuts?|rates?|changes?|proposal)|drug pric(e|es|ing)|price caps?|windfall tax|tax credits?|subsid(y|ies)|government shutdown|congress|senate bill
                """));
        KINDS.put(CauseKind.SECTOR, words("""
                (chip|halbleiter|bank|software|auto|autobauer|pharma|biotech|solar|energie|öl|tech|technologie|immobilien|versorger|luftfahrt|rüstungs|stahl|chemie|einzelhandels|luxus|versicherungs|cannabis|krypto|ki)-?(werte|aktien|titel|sektor|branche).{0,60}(unter druck|fallen|fällt|geben nach|gibt nach|rutsch\\w*|brechen ein|bricht ein|verlieren|verliert|leiden|leidet|schwach|schwäche|abverkauf|ausverkauf|im minus)|branche\\w* .{0,40}(unter druck|leidet|schwächelt)|sektorrotation
                |(chip|chipmaker|semiconductor|bank|software|airline|retail\\w*|biotech|energy|oil|tech|ev|solar|auto|automaker|pharma|homebuilder|insurer|casino|cruise|crypto|ai|defense|utility|health insurer)s?( stocks| shares| sector|s) .{0,50}(fall\\w*|fell|drop\\w*|slid\\w*|slump\\w*|tumbl\\w*|sink\\w*|sank|sell[- ]?off|retreat\\w*|declin\\w*|under pressure|weigh\\w*|lower|down)|sector[- ]wide|in sympathy|drag(s|ged)? down (peers|rivals)|(peers|rivals) (fall|drop|slide|tumble)
                """));
        KINDS.put(CauseKind.MARKET, words("""
                (\\bdax\\b|mdax|wall street|us-börsen|börsen?\\b|aktienmärkte|aktienmarkt|nasdaq|\\bdow\\b|s&p 500|anleger).{0,60}(fällt|fallen|rutsch\\w*|bricht|brechen|gibt nach|geben nach|im minus|unter druck|schwach|verluste\\w*|nervös|fliehen|tiefer|ausverkauf)
                |(stocks|wall street|nasdaq|s&p 500|\\bdow\\b|u\\.?s\\.? stocks|stock market|markets|futures) .{0,40}(fall|falls|fell|drop\\w*|slid\\w*|slump\\w*|tumbl\\w*|sink\\w*|sank|sell[- ]?off|plung\\w*|retreat\\w*|close lower|end lower|lower)
                """));
    }

    private HeadlineRules() {
    }

    private static Pattern words(String pattern) {
        // The patterns are laid out over several lines for reading; line breaks carry no meaning.
        return Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + pattern.replaceAll("\\R\\s*", "") + ")", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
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

    public static Reading read(String headline) {
        String text = headline == null ? "" : headline.strip().replace('’', '\'').replaceAll("\\s+", " ");
        if (text.isEmpty() || NOISE.matcher(text).find()) return NOTHING;
        boolean falling = FALLING.matcher(text).find();
        // Yesterday's good news is no reason for today's fall.
        if (!falling && RISING.matcher(text).find()) return NOTHING;
        // "Chip stocks tumble after a rival's weak outlook" is about the sector, whoever cut the outlook.
        Matcher sector = KINDS.get(CauseKind.SECTOR).matcher(text);
        boolean others = sector.find() && sector.start() < 25;
        for (Map.Entry<CauseKind, Pattern> entry : KINDS.entrySet()) {
            if (others && entry.getKey().reach() != CauseKind.Reach.PASSING && entry.getKey() != CauseKind.POLITICS && entry.getKey() != CauseKind.LEGAL) continue;
            // "Cuts price target" is an analyst's view, not the company's own outlook.
            if (entry.getKey() == CauseKind.GUIDANCE && PRICE_TARGET.matcher(text).find()) continue;
            if (entry.getValue().matcher(text).find()) return new Reading(entry.getKey(), Math.min(1, WEIGHTS.get(entry.getKey()) + (falling ? 0.04 : 0)));
        }
        return new Reading(CauseKind.REPORT, falling ? 0.45 : 0.2);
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

    private static final java.util.Set<String> LEGAL_FORMS = java.util.Set.of("inc", "corp", "corporation", "co", "company", "plc", "ltd", "limited", "ag",
            "se", "sa", "nv", "n", "v", "kgaa", "gmbh", "the", "group", "holding", "holdings", "class", "a", "registered", "shares", "dl", "o", "st", "on", "vz", "na", "eo");
    /** First words that many companies share. */
    private static final java.util.Set<String> COMMON = java.util.Set.of("american", "general", "united", "first", "international", "national", "deutsche", "global",
            "advanced", "applied", "digital", "energy", "north", "south", "west", "public", "standard", "royal", "best", "home", "data", "capital", "union", "texas", "southern",
            "norwegian", "live", "american international", "bank of", "bank", "real", "constellation", "consolidated", "universal", "delta", "target", "gap", "block", "match", "ball",
            // The invented companies of the demo mode.
            "demo");

    private static String plain(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}&]+", " ").strip();
    }
}
