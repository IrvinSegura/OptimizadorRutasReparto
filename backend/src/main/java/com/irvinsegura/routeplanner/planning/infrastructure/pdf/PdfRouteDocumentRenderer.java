package com.irvinsegura.routeplanner.planning.infrastructure.pdf;

import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.DocumentKind;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.DocumentRequest;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RenderedDocument;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RouteSheet;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.SheetStop;
import com.irvinsegura.routeplanner.planning.domain.port.RouteDocumentRenderer;
import com.irvinsegura.routeplanner.planning.infrastructure.pdf.PdfPageFlow.Align;
import com.irvinsegura.routeplanner.planning.infrastructure.pdf.PdfPageFlow.Column;
import com.irvinsegura.routeplanner.planning.infrastructure.pdf.PdfPageFlow.Line;
import com.irvinsegura.routeplanner.planning.infrastructure.pdf.PdfPageFlow.Tone;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

/**
 * Route sheets (landscape, a row per stop with room to sign) and load manifests (portrait, a checklist in loading
 * order) on US Letter paper, the size printers in Mexico take.
 */
@Component
class PdfRouteDocumentRenderer implements RouteDocumentRenderer {

    private static final PDRectangle LETTER_LANDSCAPE =
            new PDRectangle(PDRectangle.LETTER.getHeight(), PDRectangle.LETTER.getWidth());
    private static final String DASH = "—";

