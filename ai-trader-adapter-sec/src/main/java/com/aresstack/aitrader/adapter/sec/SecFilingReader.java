package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads the XML of an ownership report (Forms 3, 4, 5 and their corrections) and of a notice of a
 * proposed sale (Form 144) into report lines. Element names are matched without namespace.
 */
final class SecFilingReader {
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");

    private SecFilingReader() {
    }

    /**
     * @param form        form type from the filing index, e.g. {@code "4"}, {@code "4/A"}, {@code "144"}
     * @param accession   accession number of the filing
     * @param publishedAt acceptance time of the filing
     * @param url         link to the filing for the user
     */
    static List<InsiderTransaction> read(String xml, String form, String accession, String symbol, Instant publishedAt,
                                         String url) {
        Element root = parse(xml).getDocumentElement();
        boolean correction = form.toUpperCase(Locale.ROOT).endsWith("/A");
        if (form.startsWith("144")) return proposedSale(root, accession, symbol, publishedAt, url, correction);
        return ownership(root, accession, symbol, publishedAt, url, correction);
    }

    private static List<InsiderTransaction> ownership(Element root, String accession, String symbol, Instant publishedAt,
                                                      String url, boolean correction) {
        LocalDate original = correction ? date(text(root, "dateOfOriginalSubmission")) : null;
        List<Element> owners = children(root, "reportingOwner");
        String person = "";
        String personId = "";
        String role = "";
        if (!owners.isEmpty()) {
            // Joint reports name several owners; the first one is the reporting person, the others are listed with it.
            List<String> names = new ArrayList<>();
            for (Element owner : owners) names.add(text(owner, "reportingOwnerId", "rptOwnerName"));
            person = String.join(" / ", names.stream().filter(name -> !name.isBlank()).toList());
            personId = text(owners.get(0), "reportingOwnerId", "rptOwnerCik");
            role = role(first(owners.get(0), "reportingOwnerRelationship"));
        }
        if (person.isBlank()) throw new IllegalStateException("Meldung ohne meldende Person.");
        List<InsiderTransaction> lines = new ArrayList<>();
        int number = 0;
        for (String table : List.of("nonDerivativeTable", "derivativeTable")) {
            boolean derivative = table.startsWith("derivative");
            Element container = first(root, table);
            if (container == null) continue;
            for (Element row : children(container, derivative ? "derivativeTransaction" : "nonDerivativeTransaction")) {
                number++;
                String code = text(row, "transactionCoding", "transactionCode");
                BigDecimal shares = number(text(row, "transactionAmounts", "transactionShares", "value"));
                BigDecimal price = number(text(row, "transactionAmounts", "transactionPricePerShare", "value"));
                BigDecimal after = number(text(row, "postTransactionAmounts", "sharesOwnedFollowingTransaction", "value"));
                String disposed = text(row, "transactionAmounts", "transactionAcquiredDisposedCode", "value");
                lines.add(new InsiderTransaction(accession, number, symbol, person, personId, role,
                        type(code, disposed), code, shares, price == null || price.signum() == 0 ? null : price, null,
                        "USD", after, date(text(row, "transactionDate", "value")), publishedAt, url, correction, original,
                        derivative));
            }
        }
        return lines;
    }

    /** Transaction codes of Forms 4 and 5 as the SEC defines them; anything else stays open. */
    static InsiderTransactionType type(String code, String acquiredOrDisposed) {
        return switch (code == null ? "" : code.strip().toUpperCase(Locale.ROOT)) {
            case "P" -> InsiderTransactionType.PURCHASE;
            case "S" -> InsiderTransactionType.SALE;
            case "M", "X", "C", "O" -> InsiderTransactionType.OPTION_EXERCISE;
            case "A" -> InsiderTransactionType.GRANT;
            case "F", "G", "D", "J", "I", "W", "Z", "L", "U", "E", "H", "K", "V" -> InsiderTransactionType.OTHER;
            default -> InsiderTransactionType.UNKNOWN;
        };
    }

    private static List<InsiderTransaction> proposedSale(Element root, String accession, String symbol, Instant publishedAt,
                                                         String url, boolean correction) {
        String person = text(root, "nameOfPersonForWhoseAccountTheSecuritiesAreToBeSold");
        if (person.isBlank()) throw new IllegalStateException("Verkaufsanzeige ohne Person.");
        String role = text(root, "relationshipToIssuer");
        List<Element> blocks = descendants(root, "securitiesInformation");
        List<InsiderTransaction> lines = new ArrayList<>();
        int number = 0;
        for (Element block : blocks) {
            number++;
            BigDecimal value = number(text(block, "aggregateMarketValue"));
            lines.add(new InsiderTransaction(accession, number, symbol, person, "", role,
                    InsiderTransactionType.PLANNED_SALE, "Form 144", number(text(block, "noOfUnitsSold")), null,
                    value, "USD", null, date(text(block, "approxSaleDate")), publishedAt, url, correction, null, false));
        }
        return lines;
    }

    private static String role(Element relationship) {
        if (relationship == null) return "";
        List<String> parts = new ArrayList<>();
        if (flag(text(relationship, "isDirector"))) parts.add("Director");
        if (flag(text(relationship, "isOfficer"))) {
            String title = text(relationship, "officerTitle");
            parts.add(title.isBlank() ? "Officer" : title);
        }
        if (flag(text(relationship, "isTenPercentOwner"))) parts.add("10% Owner");
        if (flag(text(relationship, "isOther"))) {
            String other = text(relationship, "otherText");
            parts.add(other.isBlank() ? "Other" : other);
        }
        return String.join(", ", parts);
    }

    private static boolean flag(String value) {
        return value.equals("1") || value.equalsIgnoreCase("true");
    }

    private static BigDecimal number(String value) {
        if (value.isBlank()) return null;
        try {
            return new BigDecimal(value.replace(",", ""));
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    private static LocalDate date(String value) {
        if (value.isBlank()) return null;
        String text = value.length() > 10 && value.charAt(4) == '-' ? value.substring(0, 10) : value;
        try {
            return text.contains("/") ? LocalDate.parse(text, US_DATE) : LocalDate.parse(text);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }

    private static Document parse(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new StringReader(xml)));
        } catch (Exception unreadable) {
            throw new IllegalStateException("Meldung ist kein lesbares XML.");
        }
    }

    /** Text of the element reached through the given child names; empty when the path does not exist. */
    private static String text(Element start, String... path) {
        Element current = start;
        for (int index = 0; index < path.length && current != null; index++) {
            Element next = first(current, path[index]);
            // A single name may sit anywhere below, e.g. in differently nested versions of a form.
            if (next == null && path.length == 1) {
                List<Element> found = descendants(current, path[index]);
                next = found.isEmpty() ? null : found.get(0);
            }
            current = next;
        }
        return current == null ? "" : current.getTextContent().strip();
    }

    private static Element first(Element parent, String name) {
        List<Element> found = children(parent, name);
        return found.isEmpty() ? null : found.get(0);
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            Node node = nodes.item(index);
            if (node instanceof Element element && name.equals(local(element))) result.add(element);
        }
        return result;
    }

    private static List<Element> descendants(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        NodeList nodes = parent.getElementsByTagNameNS("*", name);
        for (int index = 0; index < nodes.getLength(); index++) result.add((Element) nodes.item(index));
        if (result.isEmpty()) {
            nodes = parent.getElementsByTagName(name);
            for (int index = 0; index < nodes.getLength(); index++) result.add((Element) nodes.item(index));
        }
        return result;
    }

    private static String local(Element element) {
        return element.getLocalName() == null ? element.getTagName() : element.getLocalName();
    }
}
