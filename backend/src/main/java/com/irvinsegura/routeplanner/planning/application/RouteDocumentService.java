package com.irvinsegura.routeplanner.planning.application;

import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.planning.domain.model.PlanNotFoundException;
import com.irvinsegura.routeplanner.planning.domain.model.PlanningScenario;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.DocumentKind;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.DocumentRequest;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RenderedDocument;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RouteSheet;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioStatus;
import com.irvinsegura.routeplanner.planning.domain.port.RouteDocumentRenderer;
import com.irvinsegura.routeplanner.planning.domain.port.ScenarioRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Route sheets and load manifests of a scenario's plan, for the drivers and whoever loads the vehicles. A draft can be
 * printed to review it; the documents say so.
 */
@Service
public class RouteDocumentService {

    private final ScenarioRepository scenarios;
    private final Organizations organizations;
    private final RouteDocumentRenderer renderer;
    private final Clock clock;

    RouteDocumentService(ScenarioRepository scenarios, Organizations organizations, RouteDocumentRenderer renderer,
            Clock clock) {
        this.scenarios = scenarios;
        this.organizations = organizations;
        this.renderer = renderer;
        this.clock = clock;
    }

    /**
     * The stops of one vehicle in delivery order.
     */
    @Transactional(readOnly = true)
    public RenderedDocument routeSheet(UUID scenarioId, UUID vehicleId) {
        PlanningScenario scenario = own(scenarioId);
        return render(scenario, List.of(DocumentKind.ROUTE_SHEET),
                List.of(RouteDocuments.sheetOf(scenario, vehicleId)));
    }

    /**
     * What goes on one vehicle, in loading order.
     */
    @Transactional(readOnly = true)
    public RenderedDocument loadManifest(UUID scenarioId, UUID vehicleId) {
        PlanningScenario scenario = own(scenarioId);
        return render(scenario, List.of(DocumentKind.LOAD_MANIFEST),
                List.of(RouteDocuments.sheetOf(scenario, vehicleId)));
    }

    /**
     * Every route's sheet followed by its manifest, to print the whole day at once.
     */
    @Transactional(readOnly = true)
    public RenderedDocument allRoutes(UUID scenarioId) {
        PlanningScenario scenario = own(scenarioId);
        return render(scenario, List.of(DocumentKind.ROUTE_SHEET, DocumentKind.LOAD_MANIFEST),
                RouteDocuments.sheetsOf(scenario));
    }

    private PlanningScenario own(UUID id) {
        return scenarios.findById(id).orElseThrow(PlanNotFoundException::new);
    }

    private RenderedDocument render(PlanningScenario scenario, List<DocumentKind> kinds, List<RouteSheet> routes) {
        UUID organizationId = TenantContext.requireOrganizationId();
        OperatingSettings settings = organizations.operatingSettings(organizationId);
        return renderer.render(new DocumentRequest(organizations.nameOf(organizationId), settings.locale(),
                settings.currency(), scenario.serviceDate(), scenario.name(),
                scenario.status() == ScenarioStatus.PUBLISHED, scenario.problem().dimensions(),
                LocalDateTime.ofInstant(clock.instant(), settings.timeZone()), kinds, routes));
    }
}
