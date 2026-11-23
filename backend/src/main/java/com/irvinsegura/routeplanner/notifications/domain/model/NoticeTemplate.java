package com.irvinsegura.routeplanner.notifications.domain.model;

import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.InvalidTemplateException;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What one kind of notice says in one language. WhatsApp only lets a business write first with a template approved in
 * WhatsApp Manager, so the WhatsApp side is the name and language of that template (its body variables are filled in
 * the order of {@link NoticeKind#parameters()}); the email side is a subject and a body with {variables}.
 *
 * @param language the customers' language it is for, one of {@link #LANGUAGES}
 * @param enabled false sends nothing of this kind on any channel
 */
public record NoticeTemplate(NoticeKind kind, String language, boolean enabled, String whatsappTemplate,
        String whatsappLanguage, String emailSubject, String emailBody) {

    public static final int MAX_SUBJECT = 200;
    public static final int MAX_BODY = 2000;

    /** The languages customers can read notices in; the first is everyone's until someone says otherwise. */
    public static final List<String> LANGUAGES = List.of("es", "en");
    public static final String DEFAULT_LANGUAGE = "es";

    /** Every variable an email may use; each kind fills those that make sense for it and leaves the rest empty. */
    public static final List<String> VARIABLES =
            List.of("cliente", "empresa", "hora", "chofer", "pedidos", "motivo", "respuesta", "alerta", "cantidades",
                    "enlace");

    private static final Pattern TEMPLATE_NAME = Pattern.compile("[a-z0-9_]{1,512}");
    private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2,3}(_[A-Z]{2})?");
    private static final Pattern VARIABLE = Pattern.compile("\\{([a-z]+)}");

    public NoticeTemplate {
        if (kind == null) {
            throw new InvalidTemplateException("The kind of notice is required");
        }
        language = language == null ? DEFAULT_LANGUAGE : language.strip();
        if (!LANGUAGES.contains(language)) {
            throw new InvalidTemplateException("Notices are written in one of " + LANGUAGES);
        }
        whatsappTemplate = whatsappTemplate == null ? "" : whatsappTemplate.strip();
        whatsappLanguage = whatsappLanguage == null ? "" : whatsappLanguage.strip();
        emailSubject = emailSubject == null ? "" : emailSubject.strip();
        emailBody = emailBody == null ? "" : emailBody.strip();
        if (!TEMPLATE_NAME.matcher(whatsappTemplate).matches()) {
            throw new InvalidTemplateException("The WhatsApp template name is written as in WhatsApp Manager: "
                    + "lowercase letters, digits and underscores");
        }
        if (!LANGUAGE.matcher(whatsappLanguage).matches()) {
            throw new InvalidTemplateException("The template language is a code such as es_MX or es");
        }
        if (emailSubject.isEmpty() || emailSubject.length() > MAX_SUBJECT) {
            throw new InvalidTemplateException("The email subject is required, up to %d characters"
                    .formatted(MAX_SUBJECT));
        }
        if (emailBody.isEmpty() || emailBody.length() > MAX_BODY) {
            throw new InvalidTemplateException("The email text is required, up to %d characters".formatted(MAX_BODY));
        }
        Matcher variables = VARIABLE.matcher(emailSubject + " " + emailBody);
        while (variables.find()) {
            if (!VARIABLES.contains(variables.group(1))) {
                throw new InvalidTemplateException("Unknown variable {%s}; the available ones are %s"
                        .formatted(variables.group(1), VARIABLES));
            }
        }
    }

    /** A Spanish template. */
    public NoticeTemplate(NoticeKind kind, boolean enabled, String whatsappTemplate, String whatsappLanguage,
            String emailSubject, String emailBody) {
        this(kind, DEFAULT_LANGUAGE, enabled, whatsappTemplate, whatsappLanguage, emailSubject, emailBody);
    }

    /** Which template a notice uses: its kind in the customer's language. */
    public record Key(NoticeKind kind, String language) {
    }

    public Key key() {
        return new Key(kind, language);
    }

    public static NoticeTemplate defaults(NoticeKind kind) {
        return defaults(kind, DEFAULT_LANGUAGE);
    }

    /**
     * What a kind says until the organization changes it. The WhatsApp names are the ones the setup guide asks to
     * create in WhatsApp Manager; an English template is a translation of the same name, in {@code en_US}.
     */
    public static NoticeTemplate defaults(NoticeKind kind, String language) {
        return "en".equals(language) ? english(kind) : spanish(kind);
    }

    private static NoticeTemplate spanish(NoticeKind kind) {
        return switch (kind) {
            case ROUTE_STARTED -> new NoticeTemplate(kind, true, "ruta_iniciada", "es_MX",
                    "Tu pedido de {empresa} llega hoy",
                    """
                    Hola {cliente}:

                    Tu pedido de {empresa} va en camino y llega hoy entre las {hora}.
                    Sigue la entrega en vivo: {enlace}""");
            case NEXT_STOP -> new NoticeTemplate(kind, true, "siguiente_parada", "es_MX",
                    "{empresa}: eres la siguiente entrega",
                    """
                    Hola {cliente}:

                    Eres la siguiente entrega de {empresa}. Llegamos cerca de las {hora}.
                    Mira el camión en el mapa: {enlace}""");
            case DELIVERED -> new NoticeTemplate(kind, true, "entrega_realizada", "es_MX",
                    "{empresa}: entregamos tu pedido",
                    """
                    Hola {cliente}:

                    Entregamos tu pedido {pedidos}. Gracias por tu preferencia.
                    Mira el comprobante y califica la entrega aquí: {enlace}""");
            case FAILED -> new NoticeTemplate(kind, true, "entrega_fallida", "es_MX",
                    "{empresa}: no pudimos entregar tu pedido",
                    """
                    Hola {cliente}:

                    Hoy no pudimos entregar tu pedido de {empresa}. Motivo: {motivo}.
                    Nos pondremos en contacto contigo para reprogramarlo.""");
            case OFFICE_REPLY -> new NoticeTemplate(kind, true, "respuesta_oficina", "es_MX",
                    "{empresa} respondió tu mensaje",
                    """
                    Hola {cliente}:

                    {empresa} respondió tu mensaje: {respuesta}
                    Mira tu entrega: {enlace}""");
            case ETA_CHANGED -> new NoticeTemplate(kind, true, "nueva_hora", "es_MX",
                    "{empresa}: cambió la hora de tu entrega",
                    """
                    Hola {cliente}:

                    La entrega de {empresa} cambió de hora: ahora llega entre las {hora}.
                    Síguela en vivo: {enlace}""");
            case DISPATCH_ALERT -> new NoticeTemplate(kind, true, "alerta_despacho", "es_MX",
                    "{empresa}: {alerta}",
                    """
                    Alerta de {empresa}: {alerta}
                    Ábrela en Monitoreo: {enlace}""");
            case SUGGESTED_ORDER -> new NoticeTemplate(kind, true, "pedido_sugerido", "es_MX",
                    "{empresa}: ¿te mandamos lo de siempre?",
                    """
                    Hola {cliente}:

                    ¿Te mandamos lo de siempre? {cantidades}.
                    Confírmalo, cambia las cantidades o dinos «esta vez no» antes de las {hora}: {enlace}""");
        };
    }

    private static NoticeTemplate english(NoticeKind kind) {
        return switch (kind) {
            case ROUTE_STARTED -> new NoticeTemplate(kind, "en", true, "ruta_iniciada", "en_US",
                    "Your {empresa} order arrives today",
                    """
                    Hi {cliente},

                    Your {empresa} order is on its way and arrives today between {hora}.
                    Follow the delivery live: {enlace}""");
            case NEXT_STOP -> new NoticeTemplate(kind, "en", true, "siguiente_parada", "en_US",
                    "{empresa}: you are the next delivery",
                    """
                    Hi {cliente},

                    You are {empresa}'s next delivery. We arrive around {hora}.
                    See the truck on the map: {enlace}""");
            case DELIVERED -> new NoticeTemplate(kind, "en", true, "entrega_realizada", "en_US",
                    "{empresa}: your order was delivered",
                    """
                    Hi {cliente},

                    We delivered your order {pedidos}. Thank you for your business.
                    See the receipt and rate the delivery here: {enlace}""");
            case FAILED -> new NoticeTemplate(kind, "en", true, "entrega_fallida", "en_US",
                    "{empresa}: we could not deliver your order",
                    """
                    Hi {cliente},

                    We could not deliver your {empresa} order today. Reason: {motivo}.
                    We will contact you to reschedule it.""");
            case OFFICE_REPLY -> new NoticeTemplate(kind, "en", true, "respuesta_oficina", "en_US",
                    "{empresa} answered your message",
                    """
                    Hi {cliente},

                    {empresa} answered your message: {respuesta}
                    See your delivery: {enlace}""");
            case ETA_CHANGED -> new NoticeTemplate(kind, "en", true, "nueva_hora", "en_US",
                    "{empresa}: your delivery time changed",
                    """
                    Hi {cliente},

                    Your {empresa} delivery has a new time: it now arrives between {hora}.
                    Follow it live: {enlace}""");
            case DISPATCH_ALERT -> new NoticeTemplate(kind, "en", true, "alerta_despacho", "en_US",
                    "{empresa}: {alerta}",
                    """
                    {empresa} alert: {alerta}
                    Open it in Monitoring: {enlace}""");
            case SUGGESTED_ORDER -> new NoticeTemplate(kind, "en", true, "pedido_sugerido", "en_US",
                    "{empresa}: shall we send the usual?",
                    """
                    Hi {cliente},

                    Shall we send the usual? {cantidades}.
                    Confirm it, change the quantities or tell us "not this time" before {hora}: {enlace}""");
        };
    }

    public String renderSubject(Map<String, String> values) {
        // A subject is one line
        return render(emailSubject, values).replaceAll("\\s+", " ").strip();
    }

    public String renderBody(Map<String, String> values) {
        return render(emailBody, values);
    }

    private static String render(String text, Map<String, String> values) {
        return VARIABLE.matcher(text).replaceAll(match ->
                Matcher.quoteReplacement(values.getOrDefault(match.group(1), "")));
    }
}
