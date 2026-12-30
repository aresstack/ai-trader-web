package com.aresstack.aitrader.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Countries and regions for the market overview. Region names follow the Comdirect index
 * overview ("Europa", "Osteuropa", "Nord- und Südamerika", "Afrika, naher Osten", "Asien"), so a
 * country found on a company's ISIN and a region reported by Comdirect land in the same list.
 *
 * <p>A company's country is the country code of its ISIN: the issuer's legal seat as the ISIN
 * agency records it, not where it does business. Companies registered offshore (Cayman Islands,
 * Bermuda, …) are grouped as such instead of being assigned a guessed home market.
 */
public final class MarketGeography {
    public static final String EUROPE = "Europa";
    public static final String EASTERN_EUROPE = "Osteuropa";
    public static final String AMERICAS = "Nord- und Südamerika";
    public static final String AFRICA_MIDDLE_EAST = "Afrika, naher Osten";
    public static final String ASIA = "Asien";
    public static final String OFFSHORE = "Offshore-Standorte";

    /** Geographic regions in display order; Comdirect's "Welt" and "Rohstoffe" are not geographic and follow them. */
    public static final List<String> REGIONS = List.of(EUROPE, EASTERN_EUROPE, AMERICAS, AFRICA_MIDDLE_EAST, ASIA, OFFSHORE);

    /** A country with its German name and region. */
    public record Country(String code, String name, String region) { }

    private static final Map<String, Country> BY_CODE = new LinkedHashMap<>();
    private static final Map<String, Country> BY_NAME = new LinkedHashMap<>();

    static {
        europe("DE", "Deutschland"); europe("FR", "Frankreich"); europe("GB", "Großbritannien"); europe("IT", "Italien");
        europe("AT", "Österreich"); europe("CH", "Schweiz"); europe("NL", "Niederlande"); europe("LU", "Luxemburg");
        europe("ES", "Spanien"); europe("IE", "Irland"); europe("BE", "Belgien"); europe("GR", "Griechenland");
        europe("NO", "Norwegen"); europe("FI", "Finnland"); europe("SE", "Schweden"); europe("IS", "Island");
        europe("PT", "Portugal"); europe("DK", "Dänemark"); europe("LI", "Liechtenstein"); europe("CY", "Zypern");
        europe("MT", "Malta"); europe("MC", "Monaco");
        add("PL", "Polen", EASTERN_EUROPE); add("HU", "Ungarn", EASTERN_EUROPE); add("CZ", "Tschechien", EASTERN_EUROPE);
        add("RO", "Rumänien", EASTERN_EUROPE); add("BG", "Bulgarien", EASTERN_EUROPE); add("SK", "Slowakei", EASTERN_EUROPE);
        add("SI", "Slowenien", EASTERN_EUROPE); add("HR", "Kroatien", EASTERN_EUROPE); add("RU", "Russland", EASTERN_EUROPE);
        add("RS", "Serbien", EASTERN_EUROPE); add("CS", "Serbien und Montenegro", EASTERN_EUROPE);
        add("EE", "Estland", EASTERN_EUROPE); add("LV", "Lettland", EASTERN_EUROPE); add("LT", "Litauen", EASTERN_EUROPE);
        add("UA", "Ukraine", EASTERN_EUROPE); add("TR", "Türkei", EASTERN_EUROPE);
        add("US", "USA", AMERICAS); add("CA", "Kanada", AMERICAS); add("BR", "Brasilien", AMERICAS);
        add("AR", "Argentinien", AMERICAS); add("MX", "Mexiko", AMERICAS); add("CL", "Chile", AMERICAS);
        add("PR", "Puerto Rico", AMERICAS); add("PE", "Peru", AMERICAS); add("CO", "Kolumbien", AMERICAS);
        add("JP", "Japan", ASIA); add("CN", "China", ASIA); add("HK", "Hongkong", ASIA); add("SG", "Singapur", ASIA);
        add("KR", "Südkorea", ASIA); add("TW", "Taiwan", ASIA); add("TH", "Thailand", ASIA); add("IN", "Indien", ASIA);
        add("ID", "Indonesien", ASIA); add("MY", "Malaysia", ASIA); add("PH", "Philippinen", ASIA); add("VN", "Vietnam", ASIA);
        // Comdirect lists the Australian market under "Asien".
        add("AU", "Australien", ASIA); add("NZ", "Neuseeland", ASIA); add("PG", "Papua-Neuguinea", ASIA);
        add("IL", "Israel", AFRICA_MIDDLE_EAST); add("ZA", "Südafrika", AFRICA_MIDDLE_EAST); add("NG", "Nigeria", AFRICA_MIDDLE_EAST);
        add("GA", "Gabun", AFRICA_MIDDLE_EAST); add("LR", "Liberia", AFRICA_MIDDLE_EAST); add("MU", "Mauritius", AFRICA_MIDDLE_EAST);
        add("AE", "Vereinigte Arabische Emirate", AFRICA_MIDDLE_EAST); add("SA", "Saudi-Arabien", AFRICA_MIDDLE_EAST);
        add("EG", "Ägypten", AFRICA_MIDDLE_EAST); add("MA", "Marokko", AFRICA_MIDDLE_EAST);
        add("KY", "Kaimaninseln", OFFSHORE); add("VG", "Britische Jungferninseln", OFFSHORE); add("BM", "Bermuda", OFFSHORE);
        add("MH", "Marshallinseln", OFFSHORE); add("JE", "Jersey", OFFSHORE); add("GG", "Guernsey", OFFSHORE);
        add("GI", "Gibraltar", OFFSHORE); add("IM", "Isle of Man", OFFSHORE); add("BS", "Bahamas", OFFSHORE);
        add("AN", "Niederländische Antillen", OFFSHORE); add("CW", "Curaçao", OFFSHORE); add("AG", "Antigua und Barbuda", OFFSHORE);
        add("PA", "Panama", OFFSHORE);
    }

    private MarketGeography() {
    }

    private static void europe(String code, String name) {
        add(code, name, EUROPE);
    }

    private static void add(String code, String name, String region) {
        Country country = new Country(code, name, region);
        BY_CODE.put(code, country);
        BY_NAME.put(name.toLowerCase(Locale.ROOT), country);
    }

    /** Country of a company ISIN; empty for unknown or non-country prefixes such as XC, EU or QS. */
    public static Optional<Country> countryOfIsin(String isin) {
        if (isin == null || isin.length() < 2) return Optional.empty();
        return Optional.ofNullable(BY_CODE.get(isin.substring(0, 2).toUpperCase(Locale.ROOT)));
    }

    /** A provider label such as "Deutschland" or "USA" when it names a country. */
    public static Optional<Country> countryNamed(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(BY_NAME.get(label.strip().toLowerCase(Locale.ROOT)));
    }

    /** The codes of a region's countries; empty for a label that is no region. */
    public static Set<String> codes(String region) {
        return BY_CODE.values().stream().filter(country -> country.region().equals(region)).map(Country::code).collect(Collectors.toUnmodifiableSet());
    }
}
