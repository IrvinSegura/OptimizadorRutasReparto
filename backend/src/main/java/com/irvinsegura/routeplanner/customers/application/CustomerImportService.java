package com.irvinsegura.routeplanner.customers.application;

import com.irvinsegura.routeplanner.customers.domain.model.Address;
import com.irvinsegura.routeplanner.customers.domain.model.Customer;
import com.irvinsegura.routeplanner.customers.domain.model.CustomerLocation;
import com.irvinsegura.routeplanner.customers.domain.model.WeeklyWindows;
import com.irvinsegura.routeplanner.customers.domain.port.CustomerRepository;
import com.irvinsegura.routeplanner.customers.domain.port.LocationRepository;
import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tabular.ImportReport;
import com.irvinsegura.routeplanner.shared.tabular.ImportReport.RowError;
import com.irvinsegura.routeplanner.shared.tabular.TabularFiles;
import com.irvinsegura.routeplanner.shared.tabular.TabularFiles.Table;
import com.irvinsegura.routeplanner.shared.tabular.TabularFiles.TableRow;
import java.time.Clock;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Imports customers from a spreadsheet, one row per customer and its main location. A code that already exists
 * updates that customer, so the same export can be imported again every week. All or nothing, unless asked to skip
 * the rows with errors and save the rest.
 *
 * <p>Columns (Spanish or English): {@code codigo/code}, {@code nombre/name}, {@code contacto}, {@code telefono},
 * {@code correo}, {@code direccion}, {@code colonia}, {@code cp}, {@code ciudad/municipio}, {@code estado},
 * {@code latitud}, {@code longitud}, {@code ventanas} ("08:00-11:00 16:00-18:00"), {@code dias} ("L-S"),
 * {@code minutos_servicio}, {@code requisitos} ("refrigeracion rampa") and {@code notas}.
 */
@Service
public class CustomerImportService {

    private final CustomerRepository customers;
    private final LocationRepository locations;
    private final CustomerService customerService;
    private final Clock clock;

    CustomerImportService(CustomerRepository customers, LocationRepository locations, CustomerService customerService,
            Clock clock) {
        this.customers = customers;
        this.locations = locations;
        this.customerService = customerService;
        this.clock = clock;
    }

    /**
     * @param skipInvalid save the rows without errors even if others have them; otherwise any error saves nothing
     */
    @Transactional
    public ImportReport importFile(String fileName, byte[] content, boolean dryRun, boolean skipInvalid) {
        Table table = TabularFiles.read(fileName, content);
        List<RowError> errors = new ArrayList<>();
        List<ParsedRow> parsed = new ArrayList<>();
        Map<String, Integer> firstLines = new HashMap<>();
        Set<String> repeated = new HashSet<>();
        for (TableRow row : table.rows()) {
            ParsedRow result = parse(row, errors);
            if (result != null && firstLines.putIfAbsent(result.code(), row.line()) != null) {
                errors.add(new RowError(row.line(), "codigo", "The code %s appears twice in the file"
                        .formatted(result.code())));
                repeated.add(result.code());
            } else if (result != null) {
                parsed.add(result);
            }
        }
        // Which of the repeated rows is right is not for the import to guess: none of them is saved
        for (String code : repeated) {
            errors.add(new RowError(firstLines.get(code), "codigo", "The code %s appears twice in the file"
                    .formatted(code)));
        }
        errors.sort(Comparator.comparingInt(RowError::line));
        parsed.removeIf(row -> repeated.contains(row.code()));
        Set<String> seenCodes = firstLines.keySet();
        if (table.rows().isEmpty()) {
            errors.add(new RowError(0, null, "The file has no rows"));
        }
        Map<String, Customer> existing = customers.findByCodes(seenCodes);
        int updated = (int) parsed.stream().filter(row -> existing.containsKey(row.code())).count();
        int created = parsed.size() - updated;
        if (dryRun || parsed.isEmpty() || (!errors.isEmpty() && !skipInvalid)) {
            return ImportReport.of(dryRun, false, table.rows().size(), created, updated, errors);
        }
        List<CustomerLocation> saved = new ArrayList<>();
        Map<java.util.UUID, CustomerLocation> mainLocations = locations.mainLocations(
                existing.values().stream().map(Customer::id).toList());
        for (ParsedRow row : parsed) {
            Customer current = existing.get(row.code());
            if (current == null) {
                Customer customer = new Customer(Ids.newId(), row.code(), row.name(), row.contact(), row.phone(),
                        row.email(), clock.instant());
                customers.insert(customer);
                CustomerLocation location = CustomerLocation.create(Ids.newId(), customer.id(), null, row.address(),
                        row.point(), row.serviceSeconds(), row.notes(), row.skills(), row.windows());
                locations.insert(location);
                saved.add(location);
            } else {
                customers.update(current.withDetails(row.name(), row.contact(), row.phone(), row.email()));
                CustomerLocation main = mainLocations.get(current.id());
                CustomerLocation location;
                if (main == null) {
                    location = CustomerLocation.create(Ids.newId(), current.id(), null, row.address(), row.point(),
                            row.serviceSeconds(), row.notes(), row.skills(), row.windows());
                    locations.insert(location);
                } else {
                    location = main.edited(main.label(), row.address(), row.point(), row.serviceSeconds(), row.notes(),
                            row.skills(), row.windows());
                    locations.update(location);
                }
                saved.add(location);
            }
        }
        customerService.geocodeLater(saved);
        return ImportReport.of(false, true, table.rows().size(), created, updated, errors);
    }

