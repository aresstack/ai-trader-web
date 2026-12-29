package com.aresstack.aitrader.application.advisors;

import java.util.ArrayList;
import java.util.List;

/**
 * Something from the program the user hands to an advisor with a question, as one attaches a file to a
 * message: a chart pattern, a window. It says what the thing is and where the advisor finds it again, so that
 * "what does this mean?" has something to point at.
 *
 * <p>An attachment travels inside the message's text, as a block after what the user wrote. So a conversation
 * is still plain text wherever it is kept or passed on, the model reads the attachment like the rest, and the
 * window shows the block as a small tag instead of its text.</p>
 *
 * @param kind    what sort of thing it is, e.g. "Chartmuster"
 * @param title   its name, short enough for a tag
 * @param details what the advisor needs to find and understand it: window, security, time span, values
 */
public record AdvisorAttachment(String kind, String title, String details) {
    private static final String OPEN = "⟦Anhang · ", END = "⟧", CLOSE = "⟦/Anhang⟧";

    public AdvisorAttachment {
        kind = oneLine(kind);
        title = oneLine(title);
        details = details == null ? "" : details.strip().replace(CLOSE, "");
        if (kind.isEmpty() || title.isEmpty()) throw new IllegalArgumentException("Ein Anhang braucht Art und Namen.");
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.replace(END, "").replace(':', ' ').replaceAll("\\s+", " ").strip();
    }

    /** What the user wrote and what was attached to it. */
    public record Message(String text, List<AdvisorAttachment> attachments) {
    }

    /** The text of a message that carries these attachments; the user's words may be empty then. */
    public static String compose(String text, List<AdvisorAttachment> attachments) {
        StringBuilder message = new StringBuilder(text == null ? "" : text.strip());
        for (AdvisorAttachment attachment : attachments) {
            if (message.length() > 0) message.append("\n\n");
            message.append(OPEN).append(attachment.kind()).append(": ").append(attachment.title()).append(END);
            if (!attachment.details().isEmpty()) message.append('\n').append(attachment.details());
            message.append('\n').append(CLOSE);
        }
        return message.toString();
    }

    /** Takes a message's text apart again; a text without attachments comes back as it is. */
    public static Message parse(String message) {
        String rest = message == null ? "" : message;
        List<AdvisorAttachment> attachments = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        while (true) {
            int open = rest.indexOf(OPEN);
            int head = open < 0 ? -1 : rest.indexOf(END, open + OPEN.length());
            int close = head < 0 ? -1 : rest.indexOf(CLOSE, head);
            int colon = head < 0 ? -1 : rest.indexOf(": ", open);
            if (close < 0 || colon < 0 || colon > head) break;
            text.append(rest, 0, open);
            try {
                attachments.add(new AdvisorAttachment(rest.substring(open + OPEN.length(), colon),
                        rest.substring(colon + 2, head), rest.substring(head + END.length(), close)));
            } catch (IllegalArgumentException unnamed) {
                text.append(rest, open, close + CLOSE.length());
            }
            rest = rest.substring(close + CLOSE.length());
        }
        text.append(rest);
        return new Message(text.toString().strip(), List.copyOf(attachments));
    }
}
