package com.irvinsegura.routeplanner.notifications.domain.model;

import java.util.List;

/**
 * Why a customer hears from the organization. Each kind fills its approved WhatsApp template's body variables
 * {{1}}, {{2}}… with the values named in {@link #parameters()}, in that order.
 */
public enum NoticeKind {

    /** The route left the depot: "your order arrives today between 10:40 and 11:10". */
    ROUTE_STARTED(List.of("cliente", "empresa", "hora", "enlace")),

    /** The customer is the next stop: the truck can be followed on the map. */
    NEXT_STOP(List.of("cliente", "empresa", "hora", "enlace")),

    /** Delivered (whole or in part): the receipt and the invitation to rate. */
    DELIVERED(List.of("cliente", "empresa", "pedidos", "enlace")),

    /** The delivery could not be made, with the reason. */
    FAILED(List.of("cliente", "empresa", "motivo")),

    /** The office answers what the customer asked or reported from the tracking page. */
    OFFICE_REPLY(List.of("cliente", "empresa", "respuesta", "enlace")),

    /** The estimate moved well away from what the customer was told: the new time. */
    ETA_CHANGED(List.of("cliente", "empresa", "hora", "enlace")),

    /** To the dispatcher, not a customer: an alert raised in the panel, for whoever is away from it. */
    DISPATCH_ALERT(List.of("empresa", "alerta", "enlace")),

    /**
     * The day before the store usually orders: "shall we send the usual? 12 kg · 3 boxes", with the time to answer by
     * and the store's own link to confirm, change or skip it.
     */
    SUGGESTED_ORDER(List.of("cliente", "empresa", "cantidades", "hora", "enlace"));

    private final List<String> parameters;

    NoticeKind(List<String> parameters) {
        this.parameters = parameters;
    }

    /**
     * The variables of the approved WhatsApp template, in the order of {{1}}, {{2}}…
     */
    public List<String> parameters() {
        return parameters;
    }
}
