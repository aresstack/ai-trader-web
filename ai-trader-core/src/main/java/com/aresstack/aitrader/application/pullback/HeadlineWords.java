package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseKind;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The wording in which German and English financial news speak of the reasons for a fall. Only words stand here;
 * what follows from them decides {@link HeadlineRules}. A company's own name reaches these patterns as "…".
 */
final class HeadlineWords {
    /** Law firms looking for clients after a fall, funds that report their holdings, and lists of a hundred stocks; they explain nothing. */
    static final Pattern NOISE = words("""
            shareholder alert|investor alert|class action (lawsuit )?(reminder|filed on behalf|alert|notice)|reminds (investors|shareholders)
            |encourages (investors|shareholders)|investors who (lost|suffered)|lead plaintiff|(rosen|pomerantz|levi & korsinsky|bragar|glancy|faruqi|kessler topaz|hagens berman|schall|robbins geller|bronstein|gross law)\\b.{0,40}(law|firm|llp|investor|class|announce|remind|lawsuit)
            |law (firm|offices).{0,60}(investigat|remind|announce|alert)|deadline (alert|reminder)|lost money (on|in)
            |(llc|l\\.p\\.|advisors?|advisory|wealth|asset management|capital management|investment management|retirement system|pension fund)\\b.{0,40}\\b(acquires|buys|sells|sold|purchases|trims|boosts|raises|lowers|cuts|reduces|increases|decreases|grows|has|holds|takes|invests)\\b.{0,60}\\b(shares|stake|position|holdings?)
            |(shares|stake|position|holdings) (in|of) .{0,60}\\b(sold|bought|acquired|purchased|lifted|boosted|trimmed|cut|raised|lowered|decreased|increased|reduced) by (?!.{0,20}\\b(ceo|cfo|director|insider|chairman|founder|president|officer|executive))
            |technische analyse|chartanalyse|stocks to (watch|buy)|tops und flops|gewinner und verlierer|horoskop|original-research
            """);
    static final Pattern RISING = words("""
            (aktien?|kurs|papiere?|titel).{0,30}(steigt|steigen|springt|springen|klettert|klettern|zieht an|ziehen an|legt zu|legen zu|haussier\\w*|auf rekordhoch)
            |(stock|shares).{0,30}(rise|rises|jump|jumps|surge|surges|soar|soars|gain|gains|rally|rallies|climb|climbs|pop|pops|higher|record high|upgraded)
            """);
    private static final String DOWN = """
            fällt|fallen|stürzt|stürzen|bricht|brechen|rutscht|rutschen|sackt|sacken|knickt|crasht|taumelt|gibt nach|geben nach|unter druck
            |falls?|falling|fell|drops?|dropped|dropping|sinks?|sinking|sank|slides?|sliding|slid|slips?|slipped|dips?|dipped|slump\\w*|tumbl\\w*|plung\\w*|plummet\\w*|crash\\w*|crater\\w*|nosediv\\w*|dives?|dived|tank(s|ed|ing)|flop\\w*|skid\\w*
            """;
    static final Pattern FALLING = words("(aktien?|kurs|papiere?|titel|anteilsschein\\w*|stock|shares).{0,50}(" + DOWN + """
            |verliert|verlieren|sinkt|sinken|im minus|einbruch|kursrutsch|kurssturz|absturz|totalabsturz|talfahrt|tiefer|schwach|abverkauf|down|lower|sell[- ]?off|sheds?|hit(?! .{0,15}high)|hammered|slammed|battered|crushed|torched|obliterated)
            |kursrutsch|kurssturz|kurseinbruch|ausverkauf|talfahrt|schlusslicht|tiefste[nr]? stand|jahrestief|rekordtief|… .{0,20}ins minus|enttäuscht .{0,20}(börse|anleger|investoren|wall street)|disappoints? (investors|wall street)
            |… ((inc|corp|corporation|plc|ag|se|group|co)\\b\\.? )?(\\([^)]*\\) )?(verliert \\d|verlieren \\d|loses? \\d|lost \\d|down \\d|""" + DOWN + ")");
    /** A question that promises the reason of a fall; any other question says nothing. */
    static final Pattern WHY = words("(why|what('s| is| went| happened)|warum|wieso|weshalb|darum|was ist|was steckt) .{0,80}(" + DOWN + "|down|lower|verliert)");
    static final Pattern PRICE_TARGET = words("price targets?|target price|\\bpt\\b|kursziele?s?|(senkt|kappt|kürzt|reduziert) .{0,40}\\bziel (für|auf)|auf .?(neutral|hold|sell|underweight|underperform|reduce|equal[- ]?weight)");

