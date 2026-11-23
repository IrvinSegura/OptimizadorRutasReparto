package com.irvinsegura.routeplanner.notifications.domain.model;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How values read inside a notice, in the customer's language (Spanish unless it is {@code en}).
 */
public final class NoticeTexts {

    /** Half of the range announced when the route starts: wide enough to hold until the next notice. */
    public static final Duration RANGE_MARGIN = Duration.ofMinutes(15);

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final int ROUND_MINUTES = 5;

    private static final Map<String, String> FAILURE_REASONS = Map.of(
            "CUSTOMER_CLOSED", "el negocio estaba cerrado",
            "CUSTOMER_ABSENT", "no había quien recibiera",
            "ORDER_REJECTED", "se rechazó el pedido",
            "NO_PAYMENT", "no se pudo cobrar",
            "WRONG_ADDRESS", "no encontramos la dirección",
            "NO_ACCESS", "no hubo acceso al lugar",
            "OUT_OF_TIME", "llegamos fuera de tu horario",
            "VEHICLE_PROBLEM", "el camión tuvo un problema",
            "OTHER", "un imprevisto en la ruta");

    private static final Map<String, String> FAILURE_REASONS_EN = Map.of(
            "CUSTOMER_CLOSED", "the store was closed",
            "CUSTOMER_ABSENT", "nobody was there to receive it",
            "ORDER_REJECTED", "the order was rejected",
            "NO_PAYMENT", "the payment could not be collected",
            "WRONG_ADDRESS", "we could not find the address",
            "NO_ACCESS", "we could not get into the place",
            "OUT_OF_TIME", "we arrived outside your hours",
            "VEHICLE_PROBLEM", "the truck had a problem",
            "OTHER", "something came up on the route");

    private NoticeTexts() {
    }

    /**
     * "10:40 y 11:10": the estimate with a margin on each side, on five-minute marks.
     */
    public static String range(Instant estimate, ZoneId zone) {
        return range(estimate, zone, NoticeTemplate.DEFAULT_LANGUAGE);
    }

    /** "10:40 y 11:10", or "10:40 and 11:10" in English. */
    public static String range(Instant estimate, ZoneId zone, String language) {
        ZonedDateTime from = roundDown(estimate.minus(RANGE_MARGIN).atZone(zone));
        ZonedDateTime to = roundUp(estimate.plus(RANGE_MARGIN).atZone(zone));
        return HOUR.format(from) + (english(language) ? " and " : " y ") + HOUR.format(to);
    }

    /**
     * "10:55": the estimate on the nearest five-minute mark.
     */
    public static String around(Instant estimate, ZoneId zone) {
        ZonedDateTime time = estimate.atZone(zone).truncatedTo(ChronoUnit.MINUTES);
        int minute = time.getMinute();
        int nearest = Math.round(minute / (float) ROUND_MINUTES) * ROUND_MINUTES;
        return HOUR.format(time.plusMinutes(nearest - minute));
    }

    public static String failureReason(String code) {
        return failureReason(code, NoticeTemplate.DEFAULT_LANGUAGE);
    }

    public static String failureReason(String code, String language) {
        Map<String, String> reasons = english(language) ? FAILURE_REASONS_EN : FAILURE_REASONS;
        return reasons.getOrDefault(code, reasons.get("OTHER"));
    }

    /**
     * "123, 124" for the orders' references, or "de Abarrotes Lupita" when they have none, so "tu pedido {pedidos}"
     * reads well either way.
     */
    public static String orders(List<String> orderRefs, String organizationName) {
        return orders(orderRefs, organizationName, NoticeTemplate.DEFAULT_LANGUAGE);
    }

    /** In English "from Abarrotes Lupita", so "your order {pedidos}" reads well too. */
    public static String orders(List<String> orderRefs, String organizationName, String language) {
        return orderRefs.isEmpty() ? (english(language) ? "from " : "de ") + organizationName
                : String.join(", ", orderRefs);
    }