    @Override
    public RenderedDocument render(DocumentRequest request) {
        Formats formats = new Formats(request);
        try (PDDocument document = new PDDocument()) {
            List<Section> sections = new ArrayList<>();
            for (RouteSheet route : request.routes()) {
                for (DocumentKind kind : request.kinds()) {
                    int first = document.getNumberOfPages();
                    try (PdfPageFlow flow = new PdfPageFlow(document,
                            kind == DocumentKind.ROUTE_SHEET ? LETTER_LANDSCAPE : PDRectangle.LETTER)) {
                        flow.newPage();
                        if (kind == DocumentKind.ROUTE_SHEET) {
                            routeSheet(flow, request, route, formats);
                        } else {
                            loadManifest(flow, request, route, formats);
                        }
                    }
                    String title = kind == DocumentKind.ROUTE_SHEET
                            ? formats.labels.routeSheet()
                            : formats.labels.loadManifest();
                    sections.add(new Section(first, document.getNumberOfPages(),
                            title + " · " + vehicle(route) + " · " + formats.shortDate(request)));
                }
            }
            footers(document, sections, request, formats);
            PDDocumentInformation info = document.getDocumentInformation();
            info.setTitle(fileStem(request, formats));
            info.setAuthor(request.organizationName());
            info.setCreator("Route planner");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            document.save(bytes);
            return new RenderedDocument(fileStem(request, formats) + ".pdf", "application/pdf", bytes.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write the route documents", e);
        }
    }

    private void routeSheet(PdfPageFlow flow, DocumentRequest request, RouteSheet route, Formats formats) {
        DocumentLabels labels = formats.labels;
        title(flow, labels.routeSheet(), request, formats);
        flow.facts(List.of(
                new String[] {labels.vehicle(), vehicle(route)},
                new String[] {labels.driver(), orDash(route.driverName())},
                new String[] {labels.depot(), orDash(route.depotName())},
                new String[] {labels.leaves(), formats.time(route.leavesAt())},
                new String[] {labels.returns(), formats.time(route.returnsAt())},
                new String[] {labels.distance(), formats.kilometers(route.distanceMeters())},
                new String[] {labels.driving(), formats.duration(route.driveSeconds())},
                new String[] {labels.stops(), String.valueOf(route.stops().size())},
                new String[] {labels.orders(), String.valueOf(route.orderCount())},
                new String[] {labels.amountDue(), formats.money(route.amountDueCents())}), 5);

        boolean collects = route.collects();
        List<Column> columns = new ArrayList<>();
        columns.add(new Column(labels.sequence(), 26, Align.CENTER));
        columns.add(new Column(labels.arrives(), 50, Align.LEFT));
        columns.add(new Column(labels.window(), 62, Align.LEFT));
        columns.add(new Column(labels.customer(), collects ? 190 : 256, Align.LEFT));
        columns.add(new Column(labels.orders(), 112, Align.LEFT));
        columns.add(new Column(labels.deliver(), 78, Align.RIGHT));
        if (collects) {
            columns.add(new Column(labels.collect(), 66, Align.RIGHT));
        }
        columns.add(new Column(labels.charge(), 60, Align.RIGHT));
        columns.add(new Column(labels.receivedBy(), 76, Align.LEFT));

        flow.startTable(columns);
        for (SheetStop stop : route.stops()) {
            List<List<Line>> cells = new ArrayList<>();
            cells.add(List.of(new Line(String.valueOf(stop.sequence()), flow.bold, 11, Tone.NORMAL)));
            cells.add(arrival(flow, stop, formats));
            cells.add(windows(flow, stop, formats));
            cells.add(customer(flow, stop, labels));
            cells.add(orders(flow, stop));
            cells.add(quantities(flow, request, stop.delivery(), formats));
            if (collects) {
                cells.add(quantities(flow, request, stop.pickup(), formats));
            }
            cells.add(List.of(new Line(stop.amountDueCents() > 0 ? formats.money(stop.amountDueCents()) : DASH,
                    flow.bold, 8.5f, Tone.NORMAL)));
            cells.add(List.of());
            flow.row(columns, cells, stop.sequence() % 2 == 0, 34);
        }
        flow.endTable();

        flow.ensure(20);
        flow.down(14);
        flow.text(labels.startOdometer() + ": ____________        " + labels.endOdometer() + ": ____________",
                flow.regular, 9, Tone.NORMAL, flow.left(), flow.y());
        flow.signatures(List.of(labels.driver(), labels.dispatcher()));
    }

    private void loadManifest(PdfPageFlow flow, DocumentRequest request, RouteSheet route, Formats formats) {
        DocumentLabels labels = formats.labels;
        title(flow, labels.loadManifest(), request, formats);
        flow.facts(List.of(
                new String[] {labels.vehicle(), vehicle(route)},
                new String[] {labels.driver(), orDash(route.driverName())},
                new String[] {labels.depot(), orDash(route.depotName())},
                new String[] {labels.leaves(), formats.time(route.leavesAt())},
                new String[] {labels.stops(), String.valueOf(route.stops().size())},
                new String[] {labels.orders(), String.valueOf(route.orderCount())}), 3);

        List<Column> capacity = List.of(
                new Column(labels.dimension(), 140, Align.LEFT),
                new Column(labels.capacity(), 100, Align.RIGHT),
                new Column(labels.onDeparture(), 100, Align.RIGHT),
                new Column(labels.peakOnRoute(), 110, Align.RIGHT),
                new Column(labels.use(), 90, Align.RIGHT));
        flow.startTable(capacity);
        List<Long> departure = route.totalDelivery();
        for (int d = 0; d < request.dimensions().size(); d++) {
            String dimension = request.dimensions().get(d);
            long limit = at(route.capacity(), d);
            long peak = at(route.peakLoad(), d);
            flow.row(capacity, List.of(
                    List.of(new Line(labels.dimensionName(dimension), flow.bold, 8.5f, Tone.NORMAL)),
                    List.of(new Line(formats.withUnit(dimension, limit), flow.regular, 8.5f, Tone.NORMAL)),
                    List.of(new Line(formats.withUnit(dimension, at(departure, d)), flow.regular, 8.5f,
                            Tone.NORMAL)),
                    List.of(new Line(formats.withUnit(dimension, peak), flow.regular, 8.5f, Tone.NORMAL)),
                    List.of(new Line(formats.percent(peak, limit), flow.bold, 8.5f,
                            peak > limit ? Tone.ALERT : Tone.NORMAL))), false, 0);
        }
        flow.endTable();

        flow.paragraph(labels.loadingHint(), flow.italic, 8.5f, Tone.MUTED);
        flow.down(6);

        List<Column> loading = List.of(
                new Column("OK", 24, Align.CHECKBOX),
                new Column(labels.loadSequence(), 40, Align.CENTER),
                new Column(labels.stop(), 44, Align.CENTER),
                new Column(labels.customer(), 192, Align.LEFT),
                new Column(labels.orders(), 120, Align.LEFT),
                new Column(labels.quantity(), 120, Align.RIGHT));
        flow.startTable(loading);
        int sequence = 0;
        for (SheetStop stop : route.loadingOrder()) {
            sequence++;
            flow.row(loading, List.of(
                    List.of(),
                    List.of(new Line(String.valueOf(sequence), flow.bold, 10, Tone.NORMAL)),
                    List.of(new Line(String.valueOf(stop.sequence()), flow.regular, 10, Tone.NORMAL)),
                    List.of(new Line(customerName(stop), flow.bold, 8.5f, Tone.NORMAL)),
                    List.of(new Line(String.join(", ", stop.orderRefs()), flow.regular, 8, Tone.NORMAL)),
                    quantities(flow, request, stop.delivery(), formats)), sequence % 2 == 0, 22);
        }
        List<Line> totals = new ArrayList<>(quantities(flow, request, departure, formats));
        totals.replaceAll(line -> new Line(line.text(), flow.bold, line.size(), line.tone()));
        flow.row(loading, List.of(List.of(), List.of(), List.of(),
                List.of(new Line(labels.total(), flow.bold, 9, Tone.NORMAL)),
                List.of(new Line(String.valueOf(route.orderCount()), flow.regular, 8, Tone.NORMAL)), totals),
                false, 0, false);
        flow.endTable();

        if (route.collects()) {
            // The heading, the table's header and a first row stay together
            flow.ensure(80);
            flow.down(4);
            flow.paragraph(labels.pickups(), flow.bold, 9.5f, Tone.NORMAL);
            flow.down(4);
            List<Column> pickups = List.of(
                    new Column(labels.stop(), 44, Align.CENTER),
                    new Column(labels.customer(), 236, Align.LEFT),
                    new Column(labels.orders(), 140, Align.LEFT),
                    new Column(labels.quantity(), 120, Align.RIGHT));
            flow.startTable(pickups);
            for (SheetStop stop : route.stops()) {
                if (stop.collects()) {
                    flow.row(pickups, List.of(
                            List.of(new Line(String.valueOf(stop.sequence()), flow.regular, 10, Tone.NORMAL)),
                            List.of(new Line(customerName(stop), flow.bold, 8.5f, Tone.NORMAL)),
                            List.of(new Line(String.join(", ", stop.orderRefs()), flow.regular, 8, Tone.NORMAL)),
                            quantities(flow, request, stop.pickup(), formats)), false, 0);
                }
            }
            flow.endTable();
        }
        flow.signatures(List.of(labels.loadedBy(), labels.checkedBy()));
    }

    private static void title(PdfPageFlow flow, String title, DocumentRequest request, Formats formats) {
        float top = flow.y();
        flow.text(title, flow.bold, 18, Tone.NORMAL, flow.left(), top - 16);
        flow.textRight(request.organizationName(), flow.bold, 10.5f, Tone.NORMAL, flow.left() + flow.width(),
                top - 12);
        flow.text(formats.longDate(request), flow.regular, 10.5f, Tone.NORMAL, flow.left(), top - 32);
        flow.textRight(request.published() ? formats.labels.published() : formats.labels.draft(), flow.bold, 9,
                request.published() ? Tone.MUTED : Tone.ALERT, flow.left() + flow.width(), top - 26);
        flow.textRight(formats.labels.scenario() + ": " + request.scenarioName(), flow.regular, 8, Tone.MUTED,
                flow.left() + flow.width(), top - 38);
        flow.down(48);
    }

    private static List<Line> arrival(PdfPageFlow flow, SheetStop stop, Formats formats) {
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(formats.time(stop.arrivesAt()), flow.bold, 10, Tone.NORMAL));
        if (stop.serviceStartsAt() - stop.arrivesAt() >= 60) {
            lines.add(new Line(formats.labels.startsAt().formatted(formats.time(stop.serviceStartsAt())),
                    flow.regular, 7, Tone.MUTED));
        }
        if (stop.lateSeconds() > 0) {
            lines.add(new Line(formats.labels.late().formatted(-Math.floorDiv(-stop.lateSeconds(), 60)),
                    flow.bold, 7, Tone.ALERT));
        }
        return lines;
    }

