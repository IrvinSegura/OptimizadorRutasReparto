package com.irvinsegura.routeplanner.dispatch;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.irvinsegura.routeplanner.support.WebhookReceiver;
import com.irvinsegura.routeplanner.support.WebhookReceiver.Received;
import com.irvinsegura.routeplanner.tracking.application.TrackingMaintenanceService;
import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * A day on the street: the published plan becomes routes, a driver activates a phone, drives with actions sent in
 * batches (some twice, as a phone without signal would), the GPS proposes the arrival, and the dispatcher moves a stop
 * the driver then can no longer touch.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DispatchFlowIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("America/Mexico_City");
    private static final String ALL_WEEK = "{'MONDAY':{'starts':'00:00','ends':'23:59'},"
            + "'TUESDAY':{'starts':'00:00','ends':'23:59'},'WEDNESDAY':{'starts':'00:00','ends':'23:59'},"
            + "'THURSDAY':{'starts':'00:00','ends':'23:59'},'FRIDAY':{'starts':'00:00','ends':'23:59'},"
            + "'SATURDAY':{'starts':'00:00','ends':'23:59'},'SUNDAY':{'starts':'00:00','ends':'23:59'}}";
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TrackingMaintenanceService maintenance;

    @Autowired
    private Clock clock;

    private ApiClient api;
    private WebhookReceiver receiver;
    private Operator owner;
    private Operator dispatcher;
    private LocalDate today;
    private final Map<String, String> driverIds = new HashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        receiver = new WebhookReceiver();
        owner = api.newOperator("Distribuidora Norte");
        dispatcher = api.newMember(owner, "DISPATCHER");
        today = LocalDate.now(clock.withZone(ZONE));

        String depotId = id(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS Apodaca','address':'Carretera Miguel Alemán km 20','latitude':25.7781,"
                                + "'longitude':-100.1880,'loadingOpens':'00:00','loadingCloses':'23:59'}"))
                .andExpect(status().isCreated()));
        // Each truck carries half the day (its boxes to the last one), so the plan needs both and the dispatcher has
        // somewhere to move a stop
        for (int i = 1; i <= 2; i++) {
            String vehicleId = id(api.postJsonAs(owner, "/api/v1/vehicles", json(
                            "{'name':'Camión %d','plate':'NL-12%d-A','type':'TRUCK_3_5T','capacity':[100000,36],"
                                    + "'depotId':'%s'}", i, i, depotId))
                    .andExpect(status().isCreated()));
            String name = i == 1 ? "Juan Pérez" : "Ana López";
            driverIds.put(name, id(api.postJsonAs(owner, "/api/v1/drivers", json(
                            "{'fullName':'%s'," + ApiClient.DRIVER_PAPERS + "'defaultVehicleId':'%s',"
                                    + "'maxWorkMinutes':960,'shifts':%s}", name,
                            vehicleId, ALL_WEEK))
                    .andExpect(status().isCreated())));
        }
        double[][] stores = {{25.6866, -100.3161}, {25.7210, -100.2950}, {25.6700, -100.2500},
                {25.7500, -100.2200}, {25.6500, -100.3700}, {25.7000, -100.3300}};
        for (int i = 0; i < stores.length; i++) {
            api.postJsonAs(dispatcher, "/api/v1/customers", json(
                            "{'customer':{'code':'T-%d','name':'Tienda %d'},'location':{'addressLine':'Av. Juárez %d',"
                                    + "'city':'Monterrey','latitude':%s,'longitude':%s}}", i, i, 100 + i,
                            stores[i][0], stores[i][1]))
                    .andExpect(status().isCreated());
            api.postJsonAs(dispatcher, "/api/v1/orders", json(
                            "{'externalRef':'P-%d','customerCode':'T-%d','serviceDate':'%s','demand':[25000,12]}", i,
                            i, today))
                    .andExpect(status().isCreated());
        }
    }

    @AfterEach
    void tearDown() {
        receiver.close();
    }

    /**
     * The application's clock starts at 09:00 of today in Mexico City and then runs as usual. On the wall clock, a run
     * late in the evening found the drivers' shifts nearly over, so no stop fit anywhere and the flows failed.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class MorningClock {

        @Bean
        @Primary
        Clock morningClock() {
            Instant nineToday = LocalDate.now(ZONE).atTime(9, 0).atZone(ZONE).toInstant();
            return Clock.offset(Clock.systemUTC(), Duration.between(Instant.now(), nineToday));
        }
    }

    @Test
    void aRouteIsDrivenWithRetriesAndTheDispatcherWatchesAndAdjustsIt() throws Exception {
        publishTodaysPlan();
        List<String> routeIds = awaitRoutes(2);
        // The business's point of sale listens for the day's deliveries
        String webhookSecret = JsonPath.read(api.postJsonAs(owner, "/api/v1/integrations/webhooks", json(
                        "{'url':'%s','events':['route.started','order.delivered']}", receiver.url("/pos")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.secret");

        // The office links a phone to the driver; the driver chooses a PIN that is not trivial
        String driverId = driverIds.get("Juan Pérez");
        String token = JsonPath.read(api.postJsonAs(owner, "/api/v1/drivers/" + driverId + "/devices/activation", "{}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.token");
        anonymous("/api/v1/auth/driver/activation", json("{'token':'%s','pin':'1234','deviceName':'Moto G'}", token))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("WEAK_PIN"));
        String session = anonymous("/api/v1/auth/driver/activation",
                        json("{'token':'%s','pin':'4826','deviceName':'Moto G'}", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.driverName").value("Juan Pérez"))
                .andReturn().getResponse().getContentAsString();
        String driver = "Bearer " + JsonPath.read(session, "$.accessToken");
        String deviceId = JsonPath.read(session, "$.deviceId");
        String deviceSecret = JsonPath.read(session, "$.deviceSecret");
        // A link works once
        anonymous("/api/v1/auth/driver/activation", json("{'token':'%s','pin':'4826'}", token))
                .andExpect(status().isUnauthorized());
        String login = json("{'organizationId':'%s','deviceId':'%s','deviceSecret':'%s','pin':'%s'}",
                owner.organizationId(), deviceId, deviceSecret, "%s");
        // The phone holding the right secret learns its PIN was wrong, not that it was revoked
        anonymous("/api/v1/auth/driver/login", login.formatted("4827")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_PIN"));
        anonymous("/api/v1/auth/driver/login", login.formatted("4826")).andExpect(status().isOk());

        // Drivers only reach their own API, and operators do not reach it
        mockMvc.perform(get("/api/v1/routes?date=" + today).header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isForbidden());
        api.getAs(dispatcher, "/api/v1/driver/routes/today").andExpect(status().isForbidden());

        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.requirePhoto").value(true))
                .andExpect(jsonPath("$.route.status").value("ASSIGNED"))
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        List<String> stops = JsonPath.read(day, "$.route.stops[*].id");
        List<String> firstOrders = JsonPath.read(day, "$.route.stops[0].orders[*].orderId");
        assertThat(routeIds).contains(routeId);
        assertThat(stops).hasSizeGreaterThanOrEqualTo(2);
        String otherRoute = routeIds.stream().filter(id -> !id.equals(routeId)).findFirst().orElseThrow();

        // Photo and signature go up under the ids the phone gave them; only images are taken
        UUID photo = UUID.randomUUID();
        UUID signature = UUID.randomUUID();
        upload(driver, photo, JPEG).andExpect(status().isNoContent());
        upload(driver, signature, JPEG).andExpect(status().isNoContent());
        upload(driver, UUID.randomUUID(), "not an image".getBytes()).andExpect(status().isUnprocessableEntity());

        Instant started = clock.instant().minus(5, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        double[] firstPoint = point(day, 0);
        String orders = String.join(",", firstOrders.stream()
                .map(order -> json("{'orderId':'%s','outcome':'DELIVERED'}", order)).toList());
        String firstBatch = json("{'actions':["
                        + "{'clientActionId':'%s','kind':'START_ROUTE','deviceTime':'%s','routeId':'%s','odometerKm':1200},"
                        + "{'clientActionId':'%s','kind':'ARRIVE','deviceTime':'%s','routeId':'%s','stopId':'%s'},"
                        + "{'clientActionId':'%s','kind':'DELIVER','deviceTime':'%s','routeId':'%s','stopId':'%s',"
                        + "'latitude':%s,'longitude':%s,'receivedBy':'Encargado','orders':[%s],'photoIds':['%s'],"
                        + "'signatureId':'%s','paymentMethod':'CASH','amountCollectedCents':0}]}",
                UUID.randomUUID(), started, routeId,
                UUID.randomUUID(), started.plusSeconds(60), routeId, stops.get(0),
                UUID.randomUUID(), started.plusSeconds(120), routeId, stops.get(0), firstPoint[0], firstPoint[1],
                orders, photo, signature);
        batch(driver, firstBatch)
                .andExpect(jsonPath("$.results[*].result", contains("APPLIED", "APPLIED", "APPLIED")));
        // It hears of the route leaving and of each order delivered, signed, once each
        Received leaving = receiver.await(post -> "route.started".equals(post.header("X-Webhook-Event")),
                Duration.ofSeconds(10));
        assertThat((String) JsonPath.read(leaving.body(), "$.data.routeId")).isEqualTo(routeId);
        assertThat((String) JsonPath.read(leaving.body(), "$.data.driverName")).isEqualTo("Juan Pérez");
        leaving.assertSignedWith(webhookSecret, clock);
        for (String orderId : firstOrders) {
            Received delivered = receiver.await(post -> post.body().contains(orderId), Duration.ofSeconds(10));
            assertThat(delivered.header("X-Webhook-Event")).isEqualTo("order.delivered");
            assertThat((String) JsonPath.read(delivered.body(), "$.data.outcome")).isEqualTo("DELIVERED");
            assertThat((String) JsonPath.read(delivered.body(), "$.data.orderRef")).startsWith("P-");
            assertThat((String) JsonPath.read(delivered.body(), "$.data.receivedBy")).isEqualTo("Encargado");
            assertThat((String) JsonPath.read(delivered.body(), "$.data.stopId")).isEqualTo(stops.get(0));
        }
        // Numbers no form produces are refused, not saved
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'COMPLETE_ROUTE','deviceTime':'%s',"
                        + "'routeId':'%s','odometerKm':-5},{'clientActionId':'%s','kind':'CLOSE_CASH',"
                        + "'deviceTime':'%s','routeId':'%s','cashCountedCents':-100}]}",
                UUID.randomUUID(), started.plusSeconds(130), routeId,
                UUID.randomUUID(), started.plusSeconds(131), routeId))
                .andExpect(jsonPath("$.results[*].result", contains("REJECTED", "REJECTED")))
                .andExpect(jsonPath("$.results[*].code", contains("INVALID_DISPATCH", "INVALID_DISPATCH")));
        // The phone lost signal before the answer arrived and sends the same batch again: nothing happens twice
        batch(driver, firstBatch)
                .andExpect(jsonPath("$.results[*].result", contains("DUPLICATE", "DUPLICATE", "DUPLICATE")))
                .andExpect(jsonPath("$.results[*].original", contains("APPLIED", "APPLIED", "APPLIED")));
        // A delivery whose photo has not gone up yet waits for it
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'DELIVER','routeId':'%s','stopId':'%s',"
                        + "'orders':[],'photoIds':['%s']}]}", UUID.randomUUID(), routeId, stops.get(1),
                UUID.randomUUID()))
                .andExpect(jsonPath("$.results[0].result").value("RETRY"))
                .andExpect(jsonPath("$.results[0].code").value("FILE_NOT_UPLOADED"));

        api.getAs(dispatcher, "/api/v1/routes/" + routeId).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("STARTED"))
                .andExpect(jsonPath("$.summary.stopsDelivered").value(1))
                .andExpect(jsonPath("$.stops[0].status").value("DELIVERED"))
                .andExpect(jsonPath("$.stops[0].proof").exists());
        api.getAs(dispatcher, "/api/v1/stops/" + stops.get(0) + "/proof").andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.receivedBy").value("Encargado"))
                .andExpect(jsonPath("$.signatureUrl").isNotEmpty())
                .andExpect(jsonPath("$.photoUrls", hasSize(1)));
        // From an order, the office finds the stop that carries it and how it went; an unplanned one has none
        api.getAs(dispatcher, "/api/v1/orders/" + firstOrders.getFirst() + "/stop").andExpect(status().isOk())
                .andExpect(jsonPath("$.stopId").value(stops.getFirst()))
                .andExpect(jsonPath("$.route.summary.id").value(routeId))
                .andExpect(jsonPath("$.route.stops[0].status").value("DELIVERED"));
        String unplanned = id(api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'externalRef':'P-90','customerCode':'T-0','serviceDate':'%s','demand':[1000,1]}",
                        today.plusDays(1)))
                .andExpect(status().isCreated()));
        api.getAs(dispatcher, "/api/v1/orders/" + unplanned + "/stop").andExpect(status().isNoContent());

        // The truck stands at the next customer for over a minute: the phone is told to offer "I arrived"
        double[] next = point(day, 1);
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        StringBuilder points = new StringBuilder();
        for (int seconds : new int[] {80, 50, 20, 5}) {
            if (!points.isEmpty()) {
                points.append(',');
            }
            points.append(json("{'recordedAt':'%s','latitude':%s,'longitude':%s,'accuracy':8,'speed':0,"
                    + "'battery':76}", now.minusSeconds(seconds), next[0], next[1]));
        }
        String locations = json("{'routeId':'%s','points':[%s]}", routeId, points);
        locations(driver, locations).andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(4))
                .andExpect(jsonPath("$.suggestedArrival.stopId").value(stops.get(1)));
        locations(driver, locations).andExpect(jsonPath("$.accepted").value(0));
        locations(driver, json("{'routeId':'%s','points':[]}", otherRoute)).andExpect(status().isNotFound());

        api.getAs(dispatcher, "/api/v1/tracking/positions?date=" + today).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.routeId=='" + routeId + "')].batteryPercent", contains(76)));
        api.getAs(dispatcher, "/api/v1/tracking/routes/" + routeId).andExpect(status().isOk())
                .andExpect(jsonPath("$.position.latitude").value(next[0]))
                .andExpect(jsonPath("$.stops[0].eta").doesNotExist())
                .andExpect(jsonPath("$.stops[1].eta").exists())
                .andExpect(jsonPath("$.actualLine").isNotEmpty())
                .andExpect(jsonPath("$.plannedLine").isNotEmpty());
        api.getAs(dispatcher, "/api/v1/tracking/events?date=" + today).andExpect(request().asyncStarted());

        // The dispatcher moves the next stop to the other truck before the driver confirms the arrival
        api.postJsonAs(dispatcher, "/api/v1/stops/" + stops.get(1) + "/reassign",
                        json("{'routeId':'%s'}", otherRoute))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.routeId").value(otherRoute));
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'ARRIVE','routeId':'%s','stopId':'%s'}]}",
                        UUID.randomUUID(), routeId, stops.get(1)))
                .andExpect(jsonPath("$.results[0].result").value("REJECTED"))
                .andExpect(jsonPath("$.results[0].code").value("STOP_REASSIGNED"));

        // Both drivers have news on their routes, and the office sees nobody read it yet
        api.getAs(dispatcher, "/api/v1/routes?date=" + today).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].changedAt", hasSize(2)))
                .andExpect(jsonPath("$[?(@.changedAt != null)].id", hasSize(2)))
                .andExpect(jsonPath("$[?(@.changesSeenAt != null)].id", hasSize(0)));
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'SEE_CHANGES','routeId':'%s'}]}",
                        UUID.randomUUID(), routeId))
                .andExpect(jsonPath("$.results[0].result").value("APPLIED"));
        String seen = api.getAs(dispatcher, "/api/v1/routes/" + routeId).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.changesSeenAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(Instant.parse(JsonPath.read(seen, "$.summary.changesSeenAt")))
                .isAfterOrEqualTo(Instant.parse(JsonPath.read(seen, "$.summary.changedAt")));
        api.getAs(dispatcher, "/api/v1/routes/" + otherRoute)
                .andExpect(jsonPath("$.summary.changedAt").isNotEmpty())
                .andExpect(jsonPath("$.summary.changesSeenAt").isEmpty());

        // Another organization sees none of it
        Operator other = api.newOperator("Abarrotes del Sur");
        api.getAs(other, "/api/v1/routes/" + routeId).andExpect(status().isNotFound());
        api.getAs(other, "/api/v1/tracking/routes/" + routeId).andExpect(status().isNotFound());
        api.getAs(other, "/api/v1/tracking/positions?date=" + today).andExpect(jsonPath("$", hasSize(0)));

        // Points within every organization's retention survive the nightly cleanup
        maintenance.maintain();
        api.getAs(dispatcher, "/api/v1/tracking/routes/" + routeId).andExpect(jsonPath("$.actualLine").isNotEmpty());

        // The repeated batch queued nothing twice
        assertThat(receiver.received()).hasSize(1 + firstOrders.size());

        // A lost phone is revoked from the office and stops working at once
        api.deleteAs(owner, "/api/v1/drivers/" + driverId + "/devices/" + deviceId)
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isUnauthorized());
        anonymous("/api/v1/auth/driver/login", login.formatted("4826")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_DEVICE_CREDENTIALS"));
    }

    @Test
    void aLastMinuteOrderGoesOntoTheBestRouteAndBackWithThePlan() throws Exception {
        String planId = publishTodaysPlan();
        awaitRoutes(2);
        String orderId = lastMinuteOrder("P-9", "T-9", 25.7100, -100.3000);

        // The published plan tells about it; no driver started, so it could still be replaced
        api.getAs(dispatcher, "/api/v1/plans/" + planId + "/changes").andExpect(status().isOk())
                .andExpect(jsonPath("$.newOrders").value(1))
                .andExpect(jsonPath("$.newOrderRefs", contains("P-9")))
                .andExpect(jsonPath("$.removedOrders").value(0))
                .andExpect(jsonPath("$.routesStarted").value(false));

        String options = api.getAs(dispatcher, "/api/v1/orders/" + orderId + "/insertion-options")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderRef").value("P-9"))
                .andExpect(jsonPath("$.options", hasSize(2)))
                .andExpect(jsonPath("$.options[0].recommended").value(true))
                .andExpect(jsonPath("$.options[0].feasible").value(true))
                .andExpect(jsonPath("$.options[0].addedSeconds").isNumber())
                .andExpect(jsonPath("$.options[1].recommended").value(false))
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(options, "$.options[0].routeId");
        int position = JsonPath.read(options, "$.options[0].position");
        api.getAs(owner, "/api/v1/orders/" + orderId + "/insertion-options").andExpect(status().isOk());
        api.getAs(api.newMember(owner, "VIEWER"), "/api/v1/orders/" + orderId + "/insertion-options")
                .andExpect(status().isForbidden());

        api.postJsonAs(dispatcher, "/api/v1/orders/" + orderId + "/add-to-route", json("{'routeId':'%s'}", routeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.routeId").value(routeId))
                .andExpect(jsonPath("$.customerName").value("Tienda 9"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.plannedArrival").isNotEmpty());
        String route = api.getAs(dispatcher, "/api/v1/routes/" + routeId).andReturn().getResponse()
                .getContentAsString();
        List<String> customers = JsonPath.read(route, "$.stops[*].customerName");
        List<Integer> sequences = JsonPath.read(route, "$.stops[*].sequence");
        assertThat(customers.get(position - 1)).isEqualTo("Tienda 9");
        assertThat(sequences).doesNotHaveDuplicates().isSorted();
        api.getAs(dispatcher, "/api/v1/orders/" + orderId).andExpect(jsonPath("$.status").value("PLANNED"));
        api.getAs(dispatcher, "/api/v1/plans/" + planId + "/changes").andExpect(jsonPath("$.newOrders").value(0));

        // It is on a route now; an order for a day without routes has nowhere to go
        api.postJsonAs(dispatcher, "/api/v1/orders/" + orderId + "/add-to-route", json("{'routeId':'%s'}", routeId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_PENDING"));
        String tomorrow = id(api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'externalRef':'P-91','customerCode':'T-1','serviceDate':'%s','demand':[1000,1]}",
                        today.plusDays(1)))
                .andExpect(status().isCreated()));
        api.getAs(dispatcher, "/api/v1/orders/" + tomorrow + "/insertion-options")
                .andExpect(jsonPath("$.options", hasSize(0)));
        api.postJsonAs(dispatcher, "/api/v1/orders/" + tomorrow + "/add-to-route", json("{'routeId':'%s'}", routeId))
                .andExpect(status().isUnprocessableEntity());

        // Withdrawing the plan takes the added order back to pending along with the rest
        api.postJsonAs(dispatcher, "/api/v1/plans/" + planId + "/unpublish", "{}").andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/orders/" + orderId).andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void aNewerPlanReplacesThePublishedOneWhileNoDriverStarted() throws Exception {
        String planId = publishTodaysPlan();
        List<String> firstRoutes = awaitRoutes(2);
        lastMinuteOrder("P-9", "T-9", 25.7100, -100.3000);

        // The published plan stays as it is; a new draft takes the day's orders and starts from its routes
        String newId = JsonPath.read(api.postJsonAs(dispatcher, "/api/v1/plans/" + planId + "/refresh", "{}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("SOLVING"))
                .andExpect(jsonPath("$.orders").value(7))
                .andExpect(jsonPath("$.name", endsWith("(actualizado)")))
                .andReturn().getResponse().getContentAsString(), "$.id");
        assertThat(newId).isNotEqualTo(planId);
        api.getAs(dispatcher, "/api/v1/plans/" + planId).andExpect(jsonPath("$.summary.status").value("PUBLISHED"));
        awaitDraft(newId);

        api.postJsonAs(dispatcher, "/api/v1/plans/" + newId + "/publish", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        api.getAs(dispatcher, "/api/v1/plans/" + planId).andExpect(jsonPath("$.summary.status").value("DRAFT"));
        api.getAs(dispatcher, "/api/v1/orders?date=" + today)
                .andExpect(jsonPath("$.items[*].status", everyItem(is("PLANNED"))));
        // The old routes go away and the new ones arrive, both after the publication commits
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (true) {
            String routes = api.getAs(dispatcher, "/api/v1/routes?date=" + today).andReturn().getResponse()
                    .getContentAsString();
            List<String> scenarios = JsonPath.read(routes, "$[*].scenarioId");
            List<String> ids = JsonPath.read(routes, "$[*].id");
            if (!scenarios.isEmpty() && scenarios.stream().allMatch(newId::equals)) {
                assertThat(ids).doesNotContainAnyElementsOf(firstRoutes);
                break;
            }
            if (Instant.now().isAfter(deadline)) {
                fail("The routes of the replaced plan were not swapped in time: " + routes);
            }
            Thread.sleep(200);
        }
    }

    @Test
    void aStartedRouteStaysOnTheStreetWhenANewerPlanReplacesTheRest() throws Exception {
        String planId = publishTodaysPlan();
        awaitRoutes(2);
        String token = JsonPath.read(api.postJsonAs(owner, "/api/v1/drivers/" + driverIds.get("Ana López")
                        + "/devices/activation", "{}")
                .andReturn().getResponse().getContentAsString(), "$.token");
        String driver = "Bearer " + JsonPath.read(anonymous("/api/v1/auth/driver/activation",
                        json("{'token':'%s','pin':'7391'}", token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        String routeId = JsonPath.read(mockMvc.perform(get("/api/v1/driver/routes/today")
                        .header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString(), "$.route.id");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','routeId':'%s'}]}",
                UUID.randomUUID(), routeId))
                .andExpect(jsonPath("$.results[0].result").value("APPLIED"));

        api.postJsonAs(dispatcher, "/api/v1/plans/" + planId + "/unpublish", "{}")
                .andExpect(status().isConflict());
        api.getAs(dispatcher, "/api/v1/orders?date=" + today)
                .andExpect(jsonPath("$.items[?(@.status=='IN_TRANSIT')]").isNotEmpty());

        String vehicleOut = JsonPath.read(api.getAs(dispatcher, "/api/v1/routes/" + routeId)
                .andReturn().getResponse().getContentAsString(), "$.summary.vehicleId");

        // An updated scenario plans only the truck still in the depot, with the new order and the other route's
        lastMinuteOrder("P-9", "T-9", 25.7100, -100.3000);
        api.getAs(dispatcher, "/api/v1/plans/" + planId + "/changes")
                .andExpect(jsonPath("$.newOrders").value(1))
                .andExpect(jsonPath("$.routesStarted").value(true));
        String newId = JsonPath.read(api.postJsonAs(dispatcher, "/api/v1/plans/" + planId + "/refresh", "{}")
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(), "$.id");
        awaitDraft(newId);
        String fresh = api.getAs(dispatcher, "/api/v1/plans/" + newId).andReturn().getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(fresh, "$.problem.shifts[*].vehicleId")).doesNotContain(vehicleOut);

        // Publishing it replaces only the route still in the depot; Ana's goes on under the old plan
        api.postJsonAs(dispatcher, "/api/v1/plans/" + newId + "/publish", "{}").andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/plans/" + planId).andExpect(jsonPath("$.summary.status").value("REPLACED"));
        String routes = awaitReplacement(planId, newId);
        assertThat(JsonPath.<List<String>>read(routes, "$[?(@.scenarioId=='" + planId + "')].id"))
                .containsExactly(routeId);
        assertThat(JsonPath.<List<String>>read(routes, "$[?(@.scenarioId=='" + newId + "')].vehicleId"))
                .isNotEmpty().doesNotContain(vehicleOut);
        api.getAs(dispatcher, "/api/v1/orders?date=" + today + "&status=PENDING")
                .andExpect(jsonPath("$.items").isEmpty());
        mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(jsonPath("$.route.id").value(routeId));
        api.postJsonAs(dispatcher, "/api/v1/plans/" + planId + "/unpublish", "{}")
                .andExpect(status().isConflict());

        // On the street, the started route takes a later order as the next stop and the order leaves with it
        String orderId = lastMinuteOrder("P-10", "T-10", 25.7120, -100.3020);
        api.postJsonAs(dispatcher, "/api/v1/orders/" + orderId + "/add-to-route", json("{'routeId':'%s'}", routeId))
                .andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/orders/" + orderId).andExpect(jsonPath("$.status").value("IN_TRANSIT"));
        mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(jsonPath("$.route.stops[?(@.customerName=='Tienda 10')]").isNotEmpty());
    }

    // The replaced plan's route still in the depot is deleted and the new plan's are created after the commit
    private String awaitReplacement(String oldId, String newId) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(deadline)) {
            String routes = api.getAs(dispatcher, "/api/v1/routes?date=" + today).andReturn().getResponse()
                    .getContentAsString();
            List<String> old = JsonPath.read(routes, "$[?(@.scenarioId=='" + oldId + "')].id");
            List<String> created = JsonPath.read(routes, "$[?(@.scenarioId=='" + newId + "')].id");
            if (old.size() == 1 && !created.isEmpty()) {
                return routes;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("The newer plan did not replace the routes still in the depot in time");
    }

    @Test
    void theRemainingStopsAreReorderedAsADifferenceTheDispatcherApplies() throws Exception {
        publishTodaysPlan();
        List<String> routeIds = awaitRoutes(2);
        String routeId = null;
        List<String> stopIds = List.of();
        for (String id : routeIds) {
            List<String> ids = JsonPath.read(api.getAs(dispatcher, "/api/v1/routes/" + id).andReturn().getResponse()
                    .getContentAsString(), "$.stops[*].id");
            if (ids.size() >= 2) {
                routeId = id;
                stopIds = ids;
                break;
            }
        }
        assertThat(routeId).as("a route with at least two stops").isNotNull();

        String proposal = api.getAs(dispatcher, "/api/v1/routes/" + routeId + "/reoptimization")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.routeId").value(routeId))
                .andExpect(jsonPath("$.visited").value(0))
                .andExpect(jsonPath("$.stops", hasSize(stopIds.size())))
                .andExpect(jsonPath("$.current.returnsAt").isNotEmpty())
                .andExpect(jsonPath("$.proposed.meters").isNumber())
                .andReturn().getResponse().getContentAsString();
        // The route has not left: it goes from its depot no earlier than now, whatever its planned start
        List<String> arrivals = JsonPath.read(proposal, "$.stops[*].currentArrival");
        assertThat(arrivals).allSatisfy(arrival -> assertThat(java.time.Instant.parse(arrival))
                .isAfter(clock.instant().minusSeconds(60)));
        List<Integer> currentPositions = JsonPath.read(proposal, "$.stops[*].currentPosition");
        assertThat(currentPositions).containsExactlyInAnyOrderElementsOf(
                java.util.stream.IntStream.rangeClosed(1, stopIds.size()).boxed().toList());
        api.getAs(dispatcher, "/api/v1/routes/reoptimization?date=" + today).andExpect(status().isOk());
        api.getAs(api.newMember(owner, "VIEWER"), "/api/v1/routes/" + routeId + "/reoptimization")
                .andExpect(status().isForbidden());

        // The dispatcher puts the stops in reverse; the route keeps the same places, now in that order
        List<String> reversed = new ArrayList<>(stopIds);
        java.util.Collections.reverse(reversed);
        api.postJsonAs(dispatcher, "/api/v1/routes/" + routeId + "/reoptimization",
                        json("{'order':['%s']}", String.join("','", reversed)))
                .andExpect(status().isOk());
        String route = api.getAs(dispatcher, "/api/v1/routes/" + routeId).andReturn().getResponse()
                .getContentAsString();
        List<String> after = JsonPath.read(route, "$.stops[*].id");
        List<Integer> sequences = JsonPath.read(route, "$.stops[*].sequence");
        assertThat(after).containsExactlyElementsOf(reversed);
        assertThat(sequences).doesNotHaveDuplicates().isSorted();

        // A list that no longer matches the stops ahead is refused
        api.postJsonAs(dispatcher, "/api/v1/routes/" + routeId + "/reoptimization",
                        json("{'order':['%s']}", reversed.getFirst()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTE_CHANGED"));
        api.postJsonAs(dispatcher, "/api/v1/routes/" + routeId + "/reoptimization", json("{'order':[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aBrokenDownTrucksStopsGoWhereTheyFitAndTheRestStay() throws Exception {
        publishTodaysPlan();
        List<String> routeIds = awaitRoutes(2);
        String broken = routeIds.get(0);
        String other = routeIds.get(1);
        List<String> brokenStops = JsonPath.read(api.getAs(dispatcher, "/api/v1/routes/" + broken).andReturn()
                .getResponse().getContentAsString(), "$.stops[*].id");
        List<String> otherStops = JsonPath.read(api.getAs(dispatcher, "/api/v1/routes/" + other).andReturn()
                .getResponse().getContentAsString(), "$.stops[*].id");

        // Both trucks leave full: nothing fits on the other one
        api.getAs(dispatcher, "/api/v1/routes/" + broken + "/redistribution")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(brokenStops.size()))
                .andExpect(jsonPath("$.receivers", hasSize(0)))
                .andExpect(jsonPath("$.left", hasSize(brokenStops.size())))
                .andExpect(jsonPath("$.left[0].reason").value("CAPACITY"));
        api.getAs(api.newMember(owner, "VIEWER"), "/api/v1/routes/" + broken + "/redistribution")
                .andExpect(status().isForbidden());

        // A store of the other route cancels: its boxes make room for one stop of the broken truck
        api.postJsonAs(dispatcher, "/api/v1/stops/" + otherStops.getFirst() + "/cancel", json("{'reason':'Cerró'}"))
                .andExpect(status().isOk());
        String proposal = api.getAs(dispatcher, "/api/v1/routes/" + broken + "/redistribution")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receivers", hasSize(1)))
                .andExpect(jsonPath("$.receivers[0].routeId").value(other))
                .andExpect(jsonPath("$.receivers[0].received", hasSize(1)))
                .andExpect(jsonPath("$.receivers[0].received[0].arrival").isNotEmpty())
                .andExpect(jsonPath("$.receivers[0].returnsAfter").isNotEmpty())
                .andExpect(jsonPath("$.left", hasSize(brokenStops.size() - 1)))
                .andReturn().getResponse().getContentAsString();
        String moved = JsonPath.read(proposal, "$.receivers[0].received[0].stopId");
        List<String> order = JsonPath.read(proposal, "$.receivers[0].order");
        assertThat(order).hasSize(otherStops.size()).contains(moved);
        String body = json("{'routes':[{'routeId':'%s','order':['%s']}]}", other, String.join("','", order));

        api.postJsonAs(dispatcher, "/api/v1/routes/" + broken + "/redistribution", body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(brokenStops.size() - 1))
                .andExpect(jsonPath("$.receivers", hasSize(0)));
        String route = api.getAs(dispatcher, "/api/v1/routes/" + other).andReturn().getResponse()
                .getContentAsString();
        List<String> pendingIds = JsonPath.read(route, "$.stops[?(@.status == 'PENDING')].id");
        List<Integer> sequences = JsonPath.read(route, "$.stops[*].sequence");
        assertThat(pendingIds).containsExactlyElementsOf(order);
        assertThat(sequences).doesNotHaveDuplicates().isSorted();

        // The same proposal again no longer matches what is on the routes
        api.postJsonAs(dispatcher, "/api/v1/routes/" + broken + "/redistribution", body)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTE_CHANGED"));
        api.postJsonAs(dispatcher, "/api/v1/routes/" + broken + "/redistribution", json("{'routes':[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aDriverEndsTheDayOnABreakAndTheOfficeClosesARouteThatNeverLeft() throws Exception {
        publishTodaysPlan();
        List<String> routeIds = awaitRoutes(2);
        String driver = activate("Juan Pérez");
        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        List<String> stops = JsonPath.read(day, "$.route.stops[*].id");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','routeId':'%s'},"
                        + "{'clientActionId':'%s','kind':'START_BREAK','routeId':'%s'}]}",
                UUID.randomUUID(), routeId, UUID.randomUUID(), routeId))
                .andExpect(jsonPath("$.results[*].result", contains("APPLIED", "APPLIED")));
        // The phone broke: the office records every stop for the driver
        for (String stop : stops) {
            api.postJsonAs(dispatcher, "/api/v1/stops/" + stop + "/outcome",
                            json("{'delivered':false,'reason':'CUSTOMER_CLOSED'}"))
                    .andExpect(status().isOk());
        }

        // The driver never resumed and ends the day: the break ends with it
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'COMPLETE_ROUTE','routeId':'%s'}]}",
                UUID.randomUUID(), routeId))
                .andExpect(jsonPath("$.results[0].result").value("APPLIED"));
        api.getAs(dispatcher, "/api/v1/routes/" + routeId)
                .andExpect(jsonPath("$.summary.status").value("COMPLETED"));

        // The other truck never left: the office closes its route with every stop still open
        String other = routeIds.stream().filter(id -> !id.equals(routeId)).findFirst().orElseThrow();
        api.postJsonAs(dispatcher, "/api/v1/routes/" + other + "/close",
                        json("{'reason':'VEHICLE_PROBLEM','notes':'Se descompuso'}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        api.getAs(dispatcher, "/api/v1/routes/" + other)
                .andExpect(jsonPath("$.stops[*].status", everyItem(is("FAILED"))));
        // Every order of the day can be rescheduled
        api.getAs(dispatcher, "/api/v1/orders?date=" + today)
                .andExpect(jsonPath("$.items[*].status", everyItem(is("FAILED"))));
    }

    @Test
    void aStopMovedBackToATruckInTheDepotIsPlannedAgain() throws Exception {
        publishTodaysPlan();
        List<String> routeIds = awaitRoutes(2);
        String driver = activate("Juan Pérez");
        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        String stop = JsonPath.read(day, "$.route.stops[0].id");
        String orderId = JsonPath.read(day, "$.route.stops[0].orders[0].orderId");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','routeId':'%s'}]}",
                UUID.randomUUID(), routeId))
                .andExpect(jsonPath("$.results[0].result").value("APPLIED"));
        api.getAs(dispatcher, "/api/v1/orders/" + orderId).andExpect(jsonPath("$.status").value("IN_TRANSIT"));

        // The office gives the stop to the truck still in the depot: the order waits for that truck to leave
        String other = routeIds.stream().filter(id -> !id.equals(routeId)).findFirst().orElseThrow();
        api.postJsonAs(dispatcher, "/api/v1/stops/" + stop + "/reassign", json("{'routeId':'%s'}", other))
                .andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/orders/" + orderId).andExpect(jsonPath("$.status").value("PLANNED"));
    }

    @Test
    void aCancelledOrderTakesItsStopOffTheRouteUnlessItSharesIt() throws Exception {
        // A second order for the first store travels on the same stop
        String shared = id(api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'externalRef':'P-0B','customerCode':'T-0','serviceDate':'%s','demand':[1000,0]}", today))
                .andExpect(status().isCreated()));
        publishTodaysPlan();
        awaitRoutes(2);
        String orders = api.getAs(dispatcher, "/api/v1/orders?date=" + today).andReturn().getResponse()
                .getContentAsString();
        String alone = JsonPath.<List<String>>read(orders, "$.items[?(@.externalRef=='P-1')].id").getFirst();
        String placed = api.getAs(dispatcher, "/api/v1/orders/" + alone + "/stop").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String aloneStop = JsonPath.read(placed, "$.stopId");
        String routeId = JsonPath.read(placed, "$.route.summary.id");
        String sharedPlaced = api.getAs(dispatcher, "/api/v1/orders/" + shared + "/stop")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String sharedStop = JsonPath.read(sharedPlaced, "$.stopId");
        assertThat(JsonPath.<List<String>>read(sharedPlaced,
                "$.route.stops[?(@.id=='" + sharedStop + "')].orders[*].orderId")).hasSize(2);

        // The store closed: its only order is cancelled and its stop leaves the route with it
        api.postJsonAs(dispatcher, "/api/v1/orders/" + alone + "/cancel", json("{'reason':'La tienda cerró'}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        api.getAs(dispatcher, "/api/v1/routes/" + routeId)
                .andExpect(jsonPath("$.stops[?(@.id=='" + aloneStop + "')].status", contains("CANCELLED")))
                .andExpect(jsonPath("$.summary.changedAt").isNotEmpty());

        // An order that shares its stop is refused, and nothing changes
        api.postJsonAs(dispatcher, "/api/v1/orders/" + shared + "/cancel", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_SHARES_STOP"));
        api.getAs(dispatcher, "/api/v1/orders/" + shared).andExpect(jsonPath("$.status").value("PLANNED"));

        // Closing the route leaves the cancelled order cancelled
        api.postJsonAs(dispatcher, "/api/v1/routes/" + routeId + "/close", "{}").andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/orders/" + alone).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    // Links a phone to the driver and returns its authorization header
    private String activate(String driverName) throws Exception {
        String token = JsonPath.read(api.postJsonAs(owner, "/api/v1/drivers/" + driverIds.get(driverName)
                        + "/devices/activation", "{}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.token");
        return "Bearer " + JsonPath.read(anonymous("/api/v1/auth/driver/activation",
                        json("{'token':'%s','pin':'7391'}", token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private String lastMinuteOrder(String ref, String code, double latitude, double longitude) throws Exception {
        api.postJsonAs(dispatcher, "/api/v1/customers", json(
                        "{'customer':{'code':'%s','name':'Tienda %s'},'location':{'addressLine':'Av. Colón 900',"
                                + "'city':'Monterrey','latitude':%s,'longitude':%s}}", code, code.substring(2),
                        latitude, longitude))
                .andExpect(status().isCreated());
        return id(api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'externalRef':'%s','customerCode':'%s','serviceDate':'%s','demand':[5000,0]}", ref, code,
                        today))
                .andExpect(status().isCreated()));
    }

    private void awaitDraft(String id) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (!"DRAFT".equals(JsonPath.read(api.getAs(dispatcher, "/api/v1/plans/" + id).andReturn()
                .getResponse().getContentAsString(), "$.summary.status"))) {
            if (Instant.now().isAfter(deadline)) {
                fail("The optimization did not finish in time");
            }
            Thread.sleep(250);
        }
    }

    private String publishTodaysPlan() throws Exception {
        String id = JsonPath.read(api.postJsonAs(dispatcher, "/api/v1/plans", json(
                                "{'serviceDate':'%s','timeLimitSeconds':5}", today))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString(), "$.summary.id");
        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isAccepted());
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (!"DRAFT".equals(JsonPath.read(api.getAs(dispatcher, "/api/v1/plans/" + id).andReturn()
                .getResponse().getContentAsString(), "$.summary.status"))) {
            if (Instant.now().isAfter(deadline)) {
                fail("The optimization did not finish in time");
            }
            Thread.sleep(250);
        }
        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/publish", "{}").andExpect(status().isOk());
        return id;
    }

    // Routes are created after the publication commits
    private List<String> awaitRoutes(int count) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(deadline)) {
            List<String> ids = JsonPath.read(api.getAs(dispatcher, "/api/v1/routes?date=" + today).andReturn()
                    .getResponse().getContentAsString(), "$[*].id");
            if (ids.size() >= count) {
                return ids;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("The routes of the published plan were not created in time");
    }

    private ResultActions anonymous(String path, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions batch(String driver, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/driver/actions:batch").header(HttpHeaders.AUTHORIZATION, driver)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private ResultActions locations(String driver, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/driver/locations:batch").header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions upload(String driver, UUID fileId, byte[] content) throws Exception {
        return mockMvc.perform(put("/api/v1/driver/files/" + fileId).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.IMAGE_JPEG).content(content));
    }

    private static double[] point(String day, int stop) {
        Number latitude = JsonPath.read(day, "$.route.stops[" + stop + "].point.latitude");
        Number longitude = JsonPath.read(day, "$.route.stops[" + stop + "].point.longitude");
        return new double[] {latitude.doubleValue(), longitude.doubleValue()};
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

}
