package com.irvinsegura.routeplanner.analytics;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.RouteFact;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.StopFact;
import com.irvinsegura.routeplanner.analytics.domain.port.FactRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A store keeps the driver twice as long as plans assume: after enough deliveries the dispatcher sees the suggestion,
 * applies it on the place, and can dismiss it until the visits say something else.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LearningIntegrationTest {

    private static final String PATH = "/api/v1/analytics/suggestions/service-times";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FactRepository facts;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;
    private String locationId;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Distribuidora Aprendizaje");
        dispatcher = api.newMember(owner, "DISPATCHER");
        String customer = api.postJsonAs(dispatcher, "/api/v1/customers", json(
                        "{'customer':{'code':'L-1','name':'Abarrotes Lenta'},'location':{'addressLine':'Av. Madero 1',"
                                + "'city':'Monterrey','latitude':25.68,'longitude':-100.31,'serviceMinutes':10}}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        locationId = JsonPath.read(customer, "$.locations[0].id");
    }

    @Test
    void aStoreThatTakesLongerGetsASuggestionTheDispatcherAppliesOrDismisses() throws Exception {
        // Four visits say too little
        visits(4, 20);
        api.getAs(dispatcher, PATH).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

        // Six: about 20 minutes each, with one forgotten proof that the median ignores
        visits(5, 20, 19, 21, 22, 20, 180);
        api.getAs(dispatcher, PATH)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].locationId").value(locationId))
                .andExpect(jsonPath("$[0].customerName").value("Abarrotes Lenta"))
                .andExpect(jsonPath("$[0].currentMinutes").value(10.0))
                .andExpect(jsonPath("$[0].suggestedMinutes").value(20))
                .andExpect(jsonPath("$[0].visits").value(10));
        api.getAs(api.newMember(owner, "VIEWER"), PATH).andExpect(status().isForbidden());

        // Applied on the place, there is nothing left to suggest
        api.putJsonAs(dispatcher, "/api/v1/customers/locations/" + locationId + "/service-time",
                        json("{'minutes':20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceMinutes").value(20));
        api.getAs(dispatcher, PATH).andExpect(jsonPath("$", hasSize(0)));
        api.putJsonAs(dispatcher, "/api/v1/customers/locations/" + locationId + "/service-time",
                        json("{'minutes':0}"))
                .andExpect(status().isBadRequest());

        // Back to 10 by hand: it shows again until dismissed, and stays dismissed
        api.putJsonAs(dispatcher, "/api/v1/customers/locations/" + locationId + "/service-time",
                        json("{'minutes':10}"))
                .andExpect(status().isOk());
        api.getAs(dispatcher, PATH).andExpect(jsonPath("$", hasSize(1)));
        api.postJsonAs(dispatcher, PATH + "/" + locationId + "/dismiss", "{}").andExpect(status().isNoContent());
        api.getAs(dispatcher, PATH).andExpect(jsonPath("$", hasSize(0)));
        // Dismissing again changes nothing; a place without a suggestion has nothing to dismiss
        api.postJsonAs(dispatcher, PATH + "/" + locationId + "/dismiss", "{}").andExpect(status().isNoContent());
        api.postJsonAs(dispatcher, PATH + "/" + UUID.randomUUID() + "/dismiss", "{}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SUGGESTION_NOT_FOUND"));

        // Another organization learns nothing from these visits
        Operator other = api.newOperator("Otra Distribuidora");
        api.getAs(other, PATH).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void proofsRecordedAtTheBackDoorSuggestMovingThePlace() throws Exception {
        String locations = "/api/v1/analytics/suggestions/locations";
        GeoPoint dock = new GeoPoint(25.6818, -100.31);
        // Three proofs say too little
        proofs(dock, dock, dock);
        api.getAs(dispatcher, locations).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

        // Two more at the dock, one of them a few meters off
        proofs(dock, new GeoPoint(25.68185, -100.31004));
        api.getAs(dispatcher, locations)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].locationId").value(locationId))
                .andExpect(jsonPath("$[0].currentLatitude").value(25.68))
                .andExpect(jsonPath("$[0].suggestedLatitude").value(25.6818))
                .andExpect(jsonPath("$[0].proofs").value(5))
                .andExpect(jsonPath("$[0].agreeing").value(5))
                .andExpect(jsonPath("$[0].distanceMeters").value(200));
        api.getAs(api.newMember(owner, "VIEWER"), locations).andExpect(status().isForbidden());

        // Dismissed, it stays hidden; applied, there is nothing left to suggest
        api.postJsonAs(dispatcher, locations + "/" + locationId + "/dismiss", "{}")
                .andExpect(status().isNoContent());
        api.getAs(dispatcher, locations).andExpect(jsonPath("$", hasSize(0)));
        api.postJsonAs(dispatcher, locations + "/" + UUID.randomUUID() + "/dismiss", "{}")
                .andExpect(status().isNotFound());
        api.putJsonAs(dispatcher, "/api/v1/customers/locations/" + locationId + "/point",
                        json("{'latitude':25.6818,'longitude':-100.31}"))
                .andExpect(status().isOk());
        api.getAs(dispatcher, locations).andExpect(jsonPath("$", hasSize(0)));

        api.getAs(api.newOperator("Otra Distribuidora"), locations).andExpect(jsonPath("$", hasSize(0)));
    }

    // One finished route with a delivery at the store per proof point
    private void proofs(GeoPoint... points) {
        UUID routeId = UUID.randomUUID();
        LocalDate day = LocalDate.now().minusDays(1);
        Instant start = day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().plus(9, ChronoUnit.HOURS);
        List<StopFact> stops = new ArrayList<>();
        for (int i = 0; i < points.length; i++) {
            Instant arrived = start.plus(i, ChronoUnit.HOURS);
            stops.add(new StopFact(UUID.randomUUID(), routeId, day, UUID.randomUUID(), UUID.fromString(locationId),
                    "L-1", "Abarrotes Lenta", new GeoPoint(25.68, -100.31), "DELIVERED", arrived, arrived,
                    arrived.plusSeconds(600), true, true, null, 0, 600, 600, true, null, null, points[i]));
        }
        RouteFact route = new RouteFact(routeId, day, UUID.randomUUID(), "Camión", UUID.randomUUID(), "Chofer",
                "COMPLETED", stops.size(), 10_000, null, null, 3600, null, null, "MXN", null, null);
        TenantContext.runAs(owner.organizationId(), () -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> facts.replace(route, stops, Instant.now())));
    }

    // One finished route with a delivery at the store per given number of minutes
    private void visits(int count, int... minutes) {
        UUID routeId = UUID.randomUUID();
        LocalDate day = LocalDate.now().minusDays(1);
        Instant start = day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().plus(9, ChronoUnit.HOURS);
        List<StopFact> stops = new ArrayList<>();
        for (int i = 0; i < Math.max(count, minutes.length); i++) {
            int taken = minutes[Math.min(i, minutes.length - 1)] * 60;
            Instant arrived = start.plus(i, ChronoUnit.HOURS);
            stops.add(new StopFact(UUID.randomUUID(), routeId, day, UUID.randomUUID(), UUID.fromString(locationId),
                    "L-1", "Abarrotes Lenta", new GeoPoint(25.68, -100.31), "DELIVERED", arrived, arrived,
                    arrived.plusSeconds(taken), true, true, null, 0, 600, taken, false, null, null, null));
        }
        RouteFact route = new RouteFact(routeId, day, UUID.randomUUID(), "Camión", UUID.randomUUID(), "Chofer",
                "COMPLETED", stops.size(), 10_000, null, null, 3600, null, null, "MXN", null, null);
        TenantContext.runAs(owner.organizationId(), () -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> facts.replace(route, stops, Instant.now())));
    }
}
