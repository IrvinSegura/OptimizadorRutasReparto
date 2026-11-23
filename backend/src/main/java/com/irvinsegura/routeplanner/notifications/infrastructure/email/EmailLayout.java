package com.irvinsegura.routeplanner.notifications.infrastructure.email;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wraps a notice's plain text in a simple HTML email: the organization's name on top, the text in paragraphs and the
 * tracking link as a button. Organizations write their notices as plain text, so everything they wrote is escaped;
 * only links to the platform's own sites become markup. A link elsewhere stays plain text: the email leaves with the
 * platform's sender reputation, so an organization must not turn it into a "Ver mi pedido" button to any site.
 * Inline styles and tables, because that is what email clients render.
 */
final class EmailLayout {

    // A link to the customer's tracking page, which also offers to stop the emails
    private static final Pattern TRACKING = Pattern.compile("https?://[^\\s<>\"]+/s/[A-Za-z0-9_-]+");
    private static final Pattern LINK = Pattern.compile("https?://[^\\s<>\"]+");

    private EmailLayout() {
    }

    /**
     * @param trustedOrigins the platform's own sites ({@code https://seguimiento.example.com}); only links to them become
     *        a button or a link
     */
    static String html(String senderName, String subject, String body, Set<String> trustedOrigins) {
        StringBuilder content = new StringBuilder();
        String button = null;
        String label = null;
        for (String paragraph : body.strip().split("\\R\\s*\\R")) {
            Matcher link = LINK.matcher(paragraph);
            StringBuilder text = new StringBuilder();
            int last = 0;
            boolean moved = false;
            while (link.find()) {
                text.append(escape(paragraph.substring(last, link.start())));
                if (!trustedOrigins.contains(origin(link.group()))) {
                    text.append(escape(link.group()));
                    last = link.end();
                    continue;
                }
                // The first link is the tracking page: it becomes the button below the text
                if (button == null) {
                    button = link.group();
                    // Only the line that leads to the link: "Califícala aquí:" names what the button does
                    label = buttonLabel(paragraph.substring(paragraph.lastIndexOf('\n', link.start()) + 1, link.start()));
                    moved = true;
                } else {
                    text.append("<a href=\"").append(escape(link.group())).append("\" style=\"color:#1a56db\">")
                            .append(escape(link.group())).append("</a>");
                }
                last = link.end();
            }
            text.append(escape(paragraph.substring(last)));
            // "Síguelo aquí: <link>" reads "Síguelo aquí" once the link moved to the button
            String line = moved ? text.toString().strip().replaceAll("[:\\s]+$", "") : text.toString().strip();
            if (!line.isEmpty()) {
                content.append("<p style=\"margin:0 0 14px;font-size:15px;line-height:1.55;color:#1f2937\">")
                        .append(line.replaceAll("\\R", "<br>")).append("</p>");
            }
        }
        if (button != null) {
            content.append("<table role=\"presentation\" cellspacing=\"0\" cellpadding=\"0\" style=\"margin:20px 0 6px\">")
                    .append("<tr><td style=\"border-radius:10px;background:#1a56db\">")
                    .append("<a href=\"").append(escape(button)).append("\" style=\"display:inline-block;")
                    .append("padding:13px 22px;font-size:15px;font-weight:600;color:#ffffff;text-decoration:none\">")
                    .append(label).append("</a></td></tr></table>")
                    .append("<p style=\"margin:10px 0 0;font-size:12px;color:#6b7280\">Si el botón no funciona, ")
                    .append("copia este enlace: <span style=\"word-break:break-all\">").append(escape(button))
                    .append("</span></p>");
        }
        // The tracking page also lets the customer stop these emails
        String unsubscribe = button != null && TRACKING.matcher(button).matches()
                ? "<br><a href=\"" + escape(button) + "/baja\" style=\"color:#6b7280\">Dejar de recibir estos correos</a>"
                : "";
        return """
                <!doctype html>
                <html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width">\
                <title>%s</title></head>
                <body style="margin:0;padding:0;background:#f3f5f8;font-family:-apple-system,'Segoe UI',Roboto,Arial,sans-serif">
                <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="background:#f3f5f8">
                <tr><td align="center" style="padding:24px 12px">
                <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:520px">
                <tr><td style="padding:0 4px 12px;font-size:14px;font-weight:700;color:#0b1d3a">%s</td></tr>
                <tr><td style="background:#ffffff;border:1px solid #e2e6ec;border-radius:14px;padding:24px">%s</td></tr>
                <tr><td style="padding:14px 4px;font-size:12px;color:#6b7280">Recibes este correo porque tienes un \
                pedido con %s. Responde a este correo si tienes dudas.%s</td></tr>
                </table></td></tr></table></body></html>
                """.formatted(escape(subject), escape(senderName), content, escape(senderName), unsubscribe);
    }

    /**
     * What the button says, from the words that led to the link: the delivered notice asks for a rating, the rest
     * invite to follow the order.
     */
    static String buttonLabel(String lead) {
        return lead.toLowerCase(Locale.ROOT).contains("calif") ? "Calificar mi entrega" : "Ver mi pedido";
    }

    /** {@code https://host[:port]} of a link, lowercase; empty when it cannot be read. */
    static String origin(String url) {
        try {
            URI uri = new URI(url);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return "";
            }
            return (uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort()))
                    .toLowerCase(Locale.ROOT);
        } catch (URISyntaxException e) {
            return "";
        }
    }

    static String escape(String text) {
        StringBuilder escaped = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }
}