    private static List<Line> windows(PdfPageFlow flow, SheetStop stop, Formats formats) {
        if (stop.windows().isEmpty()) {
            return List.of(new Line(formats.labels.anyTime(), flow.regular, 8, Tone.MUTED));
        }
        List<Line> lines = new ArrayList<>();
        for (TimeWindow window : stop.windows()) {
            lines.add(new Line(formats.time(window.opens().toSecondOfDay()) + "–"
                    + formats.time(window.closes().toSecondOfDay()), flow.regular, 8.5f, Tone.NORMAL));
        }
        return lines;
    }

    private static List<Line> customer(PdfPageFlow flow, SheetStop stop, DocumentLabels labels) {
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(customerName(stop), flow.bold, 9, Tone.NORMAL));
        if (stop.address() != null && !stop.address().isBlank()) {
            lines.add(new Line(stop.address(), flow.regular, 8, Tone.NORMAL));
        }
        if (stop.phone() != null && !stop.phone().isBlank()) {
            lines.add(new Line(labels.phone() + " " + stop.phone(), flow.regular, 7.5f, Tone.MUTED));
        }
        if (stop.accessNotes() != null && !stop.accessNotes().isBlank()) {
            lines.add(new Line(labels.access() + ": " + stop.accessNotes(), flow.italic, 7.5f, Tone.MUTED));
        }
        return lines;
    }

    private static List<Line> orders(PdfPageFlow flow, SheetStop stop) {
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(String.join(", ", stop.orderRefs()), flow.regular, 8.5f, Tone.NORMAL));
        for (String note : stop.notes()) {
            lines.add(new Line(note, flow.italic, 7.5f, Tone.MUTED));
        }
        return lines;
    }

    private static List<Line> quantities(PdfPageFlow flow, DocumentRequest request, List<Long> amounts,
            Formats formats) {
        List<Line> lines = new ArrayList<>();
        for (int d = 0; d < request.dimensions().size(); d++) {
            long amount = at(amounts, d);
            if (amount > 0) {
                String dimension = request.dimensions().get(d);
                lines.add(new Line(formats.withUnit(dimension, amount), flow.regular, 8.5f, Tone.NORMAL));
            }
        }
        return lines.isEmpty() ? List.of(new Line(DASH, flow.regular, 8.5f, Tone.MUTED)) : lines;
    }

    private static void footers(PDDocument document, List<Section> sections, DocumentRequest request,
            Formats formats) throws IOException {
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        String generated = formats.labels.generated().formatted(formats.generatedAt(request));
        for (Section section : sections) {
            int pages = section.end() - section.first();
            for (int i = section.first(); i < section.end(); i++) {
                PDPage page = document.getPage(i);
                float width = page.getMediaBox().getWidth();
                String right = formats.labels.page().formatted(i - section.first() + 1, pages) + " · " + generated;
                try (PDPageContentStream out = new PDPageContentStream(document, page, AppendMode.APPEND, true,
                        true)) {
                    out.setStrokingColor(0.8f, 0.8f, 0.8f);
                    out.setLineWidth(0.4f);
                    out.moveTo(PdfPageFlow.MARGIN, PdfPageFlow.MARGIN);
                    out.lineTo(width - PdfPageFlow.MARGIN, PdfPageFlow.MARGIN);
                    out.stroke();
                    out.setNonStrokingColor(0.42f, 0.42f, 0.42f);
                    out.beginText();
                    out.setFont(font, 7);
                    out.newLineAtOffset(PdfPageFlow.MARGIN, PdfPageFlow.MARGIN - 10);
                    out.showText(encodable(font, section.label()));
                    out.endText();
                    String safeRight = encodable(font, right);
                    out.beginText();
                    out.setFont(font, 7);
                    out.newLineAtOffset(width - PdfPageFlow.MARGIN - font.getStringWidth(safeRight) / 1000 * 7,
                            PdfPageFlow.MARGIN - 10);
                    out.showText(safeRight);
                    out.endText();
                }
            }
        }
    }

    private static String encodable(PDType1Font font, String text) {
        StringBuilder safe = new StringBuilder();
        text.codePoints().forEach(codePoint -> {
            String character = Character.isSpaceChar(codePoint) ? " " : new String(Character.toChars(codePoint));
            try {
                font.encode(character);
                safe.append(character);
            } catch (IOException | IllegalArgumentException e) {
                safe.append('?');
            }
        });
        return safe.toString();
    }

    private static String fileStem(DocumentRequest request, Formats formats) {
        DocumentLabels labels = formats.labels;
        if (request.routes().size() == 1 && request.kinds().size() == 1) {
            RouteSheet route = request.routes().getFirst();
            String kind = request.kinds().getFirst() == DocumentKind.ROUTE_SHEET
                    ? labels.routeSheetFile()
                    : labels.loadManifestFile();
            String vehicle = slug(route.plate() != null && !route.plate().isBlank()
                    ? route.plate()
                    : route.vehicleName());
            return kind + "-" + request.serviceDate() + (vehicle.isEmpty() ? "" : "-" + vehicle);
        }
        return labels.allRoutesFile() + "-" + request.serviceDate();
    }

    private static String slug(String text) {
        if (text == null) {
            return "";
        }
        String ascii = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }

    private static String vehicle(RouteSheet route) {
        return route.plate() == null || route.plate().isBlank()
                ? orDash(route.vehicleName())
                : orDash(route.vehicleName()) + " (" + route.plate() + ")";
    }

    private static String customerName(SheetStop stop) {
        String name = orDash(stop.customerName());
        return stop.customerCode() == null || stop.customerCode().isBlank() ? name : stop.customerCode() + " · " + name;
    }

    private static String orDash(String text) {
        return text == null || text.isBlank() ? DASH : text;
    }

    private static long at(List<Long> values, int index) {
        return index < values.size() ? values.get(index) : 0;
    }

    /**
     * A document within the file, for its footer: its pages are numbered on their own.
     */
    private record Section(int first, int end, String label) {
    }

    /**
     * Dates, times, money and quantities the way the organization writes them.
     */
    private static final class Formats {

        private final DocumentLabels labels;
        private final Locale locale;
        private final NumberFormat money;

        Formats(DocumentRequest request) {
            this.locale = request.locale();
            this.labels = DocumentLabels.of(locale);
            this.money = NumberFormat.getCurrencyInstance(locale);
            try {
                money.setCurrency(Currency.getInstance(request.currency()));
            } catch (IllegalArgumentException e) {
                // An unknown code keeps the locale's own currency symbol
            }
        }

        String longDate(DocumentRequest request) {
            String date = request.serviceDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
                    .withLocale(locale));
            return date.substring(0, 1).toUpperCase(locale) + date.substring(1);
        }

        String shortDate(DocumentRequest request) {
            return request.serviceDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                    .withLocale(locale));
        }

        String generatedAt(DocumentRequest request) {
            return request.generatedAt().format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                    .withLocale(locale));
        }

        /**
         * Seconds since midnight as a 24-hour clock; a time past midnight says it is the next day.
         */
        String time(long secondsOfDay) {
            long minutes = Math.floorDiv(secondsOfDay, 60);
            long day = Math.floorDiv(minutes, 24 * 60);
            long ofDay = Math.floorMod(minutes, 24 * 60);
            String clock = "%02d:%02d".formatted(ofDay / 60, ofDay % 60);
            return day == 0 ? clock : clock + " (+" + day + ")";
        }

        String duration(long seconds) {
            long minutes = Math.round(seconds / 60.0);
            return minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min";
        }

        String kilometers(long meters) {
            return decimal(meters / 1000.0, 1) + " km";
        }

        String money(long cents) {
            return cents == 0 ? DASH : money.format(BigDecimal.valueOf(cents, 2));
        }

        String percent(long amount, long capacity) {
            return capacity <= 0 ? DASH : Math.round(amount * 100.0 / capacity) + " %";
        }

        /**
         * A quantity in base units in the unit people read: kilograms, cubic meters or pieces.
         */
        String quantity(String dimension, long amount) {
            return switch (dimension) {
                case "WEIGHT" -> decimal(amount / 1000.0, 1);
                case "VOLUME" -> decimal(amount / 1_000_000.0, 2);
                default -> decimal(amount, 0);
            };
        }

        String withUnit(String dimension, long amount) {
            return quantity(dimension, amount) + " " + labels.dimensionUnit(dimension);
        }

        private String decimal(double value, int maxDecimals) {
            NumberFormat format = NumberFormat.getNumberInstance(locale);
            format.setMinimumFractionDigits(0);
            format.setMaximumFractionDigits(maxDecimals);
            return format.format(value);
        }
    }
}
