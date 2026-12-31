package com.aresstack.aitrader.application.search;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlainNameTest {
    /** Invented companies in the writing of an exchange. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            DEMOGENE THERAP. DL-,001      | Demogene Therap.
            1ST DEMO BANCORP. DL 1        | 1st Demo Bancorp.
            DEMOSHOP.COM INC. DL-,01      | Demoshop.Com Inc.
            DEMO BIO G.L.CORP.O.N.        | Demo Bio G.L. Corp.
            DEMO PHARMA A DL-,0001        | Demo Pharma A
            DEMO TECH.GROUP DL-,025       | Demo Tech. Group
            DEMO INTL.LTD A               | Demo International Ltd A
            DEMO ACQ.CORP.II A O.N.       | Demo Acq. Corp. II A
            DEMO MOTORS INC.SP.ADR/2      | Demo Motors Inc. ADR
            DEMO ROBOTICS IS -,000216     | Demo Robotics
            DEMO INC. NEW DL-,01          | Demo Inc.
            BANK OF DEMO                  | Bank of Demo
            KBX SAFETY                    | KBX Safety
            BIG SUN DEMO REIT             | Big Sun Demo REIT
            DEMO & SOEHNE KGAA            | Demo & Soehne KGaA
            """)
    void whatAnExchangeWritesInCapitalsBecomesAName(String written, String plain) {
        assertEquals(plain, PlainName.of(written));
    }

    @Test void aNameWithSmallLettersStaysAsItIs() {
        assertEquals("Demo Industrie AG", PlainName.of("Demo Industrie AG"));
        assertEquals("deMotor ADR", PlainName.of("deMotor  ADR "));
    }

    @Test void aSignIsNoName() {
        assertEquals("DM", PlainName.of("DM"));
        assertEquals("", PlainName.of(null));
        assertEquals("DX 40", PlainName.of("DX 40"));
    }
}
