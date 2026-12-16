package com.aresstack.aitrader.adapter.comdirect;

public record LoginLocators(String form, String username, String pin, String submit, String cookieReject) {
    public LoginLocators {
        form = required(form);
        username = required(username);
        pin = required(pin);
        submit = required(submit);
        cookieReject = required(cookieReject);
    }

    public static LoginLocators defaults() {
        return new LoginLocators("form#login", "form#login input#param1Input",
                "form#login input#param3Input", "form#login #loginAction",
                "role=button[name=\"Alle verweigern und Dialog schließen\"]");
    }

    private static String required(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Locator darf nicht leer sein.");
        return value.strip();
    }
}
