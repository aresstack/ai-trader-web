package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.company.SecurityLookup.Security;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SecurityLookupTest {
    private static final Security SAP = new Security("DE0007164600", "", "", "SAP SE");
    private static final Security SIEMENS = new Security("DE0007236101", "", "", "Siemens");
    private static final Security SIEMENS_ENERGY = new Security("DE000ENER6Y0", "", "", "Siemens Energy");
    private static final Security MERCK = new Security("DE0006599905", "", "", "Merck");
    private static final Security MERCK_US = new Security("US58933Y1055", "", "", "Merck & Co.");
    private static final Security MUNICH = new Security("DE0008430026", "", "", "Münchener Rück");
    private static final Security JPM = new Security("US46625H1005", "", "", "JPMorgan Chase & Co.");
    private static final List<Security> MEMBERS = List.of(MERCK_US, SAP, SIEMENS, SIEMENS_ENERGY, MERCK, MUNICH, JPM,
            new Security("US3453708600", "", "", "Ford Motor"), new Security("DE0005140008", "", "", "Deutsche Bank"),
            new Security("DE0005810055", "", "", "Deutsche Börse"), new Security("USN070592100", "", "ASML", "ASML ADR"),
            new Security("NL0010273215", "", "", "ASML Holding"));
    private static final List<Security> LISTED = List.of(new Security("", "", "SAP", "SAP SE"), new Security("US58933Y1055", "", "MRK", "Merck & Co., Inc."),
            new Security("", "", "FORD", "Forward Industries, Inc."), new Security("US3453708600", "", "F", "FORD MOTOR CO"),
            new Security("US0846707026", "", "BRK-B", "BERKSHIRE HATHAWAY INC"), new Security("", "", "TSM", "TAIWAN SEMICONDUCTOR MANUFACTURING CO LTD"));

    private final AtomicInteger searched = new AtomicInteger();
    private final SecurityLookup lookup = new SecurityLookup(List.of(() -> MEMBERS, () -> LISTED), text -> {
        searched.incrementAndGet();
        return text.equalsIgnoreCase("918422") ? List.of(new Security("US67066G1040", "918422", "", "NVIDIA CORP. DL-,001")) : List.of();
    });

    @Test void anIsinIsTakenAsItIs() {
        assertEquals("SAP SE", lookup.find(" de0007164600 ").security().name());
        Security unknown = lookup.find("DE0005557508").security();
        assertEquals("555750", unknown.wkn(), "a German ISIN carries the WKN");
        assertEquals("Wertpapier (ISIN DE0005557508, WKN 555750)", unknown.described());
    }

    @Test void namesSymbolsAndWknLeadToTheSameShare() {
        for (String asked : List.of("SAP", "Sap se", "716460", "SAP AG")) assertEquals(SAP.isin(), lookup.find(asked).security().isin(), asked);
        assertEquals(SIEMENS.isin(), lookup.find("Siemens AG").security().isin(), "the whole name goes before a longer one");
        assertEquals(SIEMENS_ENERGY.isin(), lookup.find("siemens energy").security().isin());
        assertEquals(MUNICH.isin(), lookup.find("Munich Re").security().isin());
        assertEquals(MUNICH.isin(), lookup.find("Muenchener".replace("ue", "ü")).security().isin());
        assertEquals("DE0005810055", lookup.find("Deutsche Boerse").security().isin());
        assertEquals(JPM.isin(), lookup.find("JP Morgan").security().isin());
        assertEquals("NL0010273215", lookup.find("ASML").security().isin(), "the share before the certificate on it");
        assertEquals("US0846707026", lookup.find("BRK.B").security().isin());
        assertEquals("TSM", lookup.find("TSM").security().symbol());
        assertEquals("TSM", lookup.find("Taiwan Semiconductor").security().symbol());
        assertEquals(0, searched.get(), "what is known is not asked for");
    }

    @Test void theCarMakerIsNotWhoeverTradesUnderItsName() {
        assertEquals("F", lookup.find("Ford").security().symbol());
        assertEquals("FORD", lookup.find("FORD").security().symbol());
    }

    @Test void aNameOfTwoCompaniesNamesBoth() {
        SecurityLookup.Answer merck = lookup.find("Merck");
        assertEquals(MERCK.isin(), merck.security().isin(), "the German one first for a German user");
        assertEquals(List.of("US58933Y1055"), merck.others().stream().map(Security::isin).toList());
        assertEquals("MRK", merck.others().get(0).symbol(), "both lists together know more");
        assertEquals("US58933Y1055", lookup.find("MRK").security().isin());

        SecurityLookup.Answer german = lookup.find("Deutsche");
        assertFalse(german.found(), "no guess among different companies");
        assertEquals(2, german.others().size());
    }

    @Test void aNameTheBrokerCutsOffIsStillTheSame() {
        SecurityLookup chips = new SecurityLookup(List.of(() -> List.of(new Security("US8740391003", "", "TSM", "TAIWAN SEMICONDUCTOR MANUFACTURING CO LTD"),
                new Security("TW0002330008", "", "", "Taiwan Semiconductor Man.."))), null);
        SecurityLookup.Answer meant = chips.find("TSMC");
        assertEquals("TSM", meant.security().symbol());
        assertEquals(List.of("TW0002330008"), meant.others().stream().map(Security::isin).toList());
    }

    @Test void whatEverybodyCallsAnIndexOrACommodityIsNoCompany() {
        List<Security> similar = List.of(new Security("", "", "DXR", "DAXOR CORP"), new Security("CA6445351068", "", "NGD", "New Gold"),
                new Security("", "", "DJT", "Trump Media & Technology"), new Security("", "", "CAC", "Camden National Corp"),
                new Security("US6311031081", "", "NDAQ", "Nasdaq, Inc."));
        SecurityLookup named = new SecurityLookup(List.of(() -> List.of(new Security("DE0008469008", "", "", "DAX")), () -> similar), null);
        for (String asked : List.of("DAX", "dax 40", "846900", "DE0008469008")) {
            SecurityLookup.Answer index = named.find(asked);
            assertFalse(index.found(), asked);
            assertEquals("DE0008469008", index.noShare().isin(), asked);
            assertEquals(List.of(), index.others(), asked);
        }
        assertEquals("Rohstoff", named.find("Gold").noShare().kind());
        assertEquals("DXR", named.find("Daxor").security().symbol());
        assertEquals("NGD", named.find("New Gold").security().symbol());
        assertEquals("NDAQ", named.find("Nasdaq").security().symbol(), "the exchange is a company of that name");
        assertEquals("DJT", named.find("DJT").security().symbol(), "few people know an index by it");
        SecurityLookup.Answer french = named.find("CAC");
        assertEquals("CAC 40", french.noShare().name());
        assertEquals(List.of("Camden National Corp"), french.others().stream().map(Security::name).toList(), "the share of that symbol is named beside it");
        assertNull(lookup.find("SAP").noShare());
    }

    @Test void whatIsUnknownIsLookedUpAtTheBroker() {
        assertEquals("US67066G1040", lookup.find("918422").security().isin());
        SecurityLookup.Answer nothing = lookup.find("Gibtesnicht");
        assertFalse(nothing.found());
        assertTrue(nothing.others().isEmpty());
        SecurityLookup offline = new SecurityLookup(List.of(() -> { throw new IllegalStateException("kaputt"); }, () -> MEMBERS),
                text -> { throw new IllegalStateException("nicht verbunden"); });
        assertEquals(SAP.isin(), offline.find("SAP").security().isin());
        assertFalse(offline.find("Gibtesnicht").found());
        assertFalse(offline.find(" ").found());
    }
}