    /** A report of one of the others in the same trade: "after rival's weak outlook", "nach Gewinnwarnung des Konkurrenten". */
    static final Pattern RIVAL = words("""
            (des|eines|vom|von|beim|bei) ([\\p{L}-]+ )?(konkurrent|rivale|wettbewerber|mitbewerber|branchenkolleg)\\w*\\b(?! …)|(konkurrent|rivale|wettbewerber|mitbewerber)\\w*\\b(?! …) .{0,30}(senkt|warnt|verfehlt|enttäuscht|kappt|kürzt)
            |(after|as|on|amid|following) ([\\w$-]+ ){0,2}(rival|competitor|peer)\\b(?! (…|bid|bidder|offer|suitor))|(from|at) ([\\w-]+ )?(rival|competitor|peer)\\b(?! …)
            """);
    /** Somebody a company does business with or has a share in; followed by the name it is what the company itself is: "Zulieferer …". */
    static final Pattern THIRD = words("""
            (großkunde|kunde|abnehmer|auftraggeber|zulieferer|lieferant|partner|mieter|tochter|beteiligung|schuldner|kreditnehmer|händler|konkurrent|rivale|wettbewerber|mitbewerber)\\w*(?! …)
            |(customer|client|supplier|vendor|partner|tenant|subsidiary|subsidiaries|unit|borrower|distributor|dealer|rival|competitor|peer|affiliate|joint venture)s?\\b(?! …)|exposure to
            """);

    /** Reports that tell of something weighty without a kind of their own; the headline is shown as it stands. */
    static final Pattern NOTABLE = words("wesentlicher vertrag beendet|vorzeitige fälligkeit|kosten für umbau oder schließung|nicht registrierter verkauf von aktien|wechsel des abschlussprüfers|kontrollwechsel");

    /** Everything a price falls for, from the narrowest wording to the widest: a court that stops a merger is about the merger. */
    static final Map<CauseKind, Pattern> KINDS;

