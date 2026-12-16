package com.aresstack.aitrader.adapter.comdirect;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import java.util.ArrayList;
import java.util.List;

final class CookieConsent {
    private final String rejectLocator;
    private boolean attempted;

    CookieConsent(String rejectLocator) {
        this.rejectLocator = rejectLocator;
    }

    void rejectIfPresent(Page page) {
        if (attempted || !ComdirectLoginForm.isLoginOrigin(page.url())) return;
        try {
            List<Locator> candidates = visibleCandidates(page);
            if (candidates.size() != 1) return;
            Locator button = candidates.getFirst();
            // Never use a login form control as a consent action.
            if (!Boolean.TRUE.equals(button.evaluate(
                    "e => !e.closest('form#login') && !e.closest('form[action]')",
                    null, new Locator.EvaluateOptions().setTimeout(500)))) return;
            attempted = true;
            button.click(new Locator.ClickOptions().setTimeout(1500));
        } catch (PlaywrightException failure) {
            // Keep the browser usable for manual consent when the selector cannot be resolved.
        }
    }

    private List<Locator> visibleCandidates(Page page) {
        List<Locator> candidates = new ArrayList<>();
        for (var frame : page.frames()) {
            Locator matches = frame.locator(rejectLocator);
            for (int i = 0; i < matches.count(); i++) {
                Locator candidate = matches.nth(i);
                if (candidate.isVisible()) candidates.add(candidate);
            }
        }
        return candidates;
    }
}
