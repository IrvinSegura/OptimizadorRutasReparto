package com.irvinsegura.routeplanner.orders.application;

import com.irvinsegura.routeplanner.orders.domain.model.InvalidOrderException;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.shared.tabular.TabularFiles.TableRow;
import com.irvinsegura.routeplanner.shared.domain.Decimals;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reads quantities from spreadsheet columns in the units people use (kg, m³, boxes) and converts them to the base
 * units of each capacity dimension (g, cm³, pieces), in the organization's dimension order.
 */
final class DemandColumns {

    private record Column(List<String> aliases, long factor) {
    }

    private static final Map<String, Column> BY_DIMENSION = Map.of(
            "WEIGHT", new Column(List.of("peso_kg", "kg", "peso", "weight_kg", "weight"), 1_000),
            "VOLUME", new Column(List.of("volumen_m3", "m3", "volumen", "volume_m3", "volume"), 1_000_000),
            "BOXES", new Column(List.of("cajas", "boxes"), 1),
            "PALLETS", new Column(List.of("tarimas", "pallets"), 1),
            "UNITS", new Column(List.of("piezas", "unidades", "units", "pieces"), 1));

    private DemandColumns() {
    }

    /**
     * @param prefix {@code ""} for what is delivered, {@code "recoleccion_"} for what is collected
     */
    static List<Long> read(TableRow row, OperatingSettings settings, String prefix) {
        List<Long> values = new ArrayList<>();
        for (String dimension : settings.capacityDimensions()) {
            Column column = BY_DIMENSION.get(dimension);
            String text = column == null ? null : row.get(column.aliases().stream()
                    .flatMap(alias -> prefix.isEmpty()
                            ? java.util.stream.Stream.of(alias)
                            : java.util.stream.Stream.of(prefix + alias, "retorno_" + alias, "pickup_" + alias))
                    .toArray(String[]::new));
            values.add(text == null ? 0L : toBaseUnits(text, column.factor(), column.aliases().getFirst()));
        }
        return values;
    }

    private static long toBaseUnits(String text, long factor, String column) {
        try {
            BigDecimal amount = new BigDecimal(text.replace(" ", "").replace(',', '.'));
            if (amount.signum() < 0) {
                throw new InvalidOrderException("Quantities cannot be negative");
            }
            if (!Decimals.bounded(amount)) {
                throw new InvalidOrderException("%s is out of range: %s".formatted(column, text));
            }
            return amount.multiply(BigDecimal.valueOf(factor)).setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new InvalidOrderException("%s must be a number, not %s".formatted(column, text));
        }
    }
}
