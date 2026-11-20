package com.irvinsegura.routeplanner.analytics.infrastructure.excel;

import java.util.Locale;
import java.util.Map;

/**
 * The words of the results workbook, in Spanish for organizations that work in Spanish and in English otherwise.
 */
record WorkbookLabels(
        String title,
        String period,
        String summarySheet,
        String daysSheet,
        String driversSheet,
        String customersSheet,
        String stopsSheet,
        String indicator,
        String value,
        String routes,
        String routesCompleted,
        String vehicles,
        String stops,
        String visited,
        String delivered,
        String failed,
        String late,
        String onTime,
        String otif,
        String failureRate,
        String averageDelay,
        String plannedKm,
        String plannedKmMeasured,
        String drivenKm,
        String cost,
        String costPerDelivery,
        String utilization,
        String rating,
        String ratings,
        String failureReason,
        String topReason,
        String date,
        String driver,
        String vehicle,
        String code,
        String customer,
        String status,
        String plannedArrival,
        String arrived,
        String completed,
        String inFull,
        String delayMinutes,
        String serviceMinutes,
        String plannedServiceMinutes,
        String lastVisit,
        String etaAccurate,
        String etaError,
        String etaBias,
        String firstEta,
        String etaErrorMinutes,
        String yes,
        String no,
        Map<String, String> reasons,
        Map<String, String> statuses) {

    private static final WorkbookLabels SPANISH = new WorkbookLabels(
            "Resultados", "Periodo", "Resumen", "Por día", "Choferes", "Clientes", "Paradas",
            "Indicador", "Valor", "Rutas", "Rutas terminadas", "Vehículos", "Paradas", "Visitadas", "Entregadas",
            "Fallidas", "Tarde", "A tiempo", "OTIF (a tiempo y completas)", "Tasa de fallo",
            "Desfase vs. plan (min)", "Km planeados", "Km planeados (rutas medidas)", "Km recorridos", "Costo",
            "Costo por entrega", "Utilización de carga", "Calificación promedio", "Calificaciones",
            "Motivo de fallo", "Motivo más común", "Fecha", "Chofer", "Vehículo", "Código", "Cliente", "Estado",
            "Llegada planeada", "Llegó", "Terminó", "Completa", "Desfase (min)", "Servicio real (min)",
            "Servicio planeado (min)", "Última visita", "ETA acertada (±15 min)", "Error medio de ETA (min)",
            "Sesgo de ETA (min, + llega después)", "ETA al iniciar", "Error de ETA (min)", "Sí", "No",
            Map.of("CUSTOMER_CLOSED", "Cliente cerrado", "CUSTOMER_ABSENT", "No estaba quien recibe",
                    "ORDER_REJECTED", "Rechazó el pedido", "NO_PAYMENT", "Sin pago", "WRONG_ADDRESS",
                    "Dirección equivocada", "NO_ACCESS", "Sin acceso", "OUT_OF_TIME", "Fuera de horario",
                    "VEHICLE_PROBLEM", "Problema con el vehículo", "OTHER", "Otro"),
            Map.of("PENDING", "Pendiente", "ARRIVED", "En la parada", "DELIVERED", "Entregada",
                    "PARTIALLY_DELIVERED", "Entrega parcial", "FAILED", "No entregada", "SKIPPED", "Pospuesta"));

    private static final WorkbookLabels ENGLISH = new WorkbookLabels(
            "Results", "Period", "Summary", "By day", "Drivers", "Customers", "Stops",
            "Indicator", "Value", "Routes", "Routes finished", "Vehicles", "Stops", "Visited", "Delivered",
            "Failed", "Late", "On time", "OTIF (on time, in full)", "Failure rate", "Delay vs. plan (min)",
            "Planned km", "Planned km (measured routes)", "Driven km", "Cost", "Cost per delivery",
            "Load utilization", "Average rating", "Ratings", "Failure reason", "Most common reason", "Date",
            "Driver", "Vehicle", "Code", "Customer", "Status", "Planned arrival", "Arrived", "Finished", "In full",
            "Delay (min)", "Actual service (min)", "Planned service (min)", "Last visit", "ETA right (±15 min)",
            "Average ETA error (min)", "ETA bias (min, + arrives later)", "ETA at start", "ETA error (min)", "Yes",
            "No",
            Map.of("CUSTOMER_CLOSED", "Customer closed", "CUSTOMER_ABSENT", "Nobody to receive",
                    "ORDER_REJECTED", "Order rejected", "NO_PAYMENT", "No payment", "WRONG_ADDRESS",
                    "Wrong address", "NO_ACCESS", "No access", "OUT_OF_TIME", "Out of hours", "VEHICLE_PROBLEM",
                    "Vehicle problem", "OTHER", "Other"),
            Map.of("PENDING", "Pending", "ARRIVED", "At the stop", "DELIVERED", "Delivered",
                    "PARTIALLY_DELIVERED", "Partly delivered", "FAILED", "Not delivered", "SKIPPED", "Postponed"));

    static WorkbookLabels of(Locale locale) {
        return locale != null && "es".equals(locale.getLanguage()) ? SPANISH : ENGLISH;
    }

    String reason(String code) {
        return code == null ? null : reasons.getOrDefault(code, code);
    }

    String status(String code) {
        return code == null ? null : statuses.getOrDefault(code, code);
    }
}
