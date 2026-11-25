package com.irvinsegura.routeplanner.analytics;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.LegObservation;
import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearningTest;
import com.irvinsegura.routeplanner.analytics.domain.port.LegObservationRepository;
import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;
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
 * Eight weeks of legs that crawl at rush hour: the dispatcher learns the factors and sees the last two weeks'
 * estimates get closer with them, an administrator turns them on, and only then do travel times use them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class TrafficIntegrationTest {

    private static final String PATH = "/api/v1/analytics/suggestions/traffic";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LegObservationRepository legs;

    @Autowired
    private TrafficProfiles traffic;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Distribuidora Tráfico");
        dispatcher = api.newMember(owner, "DISPATCHER");
    }

    @Test
    void learnedTrafficShowsItsBeforeAndAfterAndAppliesOnlyOnceTurnedOn() throws Exception {
        // Nothing learned yet
        api.getAs(dispatcher, PATH).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.legs").value(0))
                .andExpect(jsonPath("$.factors", hasSize(0)))
                .andExpect(jsonPath("$.backtest").doesNotExist());

        LocalDate today = LocalDate.now();
        List<LegObservation> city = TrafficLearningTest.city(new Random(5), today.minusDays(55), today);
        store(city);

        String learned = api.postJsonAs(dispatcher, PATH + "/learn", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.legs").value(city.size()))
                .andExpect(jsonPath("$.learnedAt").isString())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.factors", hasSize(greaterThan(4))))
                .andExpect(jsonPath("$.backtest.routes", greaterThan(0)))
                .andReturn().getResponse().getContentAsString();
        double before = ((Number) JsonPath.read(learned, "$.backtest.etaErrorBeforeMinutes")).doubleValue();
        double after = ((Number) JsonPath.read(learned, "$.backtest.etaErrorAfterMinutes")).doubleValue();
        assertThat(after).isLessThan(before / 2);
        Map<Integer, Double> weekday = factors(learned, "WEEKDAY");
        assertThat(weekday.values()).anyMatch(factor -> factor > 1.4);

        // Learned is not applied: travel times stay the engine's until an administrator says so
        assertThat(activeOn(DayOfWeek.TUESDAY)).isTrue();
        api.putJsonAs(dispatcher, PATH + "/activation", json("{'enabled':true}")).andExpect(status().isForbidden());
        api.putJsonAs(owner, PATH + "/activation", json("{'enabled':true}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.changedAt").isString());
        assertThat(activeOn(DayOfWeek.TUESDAY)).isFalse();

        // Learning again keeps them on
        api.postJsonAs(dispatcher, PATH + "/learn", "{}").andExpect(jsonPath("$.enabled").value(true));
        api.putJsonAs(owner, PATH + "/activation", json("{'enabled':false}"))
                .andExpect(jsonPath("$.enabled").value(false));
        assertThat(activeOn(DayOfWeek.TUESDAY)).isTrue();

        // Viewers do not plan; another organization learned nothing from these legs
        api.getAs(api.newMember(owner, "VIEWER"), PATH).andExpect(status().isForbidden());
        Operator other = api.newOperator("Otra Distribuidora");
        api.getAs(other, PATH).andExpect(jsonPath("$.legs").value(0))
                .andExpect(jsonPath("$.factors", hasSize(0)));
    }

    // Whether that day drives at the engine's times for the owner's organization
    private boolean activeOn(DayOfWeek day) {
        double[][] hourly = new double[1][];
        TenantContext.runAs(owner.organizationId(), () -> {
            TrafficProfile profile = traffic.active();
            hourly[0] = profile.neutral() ? null : profile.hourly(day);
        });
        return hourly[0] == null;
    }

    private void store(List<LegObservation> observed) {
        Map<UUID, List<LegObservation>> byRoute = observed.stream()
                .collect(Collectors.groupingBy(LegObservation::routeId));
        TenantContext.runAs(owner.organizationId(), () -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> byRoute.forEach(legs::replaceRoute)));
    }

    private static Map<Integer, Double> factors(String body, String dayKind) {
        List<Map<String, Object>> bands = JsonPath.read(body, "$.factors[?(@.dayKind == '" + dayKind + "')]");
        return bands.stream().collect(Collectors.toMap(band -> ((Number) band.get("fromHour")).intValue(),
                band -> ((Number) band.get("factor")).doubleValue()));
    }
}
