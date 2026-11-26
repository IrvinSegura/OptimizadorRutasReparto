package com.irvinsegura.routeplanner.notifications;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeChannel;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.WebhookSignature;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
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
 * The customer's side of a day: the store hears on WhatsApp and by email when the route leaves, hears it is next and
 * follows the truck on the public page, rates the delivery, and the dispatcher gets an alert for the stop that
 * failed. WhatsApp's status reports reach the notices through the signed webhook.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CustomerNoticeFlowIntegrationTest {

    private static final String ALL_WEEK = "{'MONDAY':{'starts':'00:00','ends':'23:59'},"
            + "'TUESDAY':{'starts':'00:00','ends':'23:59'},'WEDNESDAY':{'starts':'00:00','ends':'23:59'},"
            + "'THURSDAY':{'starts':'00:00','ends':'23:59'},'FRIDAY':{'starts':'00:00','ends':'23:59'},"
            + "'SATURDAY':{'starts':'00:00','ends':'23:59'},'SUNDAY':{'starts':'00:00','ends':'23:59'}}";
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};
    private static final String APP_SECRET = "meta-app-secret-for-tests";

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

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Abarrotes La Esperanza");
        dispatcher = api.newMember(owner, "DISPATCHER");
        today = LocalDate.now(ZoneId.of("America/Mexico_City"));

        String depotId = id(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS','latitude':25.7781,'longitude':-100.1880,'loadingOpens':'00:00',"
                                + "'loadingCloses':'23:59'}"))
                .andExpect(status().isCreated()));
        String vehicleId = id(api.postJsonAs(owner, "/api/v1/vehicles", json(
                        "{'name':'Camión 1','plate':'NL-001-A','type':'TRUCK_3_5T','capacity':[100000,36],'depotId':'%s'}", depotId))
                .andExpect(status().isCreated()));
        driverId = id(api.postJsonAs(owner, "/api/v1/drivers", json(
                        "{'fullName':'Juan Pérez Gómez'," + ApiClient.DRIVER_PAPERS
                                + "'defaultVehicleId':'%s','maxWorkMinutes':960,'shifts':%s}",
                        vehicleId, ALL_WEEK))
                .andExpect(status().isCreated()));
        double[][] stores = {{25.6866, -100.3161}, {25.7210, -100.2950}};
        for (int i = 0; i < stores.length; i++) {
            api.postJsonAs(dispatcher, "/api/v1/customers", json(
                            "{'customer':{'code':'T-%d','name':'Tienda %d','phone':'81 1234 56%02d',"
                                    + "'email':'tienda%d@example.com'},'location':{'addressLine':'Av. Juárez %d',"
                                    + "'city':'Monterrey','latitude':%s,'longitude':%s}}", i, i, i, i, 100 + i,
                            stores[i][0], stores[i][1]))
                    .andExpect(status().isCreated());
            api.postJsonAs(dispatcher, "/api/v1/orders", json(
                            "{'externalRef':'P-%d','customerCode':'T-%d','serviceDate':'%s','demand':[25000,12]}", i,
                            i, today))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void theStoreHearsFollowsAndRatesItsDelivery() throws Exception {
        // The owner connects the business number; the panel never reads the secrets back
        String channel = api.putJsonAs(owner, "/api/v1/notifications/whatsapp", json(
                        "{'phoneNumberId':'1234567890','displayPhoneNumber':'+52 81 0000 0000',"
                                + "'accessToken':'EAAG-test-token','appSecret':'%s','enabled':true}", APP_SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.webhookUrl").value(org.hamcrest.Matchers.containsString(
                        "/api/v1/webhooks/whatsapp/")))
                .andReturn().getResponse().getContentAsString();
        String webhook = URI_PATH.apply(JsonPath.read(channel, "$.webhookUrl"));
        String verifyToken = JsonPath.read(channel, "$.verifyToken");
        api.putJsonAs(dispatcher, "/api/v1/notifications/whatsapp", json("{'phoneNumberId':'1234567890','enabled':true}"))
                .andExpect(status().isForbidden());

        publishTodaysPlan();
        String driver = activateDriver();
        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        List<String> stops = JsonPath.read(day, "$.route.stops[*].id");
        assertThat(stops).hasSize(2);

        // The route leaves: the first store hears it is next, the second when to expect the truck
        Instant started = Instant.now().minus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','deviceTime':'%s',"
                + "'routeId':'%s'}]}", UUID.randomUUID(), started, routeId));
        String sent = awaitNotices(list -> list.size() >= 4 && list.stream().allMatch(n -> !"QUEUED".equals(n)));
        assertThat(JsonPath.<List<String>>read(sent, "$[?(@.stopId=='" + stops.get(0) + "')].kind"))
                .containsOnly("NEXT_STOP");
        assertThat(JsonPath.<List<String>>read(sent, "$[?(@.stopId=='" + stops.get(1) + "')].kind"))
                .containsOnly("ROUTE_STARTED");
        assertThat(JsonPath.<List<String>>read(sent, "$[*].channel")).contains("WHATSAPP", "EMAIL");
        // The panel sees whom it reached, not the whole number
        assertThat(JsonPath.<List<String>>read(sent, "$[?(@.channel=='WHATSAPP')].recipient"))
                .allMatch(recipient -> recipient.startsWith("+*")
                        && (recipient.endsWith("5600") || recipient.endsWith("5601")));

        // The WhatsApp template got the customer, the company, the time and the link, in that order
        Notice nextStop = notice(stops.get(0), NoticeKind.NEXT_STOP, NoticeChannel.WHATSAPP);
        assertThat(nextStop.templateName()).isEqualTo("siguiente_parada");
        // The solver picks the order, so the first store may be either one; its number and its name go together
        String store = nextStop.recipient().substring(nextStop.recipient().length() - 1);
        String otherStore = "0".equals(store) ? "1" : "0";
        assertThat(nextStop.recipient()).isIn("528112345600", "528112345601");
        assertThat(nextStop.templateParameters()).hasSize(4);
        assertThat(nextStop.templateParameters().get(0)).isEqualTo("Tienda " + store);
        assertThat(nextStop.templateParameters().get(1)).isEqualTo("Abarrotes La Esperanza");
        assertThat(nextStop.templateParameters().get(2)).matches("\\d{2}:\\d[05]");
        String token = tokenOf(stops.get(0));
        assertThat(nextStop.templateParameters().get(3)).endsWith("/s/" + token);

        // The store opens its link: its own stop, the truck coming to it, and nothing about the other store
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        mockMvc.perform(post("/api/v1/driver/locations:batch").header(HttpHeaders.AUTHORIZATION, driver)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'routeId':'%s','points':[{'recordedAt':'%s','latitude':25.70,"
                                + "'longitude':-100.25,'accuracy':10,'speed':8}]}", routeId, now.minusSeconds(20))))
                .andExpect(status().isOk());
        // The page wears the organization's color
        api.putJsonAs(owner, "/api/v1/organization/brand/color", json("{'color':'#0f7a3d'}"))
                .andExpect(status().isOk());
        publicView(token).andExpect(status().isOk())
                .andExpect(header("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.organizationName").value("Abarrotes La Esperanza"))
                .andExpect(jsonPath("$.brandColor").value("#0f7a3d"))
                .andExpect(jsonPath("$.logoUrl").doesNotExist())
                .andExpect(jsonPath("$.customerName").value("Tienda " + store))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.next").value(true))
                .andExpect(jsonPath("$.stopsBefore").value(0))
                .andExpect(jsonPath("$.vehicle.point.latitude").value(25.70))
                .andExpect(jsonPath("$.driverName").value("Juan"))
                .andExpect(jsonPath("$.canRate").value(false));
        String secondToken = tokenOf(stops.get(1));
        publicView(secondToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.next").value(false))
                .andExpect(jsonPath("$.stopsBefore").value(1))
                .andExpect(jsonPath("$.vehicle").doesNotExist());
        publicView("x".repeat(43)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRACKING_LINK_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/public/track/" + token + "/events")).andExpect(request().asyncStarted());
        mockMvc.perform(post("/api/v1/public/track/" + secondToken + "/rating")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"score\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RATING_NOT_OPEN"));

        // Delivered: the store gets its receipt, the next store hears it is next
        UUID photo = UUID.randomUUID();
        upload(driver, photo);
        UUID signature = UUID.randomUUID();
        upload(driver, signature);
        List<String> firstOrders = JsonPath.read(day, "$.route.stops[0].orders[*].orderId");
        String orders = String.join(",", firstOrders.stream()
                .map(order -> json("{'orderId':'%s','outcome':'DELIVERED'}", order)).toList());
        double[] first = point(day, 0);
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'DELIVER','deviceTime':'%s','routeId':'%s',"
                        + "'stopId':'%s','latitude':%s,'longitude':%s,'receivedBy':'Encargado','orders':[%s],"
                        + "'photoIds':['%s'],'signatureId':'%s'}]}", UUID.randomUUID(), now, routeId, stops.get(0),
                first[0], first[1], orders, photo, signature));
        awaitNotices(list -> list.size() >= 8);
        assertThat(notice(stops.get(0), NoticeKind.DELIVERED, NoticeChannel.EMAIL).subject())
                .isEqualTo("Abarrotes La Esperanza: entregamos tu pedido");
        assertThat(notice(stops.get(1), NoticeKind.NEXT_STOP, NoticeChannel.WHATSAPP)).isNotNull();

        // The store rates it once from the page
        mockMvc.perform(post("/api/v1/public/track/" + token + "/rating").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":5,\"comment\":\"Llegó a tiempo\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.score").value(5));
        mockMvc.perform(post("/api/v1/public/track/" + token + "/rating").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_RATED"));
        publicView(token).andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.rating.score").value(5))
                .andExpect(jsonPath("$.canRate").value(false));
        api.getAs(dispatcher, "/api/v1/ratings?date=" + today).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].customerName").value("Tienda " + store))
                .andExpect(jsonPath("$[0].comment").value("Llegó a tiempo"));
        api.getAs(dispatcher, "/api/v1/notifications/stops/" + stops.get(0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.notices", hasSize(4)))
                .andExpect(jsonPath("$.rating.score").value(5));

        // The second store cannot be served: it hears why, and the dispatcher gets an alert
        UUID failPhoto = UUID.randomUUID();
        upload(driver, failPhoto);
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'FAIL','routeId':'%s','stopId':'%s',"
                + "'reason':'CUSTOMER_CLOSED','photoIds':['%s']}]}", UUID.randomUUID(), routeId, stops.get(1),
                failPhoto));
        String alerts = awaitJson("/api/v1/alerts?date=" + today, body -> JsonPath.<List<?>>read(body, "$").size() >= 1);
        assertThat(JsonPath.<String>read(alerts, "$[0].kind")).isEqualTo("STOP_FAILED");
        assertThat(JsonPath.<String>read(alerts, "$[0].customerName")).isEqualTo("Tienda " + otherStore);
        assertThat(JsonPath.<String>read(alerts, "$[0].reason")).isEqualTo("CUSTOMER_CLOSED");
        String alertId = JsonPath.read(alerts, "$[0].id");
        api.postJsonAs(dispatcher, "/api/v1/alerts/" + alertId + "/acknowledgement", "{}")
                .andExpect(status().isNoContent());
        api.getAs(dispatcher, "/api/v1/alerts?date=" + today)
                .andExpect(jsonPath("$[0].acknowledgedAt").isNotEmpty());
        awaitNotices(list -> list.size() >= 10);
        assertThat(notice(stops.get(1), NoticeKind.FAILED, NoticeChannel.WHATSAPP).templateParameters().get(2))
                .isEqualTo("el negocio estaba cerrado");

        // Meta checks the webhook, then reports the receipt as read; a report without its signature is refused
        mockMvc.perform(get(webhook).param("hub.mode", "subscribe").param("hub.verify_token", verifyToken)
                        .param("hub.challenge", "1158201444"))
                .andExpect(status().isOk())
                .andExpect(content().string("1158201444"));
        mockMvc.perform(get(webhook).param("hub.mode", "subscribe").param("hub.verify_token", "wrong")
                        .param("hub.challenge", "1"))
                .andExpect(status().isForbidden());
        Notice receipt = notice(stops.get(0), NoticeKind.DELIVERED, NoticeChannel.WHATSAPP);
        byte[] report = json("{'object':'whatsapp_business_account','entry':[{'changes':[{'field':'messages',"
                        + "'value':{'metadata':{'phone_number_id':'1234567890'},'statuses':[{'id':'%s',"
                        + "'status':'read'},{'id':'%s','status':'delivered'}]}}]}]}", receipt.providerMessageId(),
                receipt.providerMessageId()).getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post(webhook).contentType(MediaType.APPLICATION_JSON).content(report))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(webhook).contentType(MediaType.APPLICATION_JSON).content(report)
                        .header("X-Hub-Signature-256", WebhookSignature.sign(APP_SECRET, report)))
                .andExpect(status().isOk());
        // Read came first and a late "delivered" does not undo it
        assertThat(notice(stops.get(0), NoticeKind.DELIVERED, NoticeChannel.WHATSAPP).status().name())
                .isEqualTo("READ");

        // Another organization sees none of it, although the link still works for whoever holds it
        Operator other = api.newOperator("Distribuidora del Sur");
        api.getAs(other, "/api/v1/notifications?date=" + today).andExpect(jsonPath("$", hasSize(0)));
        api.getAs(other, "/api/v1/alerts?date=" + today).andExpect(jsonPath("$", hasSize(0)));
        api.getAs(other, "/api/v1/ratings?date=" + today).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void aStopCancelledOnTheWayTellsItsCustomerSo() throws Exception {
        publishTodaysPlan();
        String driver = activateDriver();
        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        List<String> stops = JsonPath.read(day, "$.route.stops[*].id");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','deviceTime':'%s',"
                + "'routeId':'%s'}]}", UUID.randomUUID(), Instant.now().truncatedTo(ChronoUnit.SECONDS), routeId));
        // Both stores got their link by email when the route left
        awaitNotices(list -> list.size() >= 2 && list.stream().allMatch(n -> !"QUEUED".equals(n)));
        String cancelled = stops.get(1);
        String token = tokenOf(cancelled);

        api.postJsonAs(dispatcher, "/api/v1/stops/" + cancelled + "/cancel",
                        json("{'reason':'El cliente cambió el pedido'}"))
                .andExpect(status().isOk());

        // The link the customer already has says the delivery was cancelled, not that it does not exist, and
        // offers nothing that only makes sense while the truck is coming
        publicView(token).andExpect(status().isOk())
                .andExpect(jsonPath("$.customerName").exists())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.routeStatus").value("STARTED"))
                .andExpect(jsonPath("$.eta").doesNotExist())
                .andExpect(jsonPath("$.next").value(false))
                .andExpect(jsonPath("$.vehicle").doesNotExist())
                .andExpect(jsonPath("$.canRequest").value(false))
                .andExpect(jsonPath("$.canRate").value(false));
        // Nor can it be rated
        mockMvc.perform(post("/api/v1/public/track/" + token + "/rating").contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'score':5}")))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void templatesAreValidatedAndCustomersWithoutContactHearNothing() throws Exception {
        api.getAs(dispatcher, "/api/v1/notifications/settings").andExpect(status().isForbidden());
        api.getAs(owner, "/api/v1/notifications/settings").andExpect(status().isOk())
                // Every kind, in Spanish and in English
                .andExpect(jsonPath("$.templates", hasSize(16)))
                .andExpect(jsonPath("$.languages", hasSize(2)))
                .andExpect(jsonPath("$.templates[0].parameters[0]").value("cliente"))
                .andExpect(jsonPath("$.whatsapp").doesNotExist());
        api.putJsonAs(owner, "/api/v1/notifications/settings", json("{'emailEnabled':true,'templates':[{"
                        + "'kind':'ROUTE_STARTED','enabled':true,'whatsappTemplate':'Ruta Iniciada',"
                        + "'whatsappLanguage':'es_MX','emailSubject':'Hola','emailBody':'Hola {cliente}'}]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_NOTIFICATION_TEMPLATE"));
        api.putJsonAs(owner, "/api/v1/notifications/settings", json("{'emailEnabled':true,'templates':[{"
                        + "'kind':'ROUTE_STARTED','enabled':true,'whatsappTemplate':'ruta_iniciada',"
                        + "'whatsappLanguage':'es_MX','emailSubject':'Hola','emailBody':'Hola {nombre}'}]}"))
                .andExpect(status().isUnprocessableEntity());
        api.putJsonAs(owner, "/api/v1/notifications/settings", json("{'emailEnabled':false,'replyTo':"
                        + "'atencion@example.com','templates':[{'kind':'NEXT_STOP','enabled':false,"
                        + "'whatsappTemplate':'siguiente','whatsappLanguage':'es','emailSubject':'Ya casi',"
                        + "'emailBody':'Hola {cliente}, llegamos a las {hora}'}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailEnabled").value(false))
                .andExpect(jsonPath("$.replyTo").value("atencion@example.com"))
                .andExpect(jsonPath("$.templates[?(@.kind=='NEXT_STOP' && @.language=='es')].customized")
                        .value(true))
                .andExpect(jsonPath("$.templates[?(@.kind=='NEXT_STOP' && @.language=='es')].enabled").value(false))
                .andExpect(jsonPath("$.templates[?(@.kind=='NEXT_STOP' && @.language=='en')].customized")
                        .value(false));
        api.putJsonAs(owner, "/api/v1/notifications/settings", json("{'emailEnabled':false,"
                        + "'alertWhatsapp':'123','templates':[]}"))
                .andExpect(status().isUnprocessableEntity());

        // With email off and no WhatsApp number connected, starting the route queues nothing
        publishTodaysPlan();
        String driver = activateDriver();
        String routeId = JsonPath.read(mockMvc.perform(get("/api/v1/driver/routes/today")
                        .header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString(), "$.route.id");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'START_ROUTE','routeId':'%s'}]}",
                UUID.randomUUID(), routeId));
        Thread.sleep(1500);
        api.getAs(dispatcher, "/api/v1/notifications?date=" + today).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void anEnglishStoreHearsInEnglishAndTheDispatcherGetsTheAlertsByEmail() throws Exception {
        api.putJsonAs(owner, "/api/v1/notifications/settings", json("{'emailEnabled':true,"
                        + "'alertEmail':'despacho@example.com','templates':[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertEmail").value("despacho@example.com"));
        String found = api.getAs(dispatcher, "/api/v1/customers?q=T-1").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String customerId = JsonPath.read(found, "$.items[0].id");
        api.putJsonAs(dispatcher, "/api/v1/customers/" + customerId, json("{'code':'T-1','name':'Tienda 1',"
                        + "'phone':'81 1234 5601','email':'tienda1@example.com','language':'fr'}"))
                .andExpect(status().isBadRequest());
        api.putJsonAs(dispatcher, "/api/v1/customers/" + customerId, json("{'code':'T-1','name':'Tienda 1',"
                        + "'phone':'81 1234 5601','email':'tienda1@example.com','language':'en'}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.language").value("en"));

        // The driver checks the truck and leaves with a light out: the office sees it, by email too
        publishTodaysPlan();
        String driver = activateDriver();
        String routeId = JsonPath.read(mockMvc.perform(get("/api/v1/driver/routes/today")
                        .header(HttpHeaders.AUTHORIZATION, driver))
                .andReturn().getResponse().getContentAsString(), "$.route.id");
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'CHECK_VEHICLE','routeId':'%s',"
                        + "'failedChecks':['LIGHTS'],'notes':'Calavera trasera fundida'},"
                        + "{'clientActionId':'%s','kind':'START_ROUTE','routeId':'%s'}]}",
                UUID.randomUUID(), routeId, UUID.randomUUID(), routeId));
        String alerts = awaitJson("/api/v1/alerts?date=" + today,
                body -> JsonPath.<List<?>>read(body, "$").size() >= 1);
        assertThat(JsonPath.<String>read(alerts, "$[0].kind")).isEqualTo("VEHICLE_CHECK");
        assertThat(JsonPath.<String>read(alerts, "$[0].reason")).isEqualTo("LIGHTS");
        assertThat(JsonPath.<String>read(alerts, "$[0].detail")).isEqualTo("Calavera trasera fundida");

        // Without WhatsApp connected: two emails to the stores, one to the dispatcher
        String sent = awaitNotices(list -> list.size() >= 3 && list.stream().allMatch(n -> !"QUEUED".equals(n)));
        assertThat(JsonPath.<List<String>>read(sent, "$[?(@.customerName=='Tienda 1')].subject"))
                .singleElement().asString().containsAnyOf("you are the next delivery", "arrives today");
        assertThat(JsonPath.<List<String>>read(sent, "$[?(@.customerName=='Tienda 0')].subject"))
                .singleElement().asString().containsAnyOf("eres la siguiente entrega", "llega hoy");
        assertThat(JsonPath.<List<String>>read(sent, "$[?(@.kind=='DISPATCH_ALERT')].subject"))
                .containsExactly("Abarrotes La Esperanza: Camión 1 salió con fallas en la revisión: luces");
        assertThat(JsonPath.<List<String>>read(sent, "$[?(@.kind=='DISPATCH_ALERT')].status"))
                .containsExactly("SENT");

        // The same check sent again raises nothing new
        batch(driver, json("{'actions':[{'clientActionId':'%s','kind':'CHECK_VEHICLE','routeId':'%s',"
                + "'failedChecks':['TIRES']}]}", UUID.randomUUID(), routeId));
        api.getAs(dispatcher, "/api/v1/alerts?date=" + today).andExpect(jsonPath("$", hasSize(1)));
    }

    private static final java.util.function.Function<String, String> URI_PATH =
            url -> java.net.URI.create(url).getPath();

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

    private ResultActions publicView(String token) throws Exception {
        return mockMvc.perform(get("/api/v1/public/track/" + token));
    }

    private static org.springframework.test.web.servlet.ResultMatcher header(String name, String value) {
        return org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string(name, value);
    }

    // Notices go out after the driver's action commits, on another thread
    private String awaitNotices(Predicate<List<String>> statusesReady) throws Exception {
        return awaitJson("/api/v1/notifications?date=" + today,
                body -> statusesReady.test(JsonPath.read(body, "$[*].status")));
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

    private String activateDriver() throws Exception {
        String token = JsonPath.read(api.postJsonAs(owner, "/api/v1/drivers/" + driverId + "/devices/activation",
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

    private static double[] point(String day, int stop) {
        Number latitude = JsonPath.read(day, "$.route.stops[" + stop + "].point.latitude");
        Number longitude = JsonPath.read(day, "$.route.stops[" + stop + "].point.longitude");
        return new double[] {latitude.doubleValue(), longitude.doubleValue()};
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
