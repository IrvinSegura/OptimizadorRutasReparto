package com.irvinsegura.routeplanner.analytics;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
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
import java.time.ZoneOffset;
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
 * An administrator splits the city into a north and a south zone; results then break down by the zone each stop falls
 * in, with the stops outside both last.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ZoneBreakdownIntegrationTest {

    private static final String ZONES = "/api/v1/delivery-zones";
    // North of 25.70 and south of it, around Monterrey
    private static final String NORTH = "[{'latitude':25.70,'longitude':-100.40},{'latitude':25.80,'longitude':-100.40},"
            + "{'latitude':25.80,'longitude':-100.20},{'latitude':25.70,'longitude':-100.20}]";
    private static final String SOUTH = "[{'latitude':25.60,'longitude':-100.40},{'latitude':25.70,'longitude':-100.40},"
            + "{'latitude':25.70,'longitude':-100.20},{'latitude':25.60,'longitude':-100.20}]";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FactRepository facts;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Distribuidora Zonas");
        dispatcher = api.newMember(owner, "DISPATCHER");
    }

    @Test
    void resultsBreakDownByTheZoneEachStopFallsIn() throws Exception {
        LocalDate day = LocalDate.now().minusDays(1);
        String period = "/api/v1/analytics/zones?from=" + day + "&to=" + day;
        // Two delivered in the north (one late), one failed in the south, one out in the countryside
        route(day, stop(new GeoPoint(25.75, -100.30), "DELIVERED", true),
                stop(new GeoPoint(25.72, -100.25), "DELIVERED", false),
                stop(new GeoPoint(25.65, -100.30), "FAILED", null),
                stop(new GeoPoint(26.10, -100.30), "DELIVERED", true));

        // Without zones there is nothing to break down
        api.getAs(dispatcher, period).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

        // Only an administrator draws zones; edges that cross are refused
        api.postJsonAs(dispatcher, ZONES, json("{'name':'Norte','area':" + NORTH + "}"))
                .andExpect(status().isForbidden());
        api.postJsonAs(owner, ZONES, json("{'name':'Moño','area':[{'latitude':25.6,'longitude':-100.4},"
                        + "{'latitude':25.7,'longitude':-100.2},{'latitude':25.7,'longitude':-100.4},"
                        + "{'latitude':25.6,'longitude':-100.2}]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_FLEET"));
        String north = api.postJsonAs(owner, ZONES, json("{'name':'Norte','area':" + NORTH + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.color").value("#2f6fde"))
                .andExpect(jsonPath("$.area", hasSize(4)))
                .andReturn().getResponse().getContentAsString();
        api.postJsonAs(owner, ZONES, json("{'name':'Sur','color':'#1A7F37','area':" + SOUTH + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.color").value("#1a7f37"));
        String northId = JsonPath.read(north, "$.id");

        api.getAs(api.newMember(owner, "VIEWER"), period).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].name").value("Norte"))
                .andExpect(jsonPath("$[0].stops").value(2))
                .andExpect(jsonPath("$[0].delivered").value(2))
                .andExpect(jsonPath("$[0].onTimeRate").value(0.5))
                .andExpect(jsonPath("$[0].routes").value(1))
                .andExpect(jsonPath("$[1].name").value("Sur"))
                .andExpect(jsonPath("$[1].failed").value(1))
                .andExpect(jsonPath("$[1].failureRate").value(1.0))
                .andExpect(jsonPath("$[2].zoneId").value(nullValue()))
                .andExpect(jsonPath("$[2].stops").value(1));

        // Redrawn and renamed, results follow the zone as it is now; archived, its stops fall outside
        api.putJsonAs(owner, ZONES + "/" + northId, json("{'name':'Norte grande','area':[{'latitude':25.70,"
                        + "'longitude':-100.40},{'latitude':26.20,'longitude':-100.40},{'latitude':26.20,"
                        + "'longitude':-100.20},{'latitude':25.70,'longitude':-100.20}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.color").value("#2f6fde"));
        api.getAs(dispatcher, period).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].name").value("Norte grande"))
                .andExpect(jsonPath("$[0].stops").value(3));
        api.deleteAs(owner, ZONES + "/" + northId).andExpect(status().isNoContent());
        api.getAs(dispatcher, ZONES).andExpect(jsonPath("$", hasSize(1)));
        api.getAs(dispatcher, period).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].name").value("Sur"))
                .andExpect(jsonPath("$[1].stops").value(3));

        // Another organization sees neither the zones nor the stops
        Operator other = api.newOperator("Otra Distribuidora");
        api.getAs(other, ZONES).andExpect(jsonPath("$", hasSize(0)));
        api.getAs(other, period).andExpect(jsonPath("$", hasSize(0)));
    }

    private record Planned(GeoPoint point, String status, Boolean onTime) {
    }

    private static Planned stop(GeoPoint point, String status, Boolean onTime) {
        return new Planned(point, status, onTime);
    }

    private void route(LocalDate day, Planned... planned) {
        UUID routeId = UUID.randomUUID();
        Instant start = day.atStartOfDay(ZoneOffset.UTC).toInstant().plus(9, ChronoUnit.HOURS);
        List<StopFact> stops = new ArrayList<>();
        for (int i = 0; i < planned.length; i++) {
            Planned stop = planned[i];
            Instant arrived = start.plus(i, ChronoUnit.HOURS);
            boolean delivered = "DELIVERED".equals(stop.status());
            stops.add(new StopFact(UUID.randomUUID(), routeId, day, UUID.randomUUID(), UUID.randomUUID(), "C-" + i,
                    "Cliente " + i, stop.point(), stop.status(), arrived, arrived, arrived.plusSeconds(600),
                    stop.onTime(), delivered ? Boolean.TRUE : null, delivered ? null : "CLOSED", 0, 600, 600, false,
                    null, null, null));
        }
        RouteFact route = new RouteFact(routeId, day, UUID.randomUUID(), "Camión", UUID.randomUUID(), "Chofer",
                "COMPLETED", stops.size(), 10_000, null, null, 3600, null, null, "MXN", null, null);
        TenantContext.runAs(owner.organizationId(), () -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> facts.replace(route, stops, Instant.now())));
    }
}