    static {
        Map<CauseKind, Pattern> kinds = new LinkedHashMap<>();
        kinds.put(CauseKind.INSOLVENCY, words("""
                insolven\\w*|gläubigerschutz\\w*|zahlungsunfähig\\w*|überschuldet|(?<=-)pleite\\b|pleite(antrag|gefahr|angst)|(ist|geht|gehen|vor der|droht( die)?) pleite|pleite (von|bei|des|der)|starug\\w*|schuldenschnitt|liquiditäts(engpass|krise|not)\\w*|geht .{0,25}\\bgeld aus
                |bankrupt\\w*|chapter (7|11|15)\\b|creditor protection|going[- ]concern|receivership|(miss(es|ed)?|skips?|skipped) .{0,20}(interest|debt|bond|loan|coupon) payments?|defaults? on|in default|(stay|staying|remain) in business|(run|runs|running) out of (cash|money)|(cash|liquidity) crunch|(breach\\w*|violat\\w*) .{0,25}covenants?|debt restructuring
                """));
        kinds.put(CauseKind.SHORT_SELLER, words("""
                leerverk[aä]uf\\w*|short[- ]?(seller|attacke|angriff|bericht|wette|quote)\\w*
                |short[- ]?sell(er|ers|er's|ing firm)\\b|short[- ]report|(takes?|took|disclos\\w+|reveal\\w*|announc\\w*|has|holds?|bets?).{0,20}short (position|bet)|shorted (a |the )?(stock|shares)|shorted by
                |(hindenburg|gotham city|citron|viceroy|grizzly|culper|fuzzy panda|spruce point|kerrisdale|wolfpack|iceberg|blue orca|morpheus|scorpion|bleecker street|ningi|j capital)( research| capital| report)|muddy waters|hindenburg (says|bets|targets|alleges|accuses|shorts)
                """));
        kinds.put(CauseKind.ACCOUNTS, words("""
                bilanz-?(skandal|fälschung|betrug|manipulation|schock|fehler|problem|unregelmäßigkeit)\\w*|(zweifel|unregelmäßigkeit\\w*|fehler\\w*|verdacht|ungereimtheit\\w*).{0,40}(bilanz\\w*|buchhaltung|buchführung|bücher\\w*|abschl[uü]ss\\w*)
                |(bilanz|jahresabschluss|konzernabschluss|abschlüsse?|geschäftsbericht|jahresbericht).{0,40}(falsch|fehlerhaft|korrigier\\w*|nicht mehr verlässlich|verschoben|verspätet|verzöger\\w*)|(verschiebt|verzögert).{0,40}(jahresabschluss|konzernabschluss|geschäftsbericht|jahresbericht|quartalsbericht|bilanz\\w*|jahreszahlen|quartalszahlen)
                |\\btestat\\w*|wirtschaftsprüfer.{0,50}(verweiger\\w*|kündig\\w*|nieder\\b|zweifel\\w*|zurück\\b|wirft)|sonderprüfung
                |restat(e|es|ed|ing|ement\\w*)\\b|accounting (irregularit\\w*|errors?|issues?|problems?|fraud|scandal|grift|concerns?|questions?|practices)|material weakness(es)?|channel stuffing|cook\\w* .{0,10}books|(delay\\w*|postpon\\w*|late with|fail\\w* to file|unable to file).{0,30}\\b(annual (report|filing)|quarterly (report|filing)|10-?[kq]\\b)|(annual|quarterly) (report|filing) (delay\\w*|postpon\\w*)
                |(auditor|accountant|deloitte|kpmg|ernst & young|\\bpwc\\b|\\bbdo\\b|grant thornton).{0,40}(resign\\w*|quit\\w*|walk\\w* away|steps? down|raises? doubts?|withdraw\\w*)|(resignation|departure) of .{0,20}auditor
                """));
        kinds.put(CauseKind.CAPITAL, words("""
                kapitalerhöhung\\w*|bezugsrecht\\w*|junge aktien|neue(r|n)? aktien|wandelanleihen?|wandelschuldverschreibung\\w*|aktienplatzierung|(?<!aktionär )(?<!investor )platziert .{0,40}aktien|verwässer\\w*|platzierungsverfahren
                |((public|secondary|stock|share|equity|registered direct|underwritten|follow[- ]on|at[- ]the[- ]market|atm|direct) )+offering|(price[sd]?|pricing|announces?|launch\\w*|propos\\w*|upsize\\w*).{0,60}\\boffering
                |offering of .{0,40}(shares|stock|notes)|convertible (senior )?notes|capital (raise|raising|increase)|rights (issue|offering)|cash call|equity (raise|raising)|raises? .{0,20}(million|billion|\\bmln|\\bbln).{0,40}(stock|share|equity)|dilut\\w+|(sells?|issu\\w+) new shares|private placement|block trade
                """));
        kinds.put(CauseKind.ORDER_LOST, words("""
                verliert ((den|einen|seinen|ihren|wichtig\\w*|größt\\w*|groß\\w*|mehrere|weitere|bedeutend\\w*|milliardenschwer\\w*) ){0,4}([\\p{L}\\p{N}&]+-)?(großauftrag|auftrag|aufträge|großkunde\\w*|kunde\\w*|vertrag|verträge|liefervertrag|rahmenvertrag)\\b
                |((groß|liefer|rahmen|rüstungs|milliarden)?(auftrag|aufträge|vertrag|verträge)|bestellung\\w*|großkunde\\w*).{0,40}(verloren|gekündigt|storniert\\w*|geplatzt|entzogen|weggebrochen|abgesprungen|springt ab|zurückgezogen)|(storniert|kündigt|streicht|entzieht).{0,40}(auftrag|aufträge|bestellung\\w*|liefervertrag|rahmenvertrag|vertrag|verträge)\\b(?!.{0,40}\\ban\\b)
                |(verlust|wegfall|ausfall|absprung) (des|eines|von|seines|ihres) .{0,30}(auftrags|großkunden|kunden|vertrags)\\b|auftragsstornierung\\w*|(groß)?kunde\\w* .{0,40}(springt ab|kündigt(?!.{0,40}\\ban\\b)|wandert ab|insolvent|insolvenz|pleite)
                |(los(es|e|ing|t)|loss of) (?!\\d|ground|steam|value|momentum)((?!(after|as|on|amid|despite|following|before|over|when|while|with|and)\\b)[\\w$'&…-]+([.,]\\d+)* ){0,5}(contracts?|customers?|clients?|orders?|accounts?)\\b(?! (rate|growth))|(contract|customer|client|order|account) (loss|losses|cancel\\w*|terminat\\w*|defect\\w*|departures?)\\b
                |(cancel\\w*|terminat\\w*|scrap\\w*|pull(s|ed)|axe[sd]?|rescind\\w*|slash\\w*|cuts?) ((?!(after|as|on|amid|despite|following|before|over|when|while|with|and)\\b)[\\w$'&…-]+([.,]\\d+)* ){0,5}(contracts?|orders|supply (deal|agreement|pact)|purchase agreement)\\b|(customer|client|tenant)s?\\b.{0,40}\\b(exits?|leav(es|ing)|terminat\\w*|cancel\\w*|walks? away|switch\\w*|defect\\w*|break clause|bankrupt\\w*|chapter 11|insolven\\w*)
                """));
        kinds.put(CauseKind.DEAL, words("""
                (übernahme\\w*|fusion|zusammenschluss|verkauf der|verkauf des).{0,60}(geplatzt|platzt|gescheitert|scheitert|abgesagt|untersagt|vom tisch|abgelehnt|beendet|zurückgezogen|blockiert|abgeblasen|auf eis)
                |(platzt|scheitert|sagt|bläst|zieht|untersagt|blockiert|stoppt|lehnt).{0,60}(übernahme\\w*|fusion|zusammenschluss)
                |(merger|takeover|acquisition|buyout|buy-out|\\bbid\\b|deal talks|sale process|tie-up|\\bdeal\\b).{0,60}(terminat\\w*|collaps\\w*|call(s|ed)? off|scrap\\w*|abandon\\w*|fail\\w*|block\\w*|reject\\w*|withdr\\w*|fall(s|en)? (through|apart)|fell (through|apart)|drop(s|ped)?|off the table|at risk)
                |(terminat\\w*|collaps\\w*|call(s|ed)? off|scrap\\w*|abandon\\w*|block\\w*|reject\\w*|withdr\\w*|walk(s|ed)? away from|drop(s|ped)?).{0,60}(merger|takeover|acquisition|buyout|buy-out|\\bbid\\b|\\bdeal\\b|tie-up)
                """));
        kinds.put(CauseKind.DRUG, words("""
                (studie\\w*|wirkstoff\\w*|medikament\\w*|impfstoff\\w*|arznei\\w*|präparat\\w*|hoffnungsträger\\w*|phase[- ](1|2|3|i|ii|iii)\\b).{0,60}(scheiter\\w*|gescheitert|fehlschlag\\w*|fehlgeschlagen|abgebrochen|verfehl\\w*|enttäusch\\w*|rückschlag\\w*|gestoppt|eingestellt|ohne wirkung|nebenwirkung\\w*|todesf[aä]ll\\w*)|(rückschlag|stoppt|bricht|beendet).{0,40}(studie\\w*|wirkstoff\\w*|medikament\\w*|impfstoff\\w*|arznei\\w*|präparat\\w*)
                |(zulassung|zulassungsantrag|arzneimittelbehörde|\\bfda\\b|\\bema\\b).{0,50}(verweiger\\w*|abgelehnt|lehnt|verzöger\\w*|entzogen|gestoppt|versagt|verlangt|fordert)|(verweigert|lehnt).{0,40}zulassung
                |\\bfda\\b.{0,40}(reject\\w*|hold|declin\\w*|delay\\w*|refus\\w*|panel|against|concerns?)|complete response letter|clinical hold|(trial(?! (over|date|judge|court|against))|clinical|study|drug(?! (sales|makers?|stores?|pric\\w*|stocks?|distribut\\w*|wholesal\\w*))|vaccine(?! sales)|therapy|treatment|pill|phase (1|2|3|i|ii|iii)\\w*)\\b.{0,60}(fail\\w*|halt\\w*|miss(es|ed)?\\b|disappoint\\w*|underwhelm\\w*|falls? short|fell short|setback|discontinu\\w*|paus(es|ed)|side effects?|deaths?|inferior)
                |(fail\\w*|disappoint\\w*|halt\\w*|discontinu\\w*|setback|paus(es|ed)|side effects?).{0,40}\\b(trial(?! (over|date|judge|court|against))|study|drug(?! (sales|makers?|stores?|pric\\w*|stocks?))|vaccine|clinical|pill|therapy|phase (1|2|3|i|ii|iii)\\w*)\\b
                """));
        kinds.put(CauseKind.GUIDANCE, words("""
                gewinnwarnung|umsatzwarnung|(senkt|kappt|kürzt|reduziert|streicht|kassiert|schraubt|nimmt|dampft|stutzt|korrigiert|verfehlt).{0,60}(prognosen?|ausblick|jahresziele?|jahresprognose|gewinnziele?|umsatzziele?|erwartungen für|guidance)
                |(schwache[rsn]?|enttäuschende[rsn]?|trübe[rsn]?|vorsichtige[rsn]?|verhaltene[rsn]?|pessimistische[rsn]?|gesenkte[rsn]?|gekürzte[rsn]?|düstere[rsn]?).{0,20}(ausblick|prognose|jahresziel)
                |(ausblick|prognose|jahresziele?).{0,40}(enttäusch\\w*|unter (den )?erwartungen|gesenkt|gekürzt|gekappt|schwach|verfehlt|zurückgenommen|gestrichen|belastet)
                |profit warning|(warns?|warned|warning) (on|of|about|that).{0,50}(profit|sales|revenue|demand|margins?|earnings|results|outlook|loss(es)?\\b)
                |(cuts?|cutting|lower(s|ed)?|slash(es|ed|ing)?|trims?|trimmed|reduc(es|ed)|withdr(aws?|ew)|pulls?|suspend(s|ed)?|scraps?|narrows?|misses).{0,50}(guidance|outlook|forecasts?|full[- ]year|fy ?\\d*|expectations for|(annual|financial|(medium|mid|long)[- ]term|20\\d\\d) (targets?|goals?)|(sales|revenue|profit|earnings|eps|delivery|margin) (view|targets?))
                |(weak|soft|sluggish|muted|poor|dismal|disappointing|downbeat|gloomy|light|cautious|tepid|lackluster|lower|below[- ]consensus|underwhelming|conservative|dim|bleak).{0,30}(guidance|outlook|forecasts?)
                |(guidance|outlook|forecasts?).{0,40}(disappoint\\w*|miss(es|ed)?|below|falls? short|fell short|weigh\\w*|cut\\b|lowered|weak|trail\\w*|underwhelm\\w*)
                |(sees|expects|guides|forecasts?|projects) .{0,40}(below|under|short of).{0,30}(estimates?|expectations|consensus|street)
                """));
        kinds.put(CauseKind.DIVIDEND_CUT, words("""
                dividenden?(kürzung|ausfall|streichung|stopp)\\w*|nulldividende|(streicht|kürzt|senkt|halbiert|kappt|reduziert|stutzt|stoppt|verzichtet|gestrichene|gekürzte|geringere|niedrigere|keine).{0,40}\\bdividenden?\\b|setzt .{0,25}\\bdividende .{0,20}\\baus\\b|\\bdividenden?\\b.{0,40}(gestrichen|gekürzt|gesenkt|halbiert|ausgesetzt|gekappt|entfällt|fällt aus|fällt weg|streich\\w*|kürz\\w*)
                |(cuts?|cutting|slash\\w*|reduc(es|ed|ing)|suspend\\w*|halv(e|es|ed|ing)|eliminat\\w*|omit\\w*|scrap\\w*|lower(s|ed|ing)|axe[sd]?|trim(s|med|ming)?|paus(es|ed|ing)|skip(s|ped|ping)?) ((?!(protect|preserv|keep|maintain|rais|hik|increas|boost|confirm|declar|pay|hold|sav|fund|after|as|on|amid|despite|following|before|while|but|yet|ex)\\w*\\b)[\\w$%'&…-]+ ){0,4}(dividends?|payout)\\b(?! (stocks?|aristocrats?|kings?|yields?|etfs?|investors?|payers?|growth))
                |(?<!ex-)\\b(dividend|payout)\\b.{0,20}(\\bcuts?\\b|slashed|reduction|reduced|suspen\\w*|halved|eliminat\\w*|lowered|axed|scrapped)
                """));
        kinds.put(CauseKind.DOWNGRADE, words("""
                herabgestuft|herabstufung\\w*|(senkt|kappt|kürzt|reduziert|stutzt).{0,60}(\\bziel\\b|auf .?(neutral|halten|hold|sell|verkaufen|underweight|underperform|reduce|equal[- ]?weight|market[- ]?perform|sector[- ]?perform|untergewichten|reduzieren))|(\\bziel\\b).{0,20}(gesenkt|gekappt|gekürzt)|herunter ?gestuft|abgestuft|stuft .{0,50}(ab|herab|herunter)\\b|(senkt|kappt|kürzt|reduziert|stutzt).{0,40}(kursziele?|rating|einstufung|votum|empfehlung)|(kursziele?|rating).{0,30}(gesenkt|gekappt|reduziert|gekürzt|runter)
                |downgrad(e|es|ed|ing)\\b|(cuts?|lower(s|ed)?|trims?|trimmed|reduc(es|ed)|slash(es|ed)?).{0,60}(price targets?|target price|\\bpt\\b|rating)|(price targets?|rating|\\bpt\\b).{0,30}(cut|lowered|reduced|trimmed|slashed)
                |(to|at|with) .?(sell|underweight|underperform|reduce)\\b.?( (from|at|by|on|after|rating)\\b|[,;:.(–—-]|$)|(initiat|start|resum|reiterat)\\w* .{0,60}(underperform|sell|underweight|reduce)\\b|cut to (hold|neutral|sell|underweight|equal[- ]weight|market perform)
                """));
        kinds.put(CauseKind.INDEX_EXIT, words("""
                (abstieg|ausschluss|rauswurf|herausnahme|abschied) .{0,20}(dax|index|s&p|nasdaq|\\bdow\\b|stoxx)|((fliegt|steigt|fällt|scheidet|muss|raus) .{0,15}aus (dem|der)|(verlässt|muss) .{0,15}den) (\\p{L}?dax|tecdax|leitindex|s&p ?500|nasdaq[- ]?100|dow jones|(euro ?)?stoxx|index)\\b
                |(remov\\w*|drop\\w*|delet\\w*|exclu\\w*|kick\\w*|boot\\w*|exit\\w*|leav\\w*).{0,40}(from|out of) (the )?(s&p ?\\d*|nasdaq[- ]?100|\\bdow\\b|russell|msci|ftse|index)|replac\\w* (… )?in (the )?(s&p|nasdaq|dow)|index (removal|deletion|exclusion)
                """));
        kinds.put(CauseKind.EARNINGS, words("""
                (nach|vor|mit|zu) .{0,20}\\bzahlen\\b|quartals(zahlen|bericht|ergebnis\\w*|gewinn|umsatz|verlust|bilanz)|halbjahreszahlen|jahreszahlen|geschäftszahlen|neunmonatszahlen|eckdaten|vorläufige zahlen|(q[1-4]|(ersten?|zweiten?|dritten?|vierten?) quartal|geschäftsjahr|1\\. halbjahr).{0,70}(gewinn|umsatz|ergebnis|zahlen|verlust|absatz|marge|auslieferungen)
                |(gewinn|umsatz|ergebnis|marge|absatz|ebit\\w*|auslieferungen|auftragseingang).{0,60}(bricht .{0,40}ein|brechen .{0,40}ein|sinkt|sinken|fällt|fallen|schrumpft|unter (den )?erwartungen|verfehl\\w*|rückgang|eingebrochen|gesunken|enttäusch\\w*|geringer|schwächer|halbiert)
                |(verfehlt|enttäuscht).{0,40}(erwartungen|analystenschätzungen|prognosen der analysten)
                |(q[1-4]|first[- ]quarter|second[- ]quarter|third[- ]quarter|fourth[- ]quarter|quarterly|half[- ]year|full[- ]year|fiscal|annual|holiday).{0,70}(results?|earnings|profits?|loss(es)?|revenues?|sales|eps|deliveries|bookings|\\bmiss\\b)
                |earnings (miss|beat|report|call|results?|preview|release|snapshot)|results? (miss|disappoint|fall short|top|beat)|(miss(es|ed)?|beats?|tops?|topped|falls? short of|fell short of|trail(s|ed)?).{0,50}(estimates?|expectations|consensus|eps|revenue|street|forecasts?)
                |reports? .{0,50}(results|earnings|net loss|net income|wider loss|lower profit)|(profits?|revenues?|sales|earnings|margins?|deliveries|orders|bookings) (fall|falls|fell|drop|drops|dropped|slump\\w*|slid\\w*|slide\\w*|declin\\w*|shr(ink|inks|ank)|miss(es|ed)?|plung\\w*|tumbl\\w*|weaken\\w*)
                |geschäftsergebnisse|trotz .{0,30}(zahlen|gewinn\\w*|umsatz\\w*|rekord\\w*|quartal\\w*)|(despite|after|following|on) (?!.{0,30}\\b(trial|study|clinical|phase|test|election|vote|auction)).{0,30}\\b(results|earnings)\\b
                """));
        kinds.put(CauseKind.WRITE_DOWN, words("""
                (firmenwert|wert|sonder|milliarden|goodwill-?)?abschreibung\\w*|wertberichtigung\\w*|wertminderung\\w*|schreibt .{0,50}(million\\w*|milliarde\\w*|\\bmrd\\b|\\bmio\\b|firmenwert\\w*|beteiligung\\w*).{0,20}\\bab\\b
                |write-?(down|off)s?\\b|writ(es|ing) (down|off)|wrote (down|off)|impairments?|goodwill charge|(billion|million)[- ](dollar )?charge\\b
                """));
        kinds.put(CauseKind.MANAGEMENT, words("""
                (vorstandschef\\w*|finanzchef\\w*|konzernchef\\w*|firmenchef\\w*|\\bceo\\b|\\bcfo\\b|vorstandsvorsitzende\\w*|aufsichtsratschef\\w*|gründer\\w*|finanzvorstand).{0,70}(tritt (.{0,25} )?(zurück|ab\\b)|rücktritt|geht\\b|verlässt|abberufen|legt .{0,30}nieder|scheidet|hört auf|wirft hin|muss gehen|entlassen|gefeuert|zurückgetreten)
                |(rücktritt|abgang|abberufung|entlassung).{0,50}(vorstand\\w*|chef\\w*|\\bceo\\b|\\bcfo\\b)|wechsel in vorstand oder aufsichtsrat
                |(\\bceo\\b|\\bcfo\\b|\\bcoo\\b|chief (executive|financial|operating)|chairman|president|founder).{0,70}(resign\\w*|step(s|ping|ped)? down|depart\\w*|leav(es|ing)|left|exit\\w*|retir\\w*|oust\\w*|fired|replac\\w*|quit\\w*|dies|death|terminated|to go)
                |(resign\\w*|oust\\w*|fires|replaces|departure of|exit of).{0,50}(\\bceo\\b|\\bcfo\\b|chief (executive|financial))
                """));
        kinds.put(CauseKind.INSIDER, words("""
                insider\\w*.{0,40}(verkauf\\w*|verkäufe\\w*|trennen|stoßen .{0,20}ab)|(vorstand\\w*|aufsichtsrat\\w*|gründer\\w*|großaktionär\\w*|ankeraktionär\\w*|(finanz)?investor).{0,60}(verkauft|verkaufen|platziert|trennt sich|stößt .{0,30}ab).{0,40}(aktien|anteile|paket)|haltefrist .{0,30}(endet|läuft aus|abgelaufen)
                |insiders? .{0,20}(sell(s|ing)?|sales?|sold|dump\\w*|unload\\w*)|(\\bceo\\b|\\bcfo\\b|director|executive|chairman|founder|major shareholder|largest shareholder|top holder).{0,50}(sells|sold|unload\\w*|dump\\w*|cuts stake|sells stake).{0,40}(shares|stock|stake)|lock-?up (period |agreement )?(expir\\w*|ends?\\b)
                """));
        kinds.put(CauseKind.INCIDENT, words("""
                (cyber|hacker)[- ]?(angriff|attacke|vorfall)\\w*|cybersicherheitsvorfall|ransomware|datenleck|datenpanne|datendiebstahl|gehackt|großbrand|brand (im|bei|in (einem |dem |der |seinem |ihrem |einer )?(werk|fabrik|lager|halle|anlage|raffinerie))|explosion(?! der (kosten|preise))|flugzeugabsturz|\\bunf(all|älle)\\b|unglück\\b|havarie|(warn)?streiks?\\b|streikt|streiken|arbeitskampf|produktions(stopp|ausfall|unterbrechung|probleme)\\w*|(stoppt|unterbricht|steht|ruht).{0,25}produktion|(großstörung|störung|ausfall) (bei|im|in|der|des) .{0,40}(netz|system|dienst|werk|cloud|server|rechenzentr)\\w*|lieferstopp|(liefer|kapazitäts|produktions|material)-?(engpass|engpässe|schwierigkeiten)\\w*|lieferprobleme
                |cyber[- ]?(attack|incident|breach|security (incident|breach))s?|data breach|\\bhack(ed|s|ers?)?\\b|(global|widespread|major|massive|service|network|system|cloud|power) outage|outage (hits|at|disrupts)|(explosion|blast|fire|accident|derailment|spill) (at|in|hits|shuts|halts)|(plane|jet|flight|helicopter) .{0,20}(crash|accident|incident)\\w*|(workers|union|employees|pilots|machinists|staff|drivers) .{0,40}\\b(strike(?! (a |new |tentative )?(deal|agreement|accord))|walk out|walkout)\\b|strike (begins|starts|looms|hits|threat|deadline|vote)|walkout
                |(halts?|halted|suspends?|suspended|pauses?|paused|stops?|stopped) .{0,20}(production|output|operations|shipments|deliveries|flights)|production (halt|stoppage|shutdown|problems?|issues?)
                """));
        kinds.put(CauseKind.DELAY, words("""
                (verschiebt|verzögert|verzögerung\\w*|verspätung\\w*|verspätet).{0,50}(start|einführung|markteinführung|auslieferung\\w*|lieferung\\w*|produktion\\w*|anlauf|modell\\w*|projekt\\w*|eröffnung|\\bbau\\b|werk)|(start|einführung|markteinführung|auslieferung\\w*|lieferung\\w*|produktion\\w*|projekt\\w*|eröffnung|\\bbau\\b).{0,30}(verzöger\\w*|verschiebt sich|verschoben|später als)
                |(delay\\w*|postpon\\w*|push(es|ed)? back)(?!.{0,15}(tariff|rate|decision|vote)).{0,50}\\b(launch|release|deliver\\w*|shipments?|rollout|production|products?|models?|chips?|games?|projects?|opening|start|ramp|plant)|(launch|release|deliver\\w*|shipments?|rollout|production|project|plant|chip|game).{0,30}(delay\\w*|postpon\\w*|pushed back)
                """));
        kinds.put(CauseKind.LEGAL, words("""
                (sammel|patent|kartell|schadenersatz|schadensersatz|milliarden|verbraucher)?klagen?\\b|verklagt|kartell\\w*|ermittl\\w*|ermittelt|razzia|durchsuchung\\w*|staatsanwalt\\w*|bafin|aufsichtsbehörde\\w*|finanzaufsicht|strafzahlung\\w*|geldstrafe|bußgeld\\w*|gericht\\w*|urteil\\w*|rückruf\\w*|genehmigung.{0,40}(verweigert|abgelehnt|verzögert|entzogen|gestoppt)|betrug\\w*|patentstreit|rechtsstreit|vergleich .{0,20}(platzt|geplatzt|gescheitert)|geplatzte\\w* vergleich|untersuchung (gegen|der behörde|wegen|eingeleitet)|börsenausschluss
                |lawsuits?|\\bsue[sd]?\\b|litigation|antitrust|investigat\\w*|\\bprobes?\\b|subpoena\\w*|\\bdoj\\b|justice department|\\bftc\\b|sec (charges|probe|investigat\\w*|inquiry)|\\bfda\\b.{0,40}warn\\w*|recalls?|recalled|\\bfine[sd]?\\b|penalt(y|ies)|settle[sd]? (with|charges|claims|lawsuit)|settlement|\\bfraud\\w*|regulators?|indict\\w*|court|jury|verdict|patent (ruling|loss|infring\\w*|suit)|\\bnhtsa\\b|\\bfaa\\b|\\bcfpb\\b|accounting probe|delist\\w*|safety concerns?
                """));
        kinds.put(CauseKind.SPIN_OFF, words("abspaltung\\w*|abgespalten\\w*|spaltet .{0,50}\\bab\\b|spin[- ]?offs?\\b|spins? off|spun off|spinning off|complet\\w* (the |its )?separation"));
        kinds.put(CauseKind.PURCHASE, words("""
                (übernimmt|erwirbt|schluckt) (?!.{0,30}(…|vorsitz|\\bamt\\b|posten|führung|leitung|aktien|verantwortung)).{3,}|will (?!.{0,50}(…|aktien)).{0,50}(übernehmen|kaufen)\\b|kauft (?!.{0,30}(…|aktien|zurück)).{0,60}(für .{0,25}(million\\w*|milliarde\\w*|\\bmrd\\b|\\bmio\\b)|\\bzu\\b)|(milliarden|groß)?(zukauf|zukäufe|akquisition)\\w*|milliardenübernahme|übernahme (von|der|des) (?!…)|bietet .{0,30}(million\\w*|milliarde\\w*|\\bmrd\\b|\\bmio\\b).{0,15}für (?!…)
                |(agree[sd]?|agreeing|plans?|set|offers?|moves?|seeks?|in talks|deal|bids?) to (buy|purchase)\\b(?! (…|back|shares|its own))|\\bto acquire\\b(?! …)|\\bacquir(es|ing)\\b(?!( …|.{0,40}\\b(shares|stake|position|customers?)\\b))|(billion|million|bln|mln)[- ](dollar )?(acquisition|purchase|takeover|buyout|deal (for|to (buy|acquire)))\\b(?! (of |to buy )?…)|acquisition of (?!…)
                """));
        kinds.put(CauseKind.COMPETITION, words("""
                preis(kampf|krieg|druck)|rabattschlacht|verdrängungswettbewerb|(konkurrenz|wettbewerb)\\w*.{0,30}(druck|setzt .{0,20}zu|verschärf\\w*|wächst|zunimmt|nimmt zu|zu schaffen|holt auf)|(angst|sorge\\w*|furcht) vor .{0,30}(konkurrenz|konkurrent\\w*|wettbewerb\\w*|\\bki\\b)|(verliert|verlust von) .{0,20}marktanteile?n?
                |price war|(rising|growing|increas\\w*|intensif\\w*|stiff\\w*|tough\\w*|new|fierce|heightened|more) competition|competition (fears?|concerns?|worries|heats? up|intensif\\w*|from)|competitive (threat|pressure|concerns?|fears?)|(los(es|ing|t)|cedes?|ceding) .{0,20}market share|market share loss\\w*
                |(rival|competitor)\\w* .{0,60}(launch\\w*|unveil\\w*|introduc\\w*|debut\\w*|enter\\w*|releas\\w*|undercut\\w*|cuts? prices?|wins?|succe\\w*|approv\\w*)|(konkurrent|rivale|wettbewerber)\\w* .{0,60}(stellt .{0,40}vor|bringt|startet|steigt .{0,30}ein|senkt .{0,20}preise|gewinnt)
                |….{0,80}\\b(ai (disruption|threat|fears?|worries|scare)|ki-(angst|sorgen|schock|panik))|(ai (disruption|threat|fears?|worries|scare)|ki-(angst|sorgen|schock|panik)).{0,60}…
                """));
        kinds.put(CauseKind.POLITICS, words("""
                \\bzoll\\b|\\bzölle\\w*|strafz[oö]ll\\w*|zollstreit|handelsstreit|handelskrieg|sanktion\\w*|export(beschränkung\\w*|kontroll\\w*|verbot\\w*|stopp)|embargo|weiße[sn]? haus|trump\\w*|bundesregierung|eu-kommission|brüssel|subvention\\w*|förderung.{0,30}(gestrichen|gekürzt|endet)|regierung\\w*.{0,40}(verbiet\\w*|kürzt|streicht|plant|beschließt)|preisdeckel|übergewinnsteuer|sondersteuer
                |tariffs?|trade war|sanctions?|export (curbs?|controls?|bans?|restrictions?|licen[sc]e)|white house|executive order|import dut(y|ies)|beijing|(china|chinese|u\\.?s\\.?) .{0,30}(bans?|curbs?|restrict\\w*|blocks?)|(medicare|medicaid) .{0,40}(cuts?|rates?|changes?|proposal)|drug pric(e|es|ing)|price caps?|windfall tax|tax credits?|subsid(y|ies)|government shutdown|congress|senate bill
                """));
        kinds.put(CauseKind.SECTOR, words("""
                (chip|halbleiter|bank|software|auto|autobauer|pharma|biotech|solar|energie|öl|tech|technologie|immobilien|versorger|luftfahrt|rüstungs|stahl|chemie|einzelhandels|luxus|versicherungs|cannabis|krypto|ki)-?(werte|aktien|titel|sektor|branche).{0,60}(unter druck|fallen|fällt|geben nach|gibt nach|rutsch\\w*|brechen ein|bricht ein|verlieren|verliert|leiden|leidet|schwach|schwäche|abverkauf|ausverkauf|im minus)|branche\\w* .{0,40}(unter druck|leidet|schwächelt)|sektorrotation
                |(chip|chipmaker|semiconductor|bank|software|airline|retail\\w*|biotech|energy|oil|tech|ev|solar|auto|automaker|pharma|homebuilder|insurer|casino|cruise|crypto|ai|defense|utility|health insurer)s?( stocks| shares| sector|s) .{0,50}(fall\\w*|fell|drop\\w*|slid\\w*|slump\\w*|tumbl\\w*|sink\\w*|sank|sell[- ]?off|retreat\\w*|declin\\w*|under pressure|weigh\\w*|lower|down)|sector[- ]wide|in sympathy|drag(s|ged)? down (peers|rivals)|(peers|rivals) (fall|drop|slide|tumble)
                """));
        kinds.put(CauseKind.MARKET, words("""
                (\\bdax\\b|mdax|wall street|us-börsen|börsen?\\b|aktienmärkte|aktienmarkt|nasdaq|\\bdow\\b|s&p 500|anleger).{0,60}(fällt|fallen|rutsch\\w*|bricht|brechen|gibt nach|geben nach|im minus|unter druck|schwach|verluste\\w*|nervös|fliehen|tiefer|ausverkauf)
                |(stocks|wall street|nasdaq|s&p 500|\\bdow\\b|u\\.?s\\.? stocks|stock market|markets|futures) .{0,40}(fall|falls|fell|drop\\w*|slid\\w*|slump\\w*|tumbl\\w*|sink\\w*|sank|sell[- ]?off|plung\\w*|retreat\\w*|close lower|end lower|lower)
                """));
        KINDS = Collections.unmodifiableMap(kinds);
    }

    private HeadlineWords() {
    }

    static Pattern words(String pattern) {
        // The patterns are laid out over several lines for reading; line breaks carry no meaning.
        return Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + pattern.replaceAll("\\R\\s*", "") + ")", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}
