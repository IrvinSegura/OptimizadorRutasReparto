package com.irvinsegura.routeplanner.planning.infrastructure.pdf;

import java.util.Locale;
import java.util.Map;

/**
 * The words printed on route documents, in Spanish for organizations that work in Spanish and in English otherwise.
 */
record DocumentLabels(
        String routeSheet,
        String loadManifest,
        String published,
        String draft,
        String scenario,
        String vehicle,
        String driver,
        String depot,
        String leaves,
        String returns,
        String distance,
        String driving,
        String stops,
        String orders,
        String amountDue,
        String sequence,
        String arrives,
        String window,
        String customer,
        String deliver,
        String collect,
        String charge,
        String receivedBy,
        String anyTime,
        String startsAt,
        String late,
        String phone,
        String access,
        String loadSequence,
        String stop,
        String quantity,
        String loadingHint,
        String dimension,
        String capacity,
        String onDeparture,
        String peakOnRoute,
        String use,
        String pickups,
        String total,
        String startOdometer,
        String endOdometer,
        String dispatcher,
        String loadedBy,
        String checkedBy,
        String page,
        String generated,
        String routeSheetFile,
        String loadManifestFile,
        String allRoutesFile,
        Map<String, String[]> dimensions) {

    private static final DocumentLabels SPANISH = new DocumentLabels(
            "Hoja de ruta", "Manifiesto de carga", "Plan publicado", "BORRADOR · no publicado", "Escenario",
            "Vehículo", "Chofer", "Almacén", "Salida", "Regreso", "Distancia", "Manejo", "Paradas", "Pedidos",
            "Por cobrar", "#", "Llegada", "Ventana", "Cliente", "Entrega", "Recoge", "Cobrar",
            "Recibió (firma)", "Todo el día", "inicia %s", "%d min tarde", "Tel.", "Acceso", "Carga",
            "Parada", "Cantidad",
            "Cargue en este orden: lo primero que sube va al fondo y se entrega al final; la parada 1 queda junto "
                    + "a la puerta.",
            "Dimensión", "Capacidad", "Al salir", "Máximo en ruta", "Uso",
            "Recolecciones: deje espacio para lo que regresa", "Total", "Km inicial", "Km final", "Despachador",
            "Cargó", "Revisó (chofer)", "Página %d de %d", "Generado %s", "hoja-de-ruta", "manifiesto-de-carga",
            "rutas",
            Map.of("WEIGHT", new String[] {"Peso", "kg"}, "VOLUME", new String[] {"Volumen", "m³"},
                    "BOXES", new String[] {"Cajas", "cajas"}, "PALLETS", new String[] {"Tarimas", "tarimas"},
                    "UNITS", new String[] {"Piezas", "pzas"}));

    private static final DocumentLabels ENGLISH = new DocumentLabels(
            "Route sheet", "Load manifest", "Published plan", "DRAFT · not published", "Scenario", "Vehicle",
            "Driver", "Depot", "Leaves", "Returns", "Distance", "Driving", "Stops", "Orders", "To collect", "#",
            "Arrives", "Window", "Customer", "Deliver", "Pick up", "Collect", "Received by",
            "Any time", "starts %s", "%d min late", "Phone", "Access", "Load", "Stop", "Quantity",
            "Load in this order: what goes on first goes to the back and is delivered last; stop 1 ends up by the "
                    + "door.",
            "Dimension", "Capacity", "On departure", "Peak on route", "Use",
            "Pickups: leave room for what comes back", "Total", "Start odometer", "End odometer", "Dispatcher",
            "Loaded by", "Checked by (driver)", "Page %d of %d", "Generated %s", "route-sheet", "load-manifest",
            "routes",
            Map.of("WEIGHT", new String[] {"Weight", "kg"}, "VOLUME", new String[] {"Volume", "m³"},
                    "BOXES", new String[] {"Boxes", "boxes"}, "PALLETS", new String[] {"Pallets", "pallets"},
                    "UNITS", new String[] {"Units", "units"}));

    static DocumentLabels of(Locale locale) {
        return "es".equals(locale.getLanguage()) ? SPANISH : ENGLISH;
    }

    String dimensionName(String dimension) {
        return dimensions.getOrDefault(dimension, new String[] {dimension, ""})[0];
    }

    String dimensionUnit(String dimension) {
        return dimensions.getOrDefault(dimension, new String[] {dimension, ""})[1];
    }
}
