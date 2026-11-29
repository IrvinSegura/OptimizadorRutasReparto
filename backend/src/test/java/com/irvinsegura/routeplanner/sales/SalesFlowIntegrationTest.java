package com.irvinsegura.routeplanner.sales;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Pre-sales from the office to the store: every store gets a visit plan, the territory gives them to the rep, the
 * day's route is built, and the rep's orders and "no order" from the phone reach orders once each.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SalesFlowIntegrationTest {

    private static final String ALL_WEEK = "{'MONDAY':{'starts':'00:00','ends':'23:59'},"
            + "'TUESDAY':{'starts':'00:00','ends':'23:59'},'WEDNESDAY':{'starts':'00:00','ends':'23:59'},"
            + "'THURSDAY':{'starts':'00:00','ends':'23:59'},'FRIDAY':{'starts':'00:00','ends':'23:59'},"
            + "'SATURDAY':{'starts':'00:00','ends':'23:59'},'SUNDAY':{'starts':'00:00','ends':'23:59'}}";

    @Autowired
    private MockMvc mockMvc;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;
    private LocalDate today;
    private String repId;
    private String driverId;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Abarrotes del Norte");
        dispatcher = api.newMember(owner, "DISPATCHER");
        today = LocalDate.now(ZoneId.of("America/Mexico_City"));

        String depotId = id(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS Apodaca','address':'Carretera Miguel Alemán km 20','latitude':25.7781,"
                                + "'longitude':-100.1880,'loadingOpens':'00:00','loadingCloses':'23:59'}"))
                .andExpect(status().isCreated()));
        // A rep needs no license or truck, only a phone, days and the depot they leave from
        repId = id(api.postJsonAs(owner, "/api/v1/drivers", json(
                        "{'fullName':'Laura Garza','phone':'+52 81 2000 0000','role':'SALES_REP',"
                                + "'homeDepotId':'%s','maxWorkMinutes':600,'shifts':%s}", depotId, ALL_WEEK))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("SALES_REP")));
        driverId = id(api.postJsonAs(owner, "/api/v1/drivers", json(
                        "{'fullName':'Juan Pérez'," + ApiClient.DRIVER_PAPERS + "'maxWorkMinutes':600,'shifts':%s}",
                        ALL_WEEK))
                .andExpect(status().isCreated()));
        double[][] stores = {{25.6866, -100.3161}, {25.7210, -100.2950}, {25.6700, -100.2500},
                {25.7500, -100.2200}};
        for (int i = 0; i < stores.length; i++) {
            api.postJsonAs(dispatcher, "/api/v1/customers", json(
                            "{'customer':{'code':'T-%d','name':'Tienda %d'},'location':{'addressLine':'Av. Juárez %d',"
                                    + "'city':'Monterrey','latitude':%s,'longitude':%s}}", i, i, 100 + i,
                            stores[i][0], stores[i][1]))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void storesAreGivenToTheRepWhoseOrdersReachTheNextDelivery() throws Exception {
        api.postJsonAs(dispatcher, "/api/v1/sales/visit-plans:add-all",
                        "{\"frequency\":\"WEEKLY\",\"visitsPerWeek\":1,\"visitMinutes\":15}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(4));
        // Adding again finds nothing new
        api.postJsonAs(dispatcher, "/api/v1/sales/visit-plans:add-all",
                        "{\"frequency\":\"WEEKLY\",\"visitsPerWeek\":1,\"visitMinutes\":15}")
                .andExpect(jsonPath("$.added").value(0));
        List<String> locations = JsonPath.read(api.getAs(dispatcher, "/api/v1/sales/visit-plans")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$[*].locationId");
        assertThat(locations).hasSize(4);
        // Every store is visited on today's weekday, so today has a route whatever day the test runs
        DayOfWeek weekday = today.getDayOfWeek();
        for (String location : locations) {
            api.putJsonAs(dispatcher, "/api/v1/sales/visit-plans/" + location, json(
                            "{'frequency':'WEEKLY','visitsPerWeek':1,'allowedDays':['%s'],'visitMinutes':15}",
                            weekday))
                    .andExpect(status().isOk());
        }
        api.putJsonAs(dispatcher, "/api/v1/sales/visit-plans/" + locations.getFirst(),
                        "{\"frequency\":\"WEEKLY\",\"visitsPerWeek\":2,\"allowedDays\":[\"MONDAY\"],"
                                + "\"visitMinutes\":15}")
                .andExpect(status().isUnprocessableEntity());

        // The territory is drawn in the background, then applied
        String territory = JsonPath.read(api.postJsonAs(dispatcher, "/api/v1/sales/territories",
                        "{\"maxVisitsPerDay\":10,\"timeLimitSeconds\":5}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.plan.status").value("SOLVING"))
                .andReturn().getResponse().getContentAsString(), "$.plan.id");
        awaitSolved(territory);
        api.getAs(dispatcher, "/api/v1/sales/territories/" + territory)
                .andExpect(jsonPath("$.stores").value(4))
                .andExpect(jsonPath("$.assignments", hasSize(4)))
                .andExpect(jsonPath("$.assignments[*].repId", everyItem(is(repId))));
        api.postJsonAs(dispatcher, "/api/v1/sales/territories/" + territory + "/apply", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.placed").value(4));
        api.getAs(dispatcher, "/api/v1/sales/visit-plans")
                .andExpect(jsonPath("$[*].repId", everyItem(is(repId))))
                .andExpect(jsonPath("$[*].slots", everyItem(hasSize(1))));

        api.postJsonAs(dispatcher, "/api/v1/sales/routes:build?date=" + today.minusDays(1), "{}")
                .andExpect(status().isUnprocessableEntity());
        api.postJsonAs(dispatcher, "/api/v1/sales/routes:build?date=" + today, "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visits").value(4))
                .andExpect(jsonPath("$.routes", hasSize(1)))
                .andExpect(jsonPath("$.routes[0].repId").value(repId))
                .andExpect(jsonPath("$.routes[0].visits[*].sequence", everyItem(notNullValue())));

        // The rep's phone opens in sales mode; a driver's is told it is not a rep's
        String rep = signIn(repId);
        String driver = signIn(driverId);
        mockMvc.perform(get("/api/v1/driver/sales/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_A_SALES_REP"));
        api.getAs(dispatcher, "/api/v1/driver/sales/today").andExpect(status().isForbidden());
        String day = mockMvc.perform(get("/api/v1/driver/sales/today").header(HttpHeaders.AUTHORIZATION, rep))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.route.visits", hasSize(4)))
                .andReturn().getResponse().getContentAsString();
        LocalDate delivery = LocalDate.parse(JsonPath.read(day, "$.deliveryDate"));
        assertThat(delivery).isAfter(today);
        assertThat(delivery.getDayOfWeek()).isNotEqualTo(DayOfWeek.SUNDAY);
        List<String> visits = JsonPath.read(day, "$.route.visits[*].id");

        // An order, sent twice because the answer was lost, creates one order for the next delivery
        String order = json("{'actions':[{'id':'%s','visitId':'%s','type':'ORDER','quantities':[5000,3]}]}",
                UUID.randomUUID(), visits.getFirst());
        String orderId = JsonPath.read(batch(rep, order)
                .andExpect(jsonPath("$.results[0].status").value("APPLIED"))
                .andReturn().getResponse().getContentAsString(), "$.results[0].orderId");
        batch(rep, order).andExpect(jsonPath("$.results[0].status").value("DUPLICATE"));
        api.getAs(dispatcher, "/api/v1/orders/" + orderId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.externalRef").value(ref(delivery, 1)))
                .andExpect(jsonPath("$.serviceDate").value(delivery.toString()))
                .andExpect(jsonPath("$.demand[0]").value(5000))
                .andExpect(jsonPath("$.status").value("PENDING"));
        // A corrected order changes the same one
        batch(rep, json("{'actions':[{'id':'%s','visitId':'%s','type':'ORDER','quantities':[8000,4]}]}",
                        UUID.randomUUID(), visits.getFirst()))
                .andExpect(jsonPath("$.results[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.results[0].orderId").value(orderId));
        api.getAs(dispatcher, "/api/v1/orders/" + orderId).andExpect(jsonPath("$.demand[0]").value(8000));
        // Then the store changes its mind: no order, and the one taken is cancelled
        batch(rep, json("{'actions':[{'id':'%s','visitId':'%s','type':'NO_ORDER','reason':'Tiene inventario'},"
                        + "{'id':'%s','visitId':'%s','type':'ORDER','quantities':[1,1,1]}]}",
                        UUID.randomUUID(), visits.getFirst(), UUID.randomUUID(), visits.get(1)))
                .andExpect(jsonPath("$.results[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.results[1].status").value("REJECTED"));
        api.getAs(dispatcher, "/api/v1/orders/" + orderId).andExpect(jsonPath("$.status").value("CANCELLED"));
        api.getAs(dispatcher, "/api/v1/sales/routes?date=" + today)
                .andExpect(jsonPath("$.noOrder").value(1))
                .andExpect(jsonPath("$.routes[0].visits[0].noOrderReason").value("Tiene inventario"));

        // Each new order takes the day's next number; one taken after all does not revive the cancelled one
        String second = JsonPath.read(batch(rep, json("{'actions':[{'id':'%s','visitId':'%s','type':'ORDER',"
                        + "'quantities':[2000,1]}]}", UUID.randomUUID(), visits.get(1)))
                .andReturn().getResponse().getContentAsString(), "$.results[0].orderId");
        api.getAs(dispatcher, "/api/v1/orders/" + second).andExpect(jsonPath("$.externalRef").value(ref(delivery, 2)));
        String again = JsonPath.read(batch(rep, json("{'actions':[{'id':'%s','visitId':'%s','type':'ORDER',"
                        + "'quantities':[3000,2]}]}", UUID.randomUUID(), visits.getFirst()))
                .andReturn().getResponse().getContentAsString(), "$.results[0].orderId");
        assertThat(again).isNotEqualTo(orderId);
        api.getAs(dispatcher, "/api/v1/orders/" + again).andExpect(jsonPath("$.externalRef").value(ref(delivery, 3)));
        api.getAs(dispatcher, "/api/v1/orders/" + orderId)
                .andExpect(jsonPath("$.externalRef").value(ref(delivery, 1)))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // The office sees how the day goes and can no longer rebuild it
        api.getAs(dispatcher, "/api/v1/sales/routes?date=" + today)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.noOrder").value(0))
                .andExpect(jsonPath("$.ordered").value(2));
        api.postJsonAs(dispatcher, "/api/v1/sales/routes:build?date=" + today, "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SALES_DAY_STARTED"));
    }

    @Test
    void aSecondTerritoryWaitsForTheOneBeingDrawn() throws Exception {
        // Six days to choose from for every store: the optimizer has moves to try and runs for seconds, not the
        // milliseconds of a territory with one choice, so the second request always arrives while it solves
        api.postJsonAs(dispatcher, "/api/v1/sales/visit-plans:add-all",
                        "{\"frequency\":\"WEEKLY\",\"visitsPerWeek\":1,\"visitMinutes\":15}")
                .andExpect(jsonPath("$.added").value(4));
        String territory = JsonPath.read(api.postJsonAs(dispatcher, "/api/v1/sales/territories",
                        "{\"maxVisitsPerDay\":10,\"timeLimitSeconds\":5}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.plan.status").value("SOLVING"))
                .andReturn().getResponse().getContentAsString(), "$.plan.id");

        api.postJsonAs(dispatcher, "/api/v1/sales/territories", "{\"maxVisitsPerDay\":10,\"timeLimitSeconds\":5}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TERRITORY_SOLVING"));
        awaitSolved(territory);
    }

    @Test
    void anotherCompanySeesNoneOfIt() throws Exception {
        api.postJsonAs(dispatcher, "/api/v1/sales/visit-plans:add-all",
                        "{\"frequency\":\"FORTNIGHTLY\",\"visitsPerWeek\":1,\"visitMinutes\":10}")
                .andExpect(jsonPath("$.added").value(4));
        Operator other = api.newOperator("Otra Distribuidora");

        api.getAs(other, "/api/v1/sales/visit-plans").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        api.postJsonAs(other, "/api/v1/sales/territories", "{\"maxVisitsPerDay\":10,\"timeLimitSeconds\":5}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NO_SALES_REPS"));
    }

    private void awaitSolved(String territory) throws Exception {
        for (int attempt = 0; attempt < 60; attempt++) {
            String status = JsonPath.read(api.getAs(dispatcher, "/api/v1/sales/territories/" + territory)
                    .andReturn().getResponse().getContentAsString(), "$.plan.status");
            if (!"SOLVING".equals(status)) {
                assertThat(status).isEqualTo("SOLVED");
                return;
            }
            Thread.sleep(500);
        }
        throw new AssertionError("The territory was still solving after 30 s");
    }

    private String signIn(String personId) throws Exception {
        String token = JsonPath.read(api.postJsonAs(owner, "/api/v1/drivers/" + personId + "/devices/activation",
                        "{}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.token");
        String session = mockMvc.perform(post("/api/v1/auth/driver/activation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'token':'%s','pin':'4826','deviceName':'Moto G'}", token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(session, "$.accessToken");
    }

    private ResultActions batch(String person, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/driver/sales/actions:batch")
                        .header(HttpHeaders.AUTHORIZATION, person)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    // PV-261116-007: the delivery day and the order's number that day
    private static String ref(LocalDate delivery, int number) {
        return "PV-%s-%03d".formatted(delivery.format(DateTimeFormatter.ofPattern("yyMMdd")), number);
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
