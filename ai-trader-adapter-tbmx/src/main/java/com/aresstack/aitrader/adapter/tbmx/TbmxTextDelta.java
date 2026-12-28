package com.aresstack.aitrader.adapter.tbmx;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

final class TbmxTextDelta {
    private static final String URI_RESERVED = ";/?:@&=+$,#";

    String apply(String previous, String delta) {
        if (previous == null || delta == null) throw new IllegalArgumentException("Delta basis and data are required.");
        int offset = 0;
        StringBuilder result = new StringBuilder();
        for (String part : delta.split("\\t", -1)) {
            if (part.isEmpty()) continue;
            char operation = part.charAt(0);
            String operand = part.substring(1);
            if (operation == '+') {
                result.append(decodeUri(operand));
            } else if (operation == '-' || operation == '=') {
                int count = length(operand, previous.length() - offset);
                if (operation == '=') result.append(previous, offset, offset + count);
                offset += count;
            } else {
                throw new IllegalArgumentException("Invalid delta operation.");
            }
        }
        if (offset != previous.length()) throw new IllegalArgumentException("Delta did not consume its basis.");
        return result.toString();
    }

    /** Operations and operand lengths of a delta for the log, e.g. {@code =120 -4 +(7) =33}; inserted text is left out. */
    static String shape(String delta) {
        if (delta == null) return "null";
        StringBuilder shape = new StringBuilder();
        String[] parts = delta.split("\\t", -1);
        for (int i = 0; i < parts.length && i < 16; i++) {
            String part = parts[i];
            if (part.isEmpty()) { shape.append("(empty) "); continue; }
            char operation = part.charAt(0);
            if (operation == '=' || operation == '-') {
                String operand = part.substring(1);
                shape.append(operation).append(operand.length() <= 9 && operand.chars().allMatch(Character::isLetterOrDigit) ? operand : "(" + operand.length() + ")").append(' ');
            } else {
                shape.append(operation == '+' ? "+" : "?").append('(').append(part.length() - 1).append(") ");
            }
        }
        if (parts.length > 16) shape.append("… ").append(parts.length).append(" parts");
        return shape.toString().strip();
    }

    private int length(String value, int remaining) {
        if (value.isEmpty()) throw new IllegalArgumentException("Missing delta length.");
        long number = 0;
        for (int i = 0; i < value.length(); i++) {
            char digit = value.charAt(i);
            if (digit < '0' || digit > '9') throw new IllegalArgumentException("Invalid delta length.");
            number = number * 10 + digit - '0';
            if (number > remaining) throw new IllegalArgumentException("Delta exceeds its basis.");
        }
        return (int) number;
    }

    private String decodeUri(String text) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length();) {
            if (text.charAt(i) != '%') {
                result.append(text.charAt(i++));
                continue;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            while (i < text.length() && text.charAt(i) == '%') {
                if (i + 2 >= text.length()) throw new IllegalArgumentException("Invalid URI encoding.");
                int high = Character.digit(text.charAt(i + 1), 16);
                int low = Character.digit(text.charAt(i + 2), 16);
                if (high < 0 || low < 0) throw new IllegalArgumentException("Invalid URI encoding.");
                int value = high * 16 + low;
                if (URI_RESERVED.indexOf(value) >= 0) {
                    appendUtf8(result, bytes);
                    result.append(text, i, i + 3);
                } else {
                    bytes.write(value);
                }
                i += 3;
            }
            appendUtf8(result, bytes);
        }
        return result.toString();
    }

    private void appendUtf8(StringBuilder target, ByteArrayOutputStream bytes) {
        if (bytes.size() == 0) return;
        try {
            target.append(StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray())));
            bytes.reset();
        } catch (CharacterCodingException failure) {
            throw new IllegalArgumentException("Invalid UTF-8 in delta.", failure);
        }
    }
}
