package com.irvinsegura.routeplanner.planning.infrastructure.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.DocumentKind;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.DocumentRequest;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RenderedDocument;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RouteSheet;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.SheetStop;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class PdfRouteDocumentRendererTest {

    private static final LocalDate THURSDAY = LocalDate.of(2026, 11, 12);

    private final PdfRouteDocumentRenderer renderer = new PdfRouteDocumentRenderer();

    @Test
    void aRouteSheetListsEveryStopInDeliveryOrderOverSeveralPages() throws IOException {
        RenderedDocument rendered = renderer.render(request(Locale.forLanguageTag("es-MX"),
                List.of(DocumentKind.ROUTE_SHEET), route(30)));

        assertThat(rendered.fileName()).isEqualTo("hoja-de-ruta-2026-11-12-nl-123-a.pdf");
        assertThat(rendered.contentType()).isEqualTo("application/pdf");
        try (PDDocument pdf = Loader.loadPDF(rendered.content())) {
            assertThat(pdf.getNumberOfPages()).isGreaterThan(1);
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("Hoja de ruta", "Distribuidora Norte", "Jueves, 12 de noviembre de 2026",
                    "BORRADOR", "Camión 1 (NL-123-A)", "Juan Pérez", "CEDIS Apodaca", "T-1 · Tienda 1",
                    "T-30 · Tienda 30", "Página 1 de " + pdf.getNumberOfPages(), "08:00–11:00", "25 kg",
                    "12 cajas", "Tocar el timbre", "P-1: Frágil");
            assertThat(text.indexOf("T-1 · Tienda 1")).isLessThan(text.indexOf("T-2 · Tienda 2"));
            // A character the standard fonts cannot show does not break the document
            assertThat(text).contains("Abarrotes ?");
        }
    }

    @Test
    void theManifestListsTheLastDeliveryFirstAndWhatComesBack() throws IOException {
        RenderedDocument rendered = renderer.render(request(Locale.forLanguageTag("es-MX"),
                List.of(DocumentKind.LOAD_MANIFEST), route(3)));

        assertThat(rendered.fileName()).isEqualTo("manifiesto-de-carga-2026-11-12-nl-123-a.pdf");
        try (PDDocument pdf = Loader.loadPDF(rendered.content())) {
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("Manifiesto de carga", "Cargue en este orden", "Recolecciones", "75 kg",
                    "Capacidad", "3,500 kg");
            assertThat(text.indexOf("T-3 · Tienda 3")).isLessThan(text.indexOf("T-1 · Tienda 1"));
        }
    }

    @Test
    void theWholeDayIsOneFileInTheOrganizationsLanguage() throws IOException {
        RenderedDocument rendered = renderer.render(request(Locale.US,
                List.of(DocumentKind.ROUTE_SHEET, DocumentKind.LOAD_MANIFEST), route(2), route(1)));

        assertThat(rendered.fileName()).isEqualTo("routes-2026-11-12.pdf");
        try (PDDocument pdf = Loader.loadPDF(rendered.content())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(4);
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("Route sheet", "Load manifest", "Thursday, November 12, 2026", "Page 1 of 1");
        }
    }

    private static DocumentRequest request(Locale locale, List<DocumentKind> kinds, RouteSheet... routes) {
        return new DocumentRequest("Distribuidora Norte", locale, "MXN", THURSDAY, "Jueves", false,
                List.of("WEIGHT", "BOXES"), LocalDateTime.of(2026, 11, 11, 18, 30), kinds, List.of(routes));
    }

    private static RouteSheet route(int stops) {
        List<SheetStop> sheetStops = new ArrayList<>();
        for (int i = 1; i <= stops; i++) {
            long arrives = 8 * 3600 + i * 900L;
            sheetStops.add(new SheetStop(i, arrives, arrives, arrives + 600, i == 2 ? 720 : 0,
                    List.of(new TimeWindow(LocalTime.of(8, 0), LocalTime.of(11, 0))), "T-" + i,
                    i == 1 ? "Tienda 1" : i == 3 ? "Tienda 3" : "Tienda " + i, "Av. Juárez " + (100 + i)
                            + ", Centro, Monterrey, N.L.", "81 1234 5678", i == 1 ? "Tocar el timbre" : null,
                    List.of("P-" + i), i == 1 ? List.of("P-1: Frágil") : List.of(),
                    List.of(25_000L, 12L), i == 3 ? List.of(5_000L, 0L) : List.of(0L, 0L), 125_050));
        }
        if (stops >= 30) {
            sheetStops.set(4, new SheetStop(5, 9 * 3600, 9 * 3600, 9 * 3600 + 600, 0, List.of(), "T-5",
                    "Abarrotes 漢", "Calle 5", null, null, List.of("P-5"), List.of(), List.of(1_000L, 1L),
                    List.of(0L, 0L), 0));
        }
        return new RouteSheet("Camión 1", "NL-123-A", "Juan Pérez", "CEDIS Apodaca", 7 * 3600, 15 * 3600, 54_321,
                7_800, List.of(3_500_000L, 300L), List.of(stops * 25_000L, stops * 12L), sheetStops);
    }
}