    private ParsedRow parse(TableRow row, List<RowError> errors) {
        int before = errors.size();
        String code = row.get("codigo", "code", "clave", "codigo_cliente");
        String name = row.get("nombre", "name", "cliente", "razon_social");
        if (code == null) {
            errors.add(new RowError(row.line(), "codigo", "The customer code is missing"));
        }
        if (name == null) {
            errors.add(new RowError(row.line(), "nombre", "The name is missing"));
        }
        Address address = field(row, errors, "direccion", () -> new Address(
                row.get("direccion", "address", "calle", "domicilio"), row.get("colonia", "neighborhood"),
                row.get("cp", "codigo_postal", "postal_code"), row.get("ciudad", "municipio", "city"),
                row.get("estado", "state")));
        GeoPoint point = field(row, errors, "latitud", () -> point(row));
        Integer serviceSeconds = field(row, errors, "minutos_servicio", () -> serviceSeconds(row));
        Set<VehicleSkill> skills = field(row, errors, "requisitos",
                () -> VehicleSkill.parseList(row.get("requisitos", "skills", "required_skills")));
        WeeklyWindows windows = field(row, errors, "ventanas", () -> {
            List<TimeWindow> daily = TimeWindow.parseList(row.get("ventanas", "windows", "horario"));
            Set<DayOfWeek> days = WeeklyWindows.parseDays(row.get("dias", "days"));
            return daily.isEmpty() ? WeeklyWindows.none() : WeeklyWindows.sameOn(days, daily);
        });
        if (errors.size() > before) {
            return null;
        }
        String notes = row.get("notas", "notes", "indicaciones");
        Customer check = field(row, errors, "nombre", () -> new Customer(Ids.newId(), code, name,
                row.get("contacto", "contact"), row.get("telefono", "phone", "celular"), row.get("correo", "email"),
                clock.instant()));
        field(row, errors, "notas", () -> CustomerLocation.create(Ids.newId(), Ids.newId(), null, address, point,
                serviceSeconds, notes, skills, windows));
        if (errors.size() > before) {
            return null;
        }
        return new ParsedRow(check.code(), check.name(), check.contactName(), check.phone(), check.email(), address,
                point, serviceSeconds, notes, skills, windows);
    }

    private static GeoPoint point(TableRow row) {
        String latitude = row.get("latitud", "latitude", "lat");
        String longitude = row.get("longitud", "longitude", "lng", "lon");
        if (latitude == null && longitude == null) {
            return null;
        }
        if (latitude == null || longitude == null) {
            throw new com.irvinsegura.routeplanner.customers.domain.model.InvalidCustomerException(
                    "Give both latitude and longitude, or neither");
        }
        try {
            return new GeoPoint(Double.parseDouble(latitude.replace(',', '.')),
                    Double.parseDouble(longitude.replace(',', '.')));
        } catch (NumberFormatException e) {
            throw new com.irvinsegura.routeplanner.customers.domain.model.InvalidCustomerException(
                    "Latitude and longitude must be numbers such as 25.6866 and -100.3161");
        }
    }

    private static int serviceSeconds(TableRow row) {
        String minutes = row.get("minutos_servicio", "service_minutes", "tiempo_servicio");
        if (minutes == null) {
            return CustomerLocation.DEFAULT_SERVICE_SECONDS;
        }
        try {
            return (int) Math.round(Double.parseDouble(minutes.replace(',', '.')) * 60);
        } catch (NumberFormatException e) {
            throw new com.irvinsegura.routeplanner.customers.domain.model.InvalidCustomerException(
                    "Service minutes must be a number");
        }
    }

    // Runs one parsing step and turns a business rule violation into a row error for that column
    private static <T> T field(TableRow row, List<RowError> errors, String column, Supplier<T> step) {
        try {
            return step.get();
        } catch (DomainException e) {
            errors.add(new RowError(row.line(), column, e.getMessage()));
            return null;
        }
    }

    private record ParsedRow(String code, String name, String contact, String phone, String email, Address address,
            GeoPoint point, int serviceSeconds, String notes, Set<VehicleSkill> skills, WeeklyWindows windows) {
    }
}
