package com.aresstack.aitrader.adapter.comdirect;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ComdirectLoginFormTest {
    @Test void restrictsFormSubmissionToTheBankOrigin() {
        String page = "https://kunde.comdirect.de/lp/wt/login";
        assertTrue(ComdirectLoginForm.isLoginAction(page, "/lp/wt/login"));
        assertFalse(ComdirectLoginForm.isLoginAction(page, "//other.example/login"));
        assertFalse(ComdirectLoginForm.isLoginAction(page, null));
    }

    @Test void rejectsUnrecognizedLoginOrigins() {
        assertTrue(ComdirectLoginForm.isLoginOrigin("https://kunde.comdirect.de/lp/wt/login"));
        assertFalse(ComdirectLoginForm.isLoginOrigin("https://kunde.comdirect.de.example.org"));
        assertFalse(ComdirectLoginForm.isLoginOrigin("http://kunde.comdirect.de"));
        assertFalse(ComdirectLoginForm.isLoginOrigin("https://kunde.comdirect.de:8080"));
        assertFalse(ComdirectLoginForm.isLoginOrigin("https://other.example@kunde.comdirect.de/"));
    }
}
