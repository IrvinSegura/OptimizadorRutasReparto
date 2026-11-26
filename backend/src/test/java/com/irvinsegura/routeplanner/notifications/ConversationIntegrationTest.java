package com.irvinsegura.routeplanner.notifications;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeChannel;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The two conversations of a day: the office and the driver talk about an incident in its own thread, and the office
 * answers what a store reported from its tracking page. Each side only reaches its own: a driver the incidents of
 * their routes, a link its own stop.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ConversationIntegrationTest {

    private static final String ALL_WEEK = "{'MONDAY':{'starts':'00:00','ends':'23:59'},"
            + "'TUESDAY':{'starts':'00:00','ends':'23:59'},'WEDNESDAY':{'starts':'00:00','ends':'23:59'},"
            + "'THURSDAY':{'starts':'00:00','ends':'23:59'},'FRIDAY':{'starts':'00:00','ends':'23:59'},"
            + "'SATURDAY':{'starts':'00:00','ends':'23:59'},'SUNDAY':{'starts':'00:00','ends':'23:59'}}";
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerFeedbackRepository feedback;

    @Autowired
    private NotificationRepository notices;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;
    private LocalDate today;
    private String driverId;
    private String otherDriverId;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Abarrotes El Norte");
        dispatcher = api.newMember(owner, "DISPATCHER");
        today = LocalDate.now(ZoneId.of("America/Mexico_City"));

        String depotId = id(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS','latitude':25.7781,'longitude':-100.1880,'loadingOpens':'00:00',"
                                + "'loadingCloses':'23:59'}"))
                .andExpect(status().isCreated()));
        String vehicleId = id(api.postJsonAs(owner, "/api/v1/vehicles", json(
                        "{'name':'Camión 1','plate':'NL-101-A','type':'TRUCK_3_5T','capacity':[100000,36],"
                                + "'depotId':'%s'}", depotId))
                .andExpect(status().isCreated()));
        driverId = id(api.postJsonAs(owner, "/api/v1/drivers", json(
                        "{'fullName':'Juan Pérez Gómez'," + ApiClient.DRIVER_PAPERS
                                + "'defaultVehicleId':'%s','maxWorkMinutes':960,'shifts':%s}", vehicleId, ALL_WEEK))
                .andExpect(status().isCreated()));
        // A driver of the same company with no route today
        otherDriverId = id(api.postJsonAs(owner, "/api/v1/drivers", json(
                        "{'fullName':'Luis Treviño Garza'," + ApiClient.DRIVER_PAPERS
                                + "'maxWorkMinutes':960,'shifts':{}}"))
                .andExpect(status().isCreated()));
        double[][] stores = {{25.6866, -100.3161}, {25.7210, -100.2950}};
        for (int i = 0; i < stores.length; i++) {
            api.postJsonAs(dispatcher, "/api/v1/customers", json(
                            "{'customer':{'code':'N-%d','name':'Tienda %d','phone':'81 1234 57%02d',"
                                    + "'email':'norte%d@example.com'},'location':{'addressLine':'Av. Madero %d',"
                                    + "'city':'Monterrey','latitude':%s,'longitude':%s}}", i, i, i, i, 200 + i,
                            stores[i][0], stores[i][1]))
                    .andExpect(status().isCreated());
            api.postJsonAs(dispatcher, "/api/v1/orders", json(
                            "{'externalRef':'N-P-%d','customerCode':'N-%d','serviceDate':'%s','demand':[25000,12]}",
                            i, i, today))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void theOfficeAndTheDriverTalkAboutAnIncidentAndNoOtherDriverReadsIt() throws Exception {
        publishTodaysPlan();
        String driver = activate(driverId);
        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','routeId':'%s'}]}",
                UUID.randomUUID(), routeId));

        // The driver reports heavy traffic and writes about it; sending the message twice keeps one
        UUID incidentId = UUID.randomUUID();
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'REPORT_INCIDENT','routeId':'%s',"
                + "'incidentId':'%s','incidentKind':'TRAFFIC','description':'Choque en Constitución'}]}",
                UUID.randomUUID(), routeId, incidentId));
        UUID first = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            driverPost(driver, incidentId, first, "¿Me desvío por Morones Prieto?")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.messages", hasSize(1)))
                    .andExpect(jsonPath("$.incident.awaitingOffice").value(true));
        }

        // The office sees the incident waits on it, reads the thread and answers
        api.getAs(dispatcher, "/api/v1/incidents?date=" + today).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(incidentId.toString()))
                .andExpect(jsonPath("$[0].messages").value(1))
                .andExpect(jsonPath("$[0].awaitingOffice").value(true));
        api.getAs(dispatcher, "/api/v1/incidents/" + incidentId + "/messages").andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].author").value("DRIVER"))
                .andExpect(jsonPath("$.messages[0].body").value("¿Me desvío por Morones Prieto?"));
        api.postJsonAs(dispatcher, "/api/v1/incidents/" + incidentId + "/messages", json(
                        "{'id':'%s','body':'Sí, y avisa al llegar a la tienda'}", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages", hasSize(2)))
                .andExpect(jsonPath("$.messages[1].author").value("OFFICE"))
                .andExpect(jsonPath("$.incident.awaitingOffice").value(false));
        api.postJsonAs(dispatcher, "/api/v1/incidents/" + incidentId + "/messages", json(
                        "{'id':'%s','body':'   '}", UUID.randomUUID()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DISPATCH"));

        // The driver reads the answer on the phone
        mockMvc.perform(get("/api/v1/driver/incidents").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].incident.kind").value("TRAFFIC"))
                .andExpect(jsonPath("$[0].messages", hasSize(2)))
                .andExpect(jsonPath("$[0].messages[1].body").value("Sí, y avisa al llegar a la tienda"));

        // Another driver neither lists nor writes on it: to them it does not exist
        String other = activate(otherDriverId);
        mockMvc.perform(get("/api/v1/driver/incidents").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        driverPost(other, incidentId, UUID.randomUUID(), "Yo también voy por ahí")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"));
        api.getAs(dispatcher, "/api/v1/incidents/" + incidentId + "/messages")
                .andExpect(jsonPath("$.messages", hasSize(2)));
    }

    @Test
    void theOfficeAnswersWhatAStoreReportedAndOnlyThatStoreSeesIt() throws Exception {
        publishTodaysPlan();
        String driver = activate(driverId);
        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        List<String> stops = JsonPath.read(day, "$.route.stops[*].id");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','routeId':'%s'}]}",
                UUID.randomUUID(), routeId));
        awaitJson("/api/v1/notifications?date=" + today, body -> !JsonPath.<List<?>>read(body, "$").isEmpty());
        String token = tokenOf(stops.get(0));
        String otherToken = tokenOf(stops.get(1));

        // A problem is reported once the delivery is done, and only about the store's own delivery
        mockMvc.perform(post("/api/v1/public/track/" + otherToken + "/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'kind':'PROBLEM','message':'No llegó nada'}")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REQUEST_NOT_OPEN"));
        deliverFirstStop(driver, day, routeId, stops.get(0));
        mockMvc.perform(post("/api/v1/public/track/" + token + "/requests").contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'kind':'PROBLEM','message':'Llegó una caja aplastada'}")))
                .andExpect(status().isCreated());

        // The office sees it among the alerts and answers it once
        String alerts = awaitJson("/api/v1/alerts?date=" + today,
                body -> !JsonPath.<List<?>>read(body, "$[?(@.kind=='CUSTOMER_REQUEST')]").isEmpty());
        String requestId = JsonPath.<List<String>>read(alerts, "$[?(@.kind=='CUSTOMER_REQUEST')].requestId").get(0);
        api.postJsonAs(dispatcher, "/api/v1/customer-requests/" + requestId + "/reply", json(
                        "{'reply':'Te cambiamos la caja\\nmañana temprano'}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Te cambiamos la caja\nmañana temprano"))
                .andExpect(jsonPath("$.channels[0]").value("EMAIL"));
        api.postJsonAs(dispatcher, "/api/v1/customer-requests/" + requestId + "/reply", json(
                        "{'reply':'Otra respuesta'}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REPLIED"));
        api.getAs(dispatcher, "/api/v1/alerts?date=" + today)
                .andExpect(jsonPath("$[?(@.kind=='CUSTOMER_REQUEST')].reply").value(
                        org.hamcrest.Matchers.contains("Te cambiamos la caja\nmañana temprano")))
                .andExpect(jsonPath("$[?(@.kind=='CUSTOMER_REQUEST')].acknowledgedAt",
                        org.hamcrest.Matchers.everyItem(notNullValue())));

        // The answer reaches the store by email and shows on its page; the other store sees nothing of it
        Notice email = notice(stops.get(0), NoticeKind.OFFICE_REPLY, NoticeChannel.EMAIL);
        assertThat(email.subject()).isEqualTo("Abarrotes El Norte respondió tu mensaje");
        assertThat(email.body()).contains("Te cambiamos la caja mañana temprano").contains("/s/" + token);
        mockMvc.perform(get("/api/v1/public/track/" + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests", hasSize(1)))
                .andExpect(jsonPath("$.requests[0].reply").value("Te cambiamos la caja\nmañana temprano"));
        mockMvc.perform(get("/api/v1/public/track/" + otherToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests", hasSize(0)));
    }

    @Test
    void theInboxListsTheConversationsOfTheChosenDaysAndWhatWaitsOnTheOffice() throws Exception {
        publishTodaysPlan();
        String driver = activate(driverId);
        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        List<String> stops = JsonPath.read(day, "$.route.stops[*].id");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','routeId':'%s'}]}",
                UUID.randomUUID(), routeId));
        awaitJson("/api/v1/notifications?date=" + today, body -> !JsonPath.<List<?>>read(body, "$").isEmpty());

        // The driver writes about an incident and a store leaves instructions: both wait on the office
        UUID incidentId = UUID.randomUUID();
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'REPORT_INCIDENT','routeId':'%s',"
                + "'incidentId':'%s','incidentKind':'TRAFFIC','description':'Choque en Constitución'}]}",
                UUID.randomUUID(), routeId, incidentId));
        driverPost(driver, incidentId, UUID.randomUUID(), "Voy media hora tarde").andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/public/track/" + tokenOf(stops.get(0)) + "/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'kind':'INSTRUCTIONS','message':'Entren por la calle de atrás'}")))
                .andExpect(status().isCreated());

        String week = "?from=" + today.minusDays(6) + "&to=" + today;
        api.getAs(dispatcher, "/api/v1/incident-threads" + week).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].incident.id").value(incidentId.toString()))
                .andExpect(jsonPath("$[0].serviceDate").value(today.toString()))
                .andExpect(jsonPath("$[0].vehicleName").value("Camión 1"))
                .andExpect(jsonPath("$[0].driverName").value("Juan Pérez Gómez"))
                .andExpect(jsonPath("$[0].lastBody").value("Voy media hora tarde"))
                .andExpect(jsonPath("$[0].lastAuthor").value("DRIVER"))
                .andExpect(jsonPath("$[0].pending").value(true));
        String requests = awaitJson("/api/v1/customer-requests" + week,
                body -> !JsonPath.<List<?>>read(body, "$[?(@.vehicleName)]").isEmpty());
        assertThat(JsonPath.<List<?>>read(requests, "$")).hasSize(1);
        assertThat(JsonPath.<String>read(requests, "$[0].kind")).isEqualTo("INSTRUCTIONS");
        assertThat(JsonPath.<String>read(requests, "$[0].message")).isEqualTo("Entren por la calle de atrás");
        assertThat(JsonPath.<String>read(requests, "$[0].customerName")).startsWith("Tienda");
        assertThat(JsonPath.<Boolean>read(requests, "$[0].pending")).isTrue();
        assertThat(JsonPath.<Object>read(requests, "$[0].seenAt")).isNull();
        String requestId = JsonPath.read(requests, "$[0].id");

        // Marking its alert as seen does not settle it: the store still waits for an answer
        String alertId = JsonPath.read(requests, "$[0].alertId");
        api.postJsonAs(dispatcher, "/api/v1/alerts/" + alertId + "/acknowledgement", "{}")
                .andExpect(status().isNoContent());
        api.getAs(dispatcher, "/api/v1/customer-requests" + week)
                .andExpect(jsonPath("$[0].seenAt").value(notNullValue()))
                .andExpect(jsonPath("$[0].pending").value(true));

        // Days without deliveries list nothing
        String before = "?from=" + today.minusDays(9) + "&to=" + today.minusDays(1);
        api.getAs(dispatcher, "/api/v1/incident-threads" + before).andExpect(jsonPath("$", hasSize(0)));
        api.getAs(dispatcher, "/api/v1/customer-requests" + before).andExpect(jsonPath("$", hasSize(0)));

        // Once the office answers both, nothing waits on it any more
        api.postJsonAs(dispatcher, "/api/v1/incidents/" + incidentId + "/messages", json(
                        "{'id':'%s','body':'Enterado, avisamos a la tienda'}", UUID.randomUUID()))
                .andExpect(status().isOk());
        api.postJsonAs(dispatcher, "/api/v1/customer-requests/" + requestId + "/reply", json(
                        "{'reply':'Le avisamos al chofer'}"))
                .andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/incident-threads" + week)
                .andExpect(jsonPath("$[0].lastAuthor").value("OFFICE"))
                .andExpect(jsonPath("$[0].pending").value(false));
        api.getAs(dispatcher, "/api/v1/customer-requests" + week)
                .andExpect(jsonPath("$[0].reply").value("Le avisamos al chofer"))
                .andExpect(jsonPath("$[0].seenAt").value(notNullValue()))
                .andExpect(jsonPath("$[0].pending").value(false));

        // More than 31 days, or a range that ends before it starts, is refused
        for (String path : List.of("/api/v1/incident-threads", "/api/v1/customer-requests")) {
            api.getAs(dispatcher, path + "?from=" + today.minusDays(31) + "&to=" + today)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
            api.getAs(dispatcher, path + "?from=" + today + "&to=" + today.minusDays(1))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
            api.getAs(dispatcher, path + "?from=" + today.minusDays(30) + "&to=" + today)
                    .andExpect(status().isOk());
        }

        // Another company sees none of it
        Operator stranger = api.newOperator("Distribuidora del Sur");
        api.getAs(stranger, "/api/v1/incident-threads" + week).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        api.getAs(stranger, "/api/v1/customer-requests" + week).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    private void deliverFirstStop(String driver, String day, String routeId, String stopId) throws Exception {
        UUID photo = UUID.randomUUID();
        upload(driver, photo);
        UUID signature = UUID.randomUUID();
        upload(driver, signature);
        List<String> orderIds = JsonPath.read(day, "$.route.stops[0].orders[*].orderId");
        String orders = String.join(",", orderIds.stream()
                .map(order -> json("{'orderId':'%s','outcome':'DELIVERED'}", order)).toList());
        Number latitude = JsonPath.read(day, "$.route.stops[0].point.latitude");
        Number longitude = JsonPath.read(day, "$.route.stops[0].point.longitude");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'DELIVER','deviceTime':'%s','routeId':'%s',"
                        + "'stopId':'%s','latitude':%s,'longitude':%s,'receivedBy':'Encargado','orders':[%s],"
                        + "'photoIds':['%s'],'signatureId':'%s'}]}", UUID.randomUUID(),
                Instant.now().truncatedTo(ChronoUnit.SECONDS), routeId, stopId, latitude, longitude, orders, photo,
                signature));
    }

    private ResultActions driverPost(String driver, UUID incidentId, UUID messageId, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/driver/incidents/" + incidentId + "/messages")
                .header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("{'id':'%s','body':'%s'}", messageId, body)));
    }

    private Notice notice(String stopId, NoticeKind kind, NoticeChannel channel) {
        return TenantContext.callAs(owner.organizationId(), () -> new TransactionTemplate(transactionManager)
                .execute(status -> notices.ofStop(UUID.fromString(stopId)).stream()
                        .filter(notice -> notice.kind() == kind && notice.channel() == channel)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("No " + kind + " notice on " + channel))));
    }

    private String tokenOf(String stopId) {
        return TenantContext.callAs(owner.organizationId(), () -> new TransactionTemplate(transactionManager)
                .execute(status -> feedback.linkOfStop(UUID.fromString(stopId)).orElseThrow().token()));
    }

    private String awaitJson(String path, Predicate<String> ready) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        String body = null;
        while (Instant.now().isBefore(deadline)) {
            body = api.getAs(dispatcher, path).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString();
            if (ready.test(body)) {
                return body;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Still waiting on " + path + ": " + body);
    }

    private String activate(String driver) throws Exception {
        String token = JsonPath.read(api.postJsonAs(owner, "/api/v1/drivers/" + driver + "/devices/activation",
                        "{}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.token");
        return "Bearer " + JsonPath.read(mockMvc.perform(post("/api/v1/auth/driver/activation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'token':'%s','pin':'4826'}", token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private void publishTodaysPlan() throws Exception {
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
        awaitJson("/api/v1/routes?date=" + today, body -> !JsonPath.<List<?>>read(body, "$").isEmpty());
    }

    private void batch(String driver, String body) throws Exception {
        mockMvc.perform(post("/api/v1/driver/actions:batch").header(HttpHeaders.AUTHORIZATION, driver)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    }

    private void upload(String driver, UUID fileId) throws Exception {
        mockMvc.perform(put("/api/v1/driver/files/" + fileId).header(HttpHeaders.AUTHORIZATION, driver)
                        .contentType(MediaType.IMAGE_JPEG).content(JPEG))
                .andExpect(status().isNoContent());
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
