package com.irvinsegura.routeplanner.notifications.infrastructure.whatsapp;

import com.irvinsegura.routeplanner.notifications.domain.model.Messages.TemplateMessage;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.SendFailedException;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.WhatsAppSender;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends approved templates with the Cloud API's messages endpoint
 * (https://developers.facebook.com/docs/whatsapp/cloud-api/reference/messages).
 */
public class GraphWhatsAppSender implements WhatsAppSender {

    static final int MAX_TEMPLATE_VALUE = 1024;

    private static final Logger log = LoggerFactory.getLogger(GraphWhatsAppSender.class);
    private static final int MAX_ERROR_CHARS = 300;

    private final HttpClient http;
    private final JsonMapper json;
    private final String baseUrl;
    private final Duration requestTimeout;

    public GraphWhatsAppSender(HttpClient http, JsonMapper json, String baseUrl, Duration requestTimeout) {
        this.http = http;
        this.json = json;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.requestTimeout = requestTimeout;
    }

    @Override
    public String sendTemplate(WhatsAppChannel channel, TemplateMessage message) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/" + channel.phoneNumberId() + "/messages"))
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + channel.accessToken())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body(message)),
                        StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new SendFailedException("WhatsApp could not be reached", true, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SendFailedException("Interrupted while sending to WhatsApp", true, e);
        }
        int status = response.statusCode();
        String body = response.body() == null ? "" : response.body();
        if (status / 100 == 2) {
            return messageId(body);
        }
        String detail = errorDetail(body);
        if (status == 429 || status >= 500) {
            throw new SendFailedException("WhatsApp answered " + status + detail, true, null);
        }
        log.warn("WhatsApp rejected a template with status {}{}", status, detail);
        throw new SendFailedException("WhatsApp answered " + status + detail, false, null);
    }

    static Map<String, Object> body(TemplateMessage message) {
        List<Map<String, Object>> parameters = message.parameters().stream()
                .<Map<String, Object>>map(value -> Map.of("type", "text", "text", templateValue(value)))
                .toList();
        Map<String, Object> template = new LinkedHashMap<>();
        template.put("name", message.name());
        template.put("language", Map.of("code", message.language()));
        if (!parameters.isEmpty()) {
            template.put("components", List.of(Map.of("type", "body", "parameters", parameters)));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("messaging_product", "whatsapp");
        body.put("recipient_type", "individual");
        body.put("to", recipient(message.to()));
        body.put("type", "template");
        body.put("template", template);
        return body;
    }

    /**
     * The number to send to. Mexican mobiles are often written with the old "1" after 52 (521 and ten digits), but
     * the Cloud API delivers to them, and matches a test number's allowed recipients, only without it.
     */
    static String recipient(String to) {
        return to != null && to.matches("521\\d{10}") ? "52" + to.substring(3) : to;
    }

    /**
     * Meta refuses a variable with line breaks, tabs, more than four spaces in a row, or nothing in it.
     */
    static String templateValue(String value) {
        String flat = value == null ? "" : value.replaceAll("[\r\n\t]+", " ").replaceAll(" {4,}", "   ").strip();
        if (flat.isEmpty()) {
            return "-";
        }
        return flat.length() <= MAX_TEMPLATE_VALUE ? flat : flat.substring(0, MAX_TEMPLATE_VALUE - 1) + "…";
    }

    private String messageId(String body) {
        try {
            return json.readTree(body).path("messages").path(0).path("id").asString(null);
        } catch (JacksonException e) {
            return null;
        }
    }

    // Meta's own words help whoever reads the failed notice in the panel (e.g. "Template name does not exist")
    private String errorDetail(String body) {
        try {
            String message = json.readTree(body).path("error").path("message").asString("");
            if (message.isBlank()) {
                return "";
            }
            return ": " + (message.length() <= MAX_ERROR_CHARS ? message : message.substring(0, MAX_ERROR_CHARS));
        } catch (JacksonException e) {
            return "";
        }
    }
}
