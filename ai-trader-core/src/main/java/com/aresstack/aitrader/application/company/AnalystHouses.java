package com.aresstack.aitrader.application.company;

import java.util.List;
import java.util.Locale;

/**
 * The names of banks and research houses as a reader knows them. Headlines shorten them ("Goldman"), tables cut them
 * off ("GOLDMAN S.."); one name per house keeps its calls together.
 */
public final class AnalystHouses {
    private static final List<String> KNOWN = List.of("ABN Amro", "Alphavalue", "Baader Bank", "Bank of America", "Barclays", "Berenberg",
            "Bernstein", "BMO Capital Markets", "BNP Paribas Exane", "BNP Paribas", "Canaccord Genuity", "Citigroup", "Commerzbank",
            "Cowen", "Credit Suisse", "Deutsche Bank", "DZ Bank", "Evercore ISI", "Exane BNP", "First Berlin", "GBC", "Goldman Sachs",
            "Hauck Aufhäuser", "HSBC", "Independent Research", "ING", "Jefferies", "JPMorgan", "Kepler Cheuvreux", "Keybanc", "LBBW",
            "Liberum", "Metzler", "Mizuho", "Montega", "Morgan Stanley", "MWB Research", "Needham", "Nomura", "NordLB", "NuWays",
            "Oddo BHF", "Oppenheimer", "Piper Sandler", "Quirin", "Raymond James", "RBC", "Redburn", "Santander", "ScotiaBank",
            "SMC Research", "Societe Generale", "Stifel", "TD Cowen", "UBS", "Warburg Research", "Wedbush", "Wells Fargo", "Wolfe Research");
    /** Short forms, former names and spellings that are no beginning of the name above. */
    private static final List<String[]> ALSO = List.of(new String[]{"bofa", "Bank of America"}, new String[]{"merrilllynch", "Bank of America"},
            new String[]{"bankofamericamerrill", "Bank of America"}, new String[]{"citi", "Citigroup"}, new String[]{"dbresearch", "Deutsche Bank"},
            new String[]{"deutschebankresearch", "Deutsche Bank"}, new String[]{"sanfordcbernstein", "Bernstein"}, new String[]{"sanfordbernstein", "Bernstein"},
            new String[]{"bernsteinresearch", "Bernstein"}, new String[]{"mmwarburg", "Warburg Research"}, new String[]{"socgen", "Societe Generale"},
            new String[]{"sociétégénérale", "Societe Generale"}, new String[]{"jpmorgancazenove", "JPMorgan"}, new String[]{"jpmorganchase", "JPMorgan"},
            new String[]{"rbccapitalmarkets", "RBC"}, new String[]{"jefferiescompany", "Jefferies"}, new String[]{"jefferiesgroup", "Jefferies"},
            new String[]{"berenbergbank", "Berenberg"}, new String[]{"barclayscapital", "Barclays"}, new String[]{"hsbctrinkaus", "HSBC"},
            new String[]{"ubsinvestmentbank", "UBS"}, new String[]{"norddeutschelandesbank", "NordLB"}, new String[]{"landesbankbadenwürttemberg", "LBBW"},
            new String[]{"metzlercapital", "Metzler"}, new String[]{"stifeleurope", "Stifel"}, new String[]{"dzbankresearch", "DZ Bank"});
    /** Fewer letters than this fit too many names. */
    private static final int LEAST = 4;

    private AnalystHouses() {
    }

    /**
     * The house's usual name for a shortened or cut-off one; a name nobody knows stays as it is, without the dots of
     * a cut.
     */
    public static String name(String text) {
        String shown = text == null ? "" : text.replace('\u00a0', ' ').strip();
        boolean cut = shown.endsWith("..") || shown.endsWith("…");
        String clean = shown.replaceAll("\\s*(?:\\.{2,}|…)$", "").strip();
        String key = key(clean);
        if (key.isEmpty()) return "";
        for (String known : KNOWN) if (key(known).equals(key)) return known;
        for (String[] also : ALSO) if (also[0].equals(key)) return also[1];
        String only = null;
        for (String known : KNOWN) {
            if (key.length() < LEAST || !key(known).startsWith(key)) continue;
            // Cut to "BNP PARIBA.." it may be either of two houses; the first of the list is the usual one.
            if (only == null) only = known;
        }
        if (only != null) return only;
        if (cut) {
            for (String[] also : ALSO) if (key.length() >= LEAST && also[0].startsWith(key)) return also[1];
        }
        // "Goldman Sachs Group Inc." and "Barclays Capital" begin with the name.
        for (String known : KNOWN) {
            if (key(known).length() >= LEAST && key.startsWith(key(known))) return known;
        }
        return written(clean);
    }

    /** A name in capitals as one writes it: "DEMO CAPITAL MARKETS" as "Demo Capital Markets"; every other name as it is. */
    public static String written(String text) {
        String name = text == null ? "" : text.replace('\u00a0', ' ').strip();
        return name.length() > 3 && name.equals(name.toUpperCase(Locale.GERMAN)) ? capitals(name) : name;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\d]", "");
    }

    /** "MUSTER RESEARCH" as "Muster Research"; short words such as "SMC" are abbreviations and stay. */
    private static String capitals(String text) {
        StringBuilder name = new StringBuilder();
        for (String word : text.split("\\s+")) {
            if (!name.isEmpty()) name.append(' ');
            name.append(word.length() <= 3 ? word : word.charAt(0) + word.substring(1).toLowerCase(Locale.GERMAN));
        }
        return name.toString();
    }
}