    /**
     * What an alert says to a dispatcher away from the panel, in one line: "Camión 3: Abarrotes Lupita llegará 25 min
     * tarde".
     */
    public static String alert(DispatchAlert alert) {
        String vehicle = alert.vehicleName();
        String customer = alert.customerName() == null ? "su siguiente parada" : alert.customerName();
        return switch (alert.kind()) {
            case RUNNING_LATE -> "%s: %s llegará %d min tarde".formatted(vehicle, customer,
                    alert.minutesLate() == null ? 1 : alert.minutesLate());
            case OFF_ROUTE -> "%s se desvió %d m de su ruta%s".formatted(vehicle,
                    alert.distanceMeters() == null ? 0 : alert.distanceMeters(),
                    alert.customerName() == null ? "" : ", rumbo a " + alert.customerName());
            case OUTSIDE_GEOFENCE -> "%s registró la entrega a %s lejos del cliente".formatted(vehicle, customer);
            case STOP_FAILED -> "%s no pudo entregar a %s: %s".formatted(vehicle, customer,
                    failureReason(alert.reason()));
            case CUSTOMER_REQUEST -> "%s escribió desde su seguimiento (%s)".formatted(customer, vehicle);
            case VEHICLE_CHECK -> "%s salió con fallas en la revisión: %s".formatted(vehicle,
                    checkItems(alert.reason()));
        };
    }

    private static final Map<String, String> CHECK_ITEMS = Map.of(
            "TIRES", "llantas",
            "LIGHTS", "luces",
            "BRAKES", "frenos",
            "FLUIDS", "aceite y líquidos",
            "FUEL", "combustible",
            "DOCUMENTS", "documentos",
            "CARGO_AREA", "caja de carga");

    /** "llantas, luces" from "TIRES,LIGHTS". */
    public static String checkItems(String codes) {
        if (codes == null || codes.isBlank()) {
            return "sin detalle";
        }
        return java.util.Arrays.stream(codes.split(","))
                .map(code -> CHECK_ITEMS.getOrDefault(code.strip(), code.strip()))
                .collect(java.util.stream.Collectors.joining(", "));
    }

    private static boolean english(String language) {
        return "en".equals(language);
    }

    /**
     * "12 kg · 3 cajas" for quantities in base units (grams, cubic centimeters, pieces), one per capacity dimension;
     * dimensions with nothing are left out.
     */
    public static String quantities(List<String> dimensions, List<Long> values, String language) {
        boolean english = english(language);
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < Math.min(dimensions.size(), values.size()); i++) {
            long value = values.get(i) == null ? 0 : values.get(i);
            if (value <= 0) {
                continue;
            }
            String dimension = dimensions.get(i);
            double factor = switch (dimension) {
                case "WEIGHT" -> 1_000d;
                case "VOLUME" -> 1_000_000d;
                default -> 1d;
            };
            double amount = value / factor;
            boolean one = amount == 1d;
            String unit = switch (dimension) {
                case "WEIGHT" -> "kg";
                case "VOLUME" -> "m³";
                case "BOXES" -> english ? (one ? "box" : "boxes") : (one ? "caja" : "cajas");
                case "PALLETS" -> english ? (one ? "pallet" : "pallets") : (one ? "tarima" : "tarimas");
                case "UNITS" -> english ? (one ? "piece" : "pieces") : (one ? "pieza" : "piezas");
                default -> dimension.toLowerCase(Locale.ROOT);
            };
            NumberFormat format = NumberFormat.getNumberInstance(
                    english ? Locale.US : Locale.forLanguageTag("es-MX"));
            format.setMaximumFractionDigits(2);
            parts.add(format.format(amount) + " " + unit);
        }
        return String.join(" · ", parts);
    }

    /**
     * "21:00": a time of day, such as until when a store can answer.
     */
    public static String clock(Instant at, ZoneId zone) {
        return HOUR.format(at.atZone(zone));
    }

    /**
     * Just the first name: the page tells the customer who is coming without publishing the driver's full name.
     */
    public static String firstName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return name.strip().split("\\s+")[0];
    }

    private static ZonedDateTime roundDown(ZonedDateTime time) {
        ZonedDateTime minutes = time.truncatedTo(ChronoUnit.MINUTES);
        return minutes.minusMinutes(minutes.getMinute() % ROUND_MINUTES);
    }

    private static ZonedDateTime roundUp(ZonedDateTime time) {
        ZonedDateTime down = roundDown(time);
        return down.equals(time) ? down : down.plusMinutes(ROUND_MINUTES);
    }
}
