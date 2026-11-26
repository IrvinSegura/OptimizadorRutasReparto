package com.irvinsegura.routeplanner.integrations;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.integrations.application.WebhookDeliveryService;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.irvinsegura.routeplanner.support.WebhookReceiver;
import com.irvinsegura.routeplanner.support.WebhookReceiver.Received;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
 * A point of sale captures orders with an API key and hears about deliveries through a webhook it can trust.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class IntegrationsIntegrationTest {

    private static final String KEYS = "/api/v1/integrations/api-keys";
    private static final String HOOKS = "/api/v1/integrations/webhooks";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WebhookDeliveryService delivery;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;
    private WebhookReceiver receiver;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Distribuidora Integrada");
        dispatcher = api.newMember(owner, "DISPATCHER");
        receiver = new WebhookReceiver();
        api.postJsonAs(dispatcher, "/api/v1/customers", json("{'customer':{'code':'POS-1','name':'Tienda POS'},"
                        + "'location':{'addressLine':'Av. Constitución 1','city':'Monterrey','latitude':25.67,"
                        + "'longitude':-100.31}}"))
                .andExpect(status().isCreated());
    }

    @AfterEach
    void tearDown() {
        receiver.close();
    }

    @Test
    void aKeyReachesOnlyWhatItsScopesAllowAndStopsWorkingWhenRevoked() throws Exception {
        // Only owners and admins make keys; the whole key is in the answer that makes it and nowhere else
        api.postJsonAs(dispatcher, KEYS, json("{'name':'POS','scopes':['orders:write']}"))
                .andExpect(status().isForbidden());
        api.postJsonAs(owner, KEYS, json("{'name':'POS','scopes':['orders:delete']}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_SCOPE"));
        String created = api.postJsonAs(owner, KEYS, json("{'name':'Punto de venta',"
                        + "'scopes':['orders:write','orders:read']}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.apiKey.scopes", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(created, "$.key");
        String keyId = JsonPath.read(created, "$.apiKey.id");
        assertThat(key).startsWith("rpk_");
        String listed = api.getAs(owner, KEYS).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].prefix").value(key.substring(0, 10)))
                .andExpect(jsonPath("$[0].lastUsedAt").value(nullValue()))
                .andReturn().getResponse().getContentAsString();
        assertThat(listed).doesNotContain(key);

        // With it, another system captures an order and reads it back, in the key's organization
        String order = withKey(key, post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'externalRef':'VENTA-77','customerCode':'POS-1','serviceDate':'%s',"
                                + "'demand':[1000,2]}", LocalDate.now().plusDays(1))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String orderId = JsonPath.read(order, "$.id");
        withKey(key, get("/api/v1/orders/" + orderId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalRef").value("VENTA-77"));
        api.getAs(dispatcher, "/api/v1/orders/" + orderId).andExpect(status().isOk());
        api.getAs(owner, KEYS).andExpect(jsonPath("$[0].lastUsedAt").isNotEmpty());

        // Nothing past its scopes: no routes without routes:read, nothing made for people
        withKey(key, get("/api/v1/routes?date=" + LocalDate.now())).andExpect(status().isForbidden());
        withKey(key, get("/api/v1/customers")).andExpect(status().isForbidden());
        withKey(key, get(KEYS)).andExpect(status().isForbidden());
        withKey(key, get("/api/v1/auth/me")).andExpect(status().isForbidden());

        // Another organization's key sees none of it
        Operator other = api.newOperator("Otra Distribuidora");
        String otherKey = JsonPath.read(api.postJsonAs(other, KEYS, json("{'name':'X','scopes':['orders:read']}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.key");
        withKey(otherKey, get("/api/v1/orders/" + orderId)).andExpect(status().isNotFound());
        api.getAs(other, KEYS).andExpect(jsonPath("$", hasSize(1)));

        // A made-up key, or a key together with a token, is refused
        withKey("rpk_" + "x".repeat(43), get("/api/v1/orders")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/orders").header("X-Api-Key", key)
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer()))
                .andExpect(status().isUnauthorized());

        // Revoked, it stops at once and stays listed
        api.deleteAs(owner, KEYS + "/" + keyId).andExpect(status().isNoContent());
        withKey(key, get("/api/v1/orders/" + orderId)).andExpect(status().isUnauthorized());
        api.getAs(owner, KEYS).andExpect(jsonPath("$[0].revokedAt").isNotEmpty());
        api.deleteAs(owner, KEYS + "/" + UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void thePointOfSaleSendsASaleOnceAndCancelsIt() throws Exception {
        String key = JsonPath.read(api.postJsonAs(owner, KEYS, json("{'name':'Punto de venta',"
                        + "'scopes':['orders:write','orders:read']}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.key");
        String sale = json("{'folio':'A-1042','customerCode':'POS-1','deliveryDate':'%s','total':1250.5,"
                + "'collectOnDelivery':true,'notes':'Dejar con el encargado','items':["
                + "{'sku':'R600','description':'Refresco 600 ml','quantity':12,'unitWeightKg':0.6,'boxes':1},"
                + "{'sku':'A1L','description':'Agua 1 l','quantity':3,'unitWeightKg':1}]}", LocalDate.now().plusDays(1));

        // The sale becomes an order in the organization's units: grams and boxes, the total to collect in cents
        String created = withKey(key, post("/api/v1/orders/pos-sales").contentType(MediaType.APPLICATION_JSON)
                        .content(sale))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.externalRef").value("POS-A-1042"))
                .andExpect(jsonPath("$.demand[0]").value(10200))
                .andExpect(jsonPath("$.demand[1]").value(1))
                .andExpect(jsonPath("$.amountDueCents").value(125050))
                .andExpect(jsonPath("$.notes").value(
                        "Venta POS A-1042: 12 Refresco 600 ml, 3 Agua 1 l. Dejar con el encargado"))
                .andReturn().getResponse().getContentAsString();
        String orderId = JsonPath.read(created, "$.id");

        // Sent again (the POS was unsure it arrived): the same order, nothing new
        withKey(key, post("/api/v1/orders/pos-sales").contentType(MediaType.APPLICATION_JSON).content(sale))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));
        api.getAs(dispatcher, "/api/v1/orders?q=POS-A-1042").andExpect(jsonPath("$.items", hasSize(1)));

        // A sale without items, or for a customer nobody captured, is refused
        withKey(key, post("/api/v1/orders/pos-sales").contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'folio':'A-1043','customerCode':'POS-1','deliveryDate':'%s','items':[]}",
                                LocalDate.now().plusDays(1))))
                .andExpect(status().isBadRequest());
        withKey(key, post("/api/v1/orders/pos-sales").contentType(MediaType.APPLICATION_JSON)
                        .content(sale.replace("POS-1", "NADIE").replace("A-1042", "A-1044")))
                .andExpect(status().is4xxClientError());

        // Cancelled at the POS, cancelled here; cancelling again changes nothing
        withKey(key, post("/api/v1/orders/pos-sales/A-1042/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        withKey(key, post("/api/v1/orders/pos-sales/A-1042/cancel")).andExpect(status().isOk());
        withKey(key, post("/api/v1/orders/pos-sales/NO-EXISTE/cancel")).andExpect(status().isNotFound());

        // A key that only reads cannot send sales
        String reader = JsonPath.read(api.postJsonAs(owner, KEYS, json("{'name':'Lector','scopes':['orders:read']}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.key");
        withKey(reader, post("/api/v1/orders/pos-sales").contentType(MediaType.APPLICATION_JSON).content(sale))
                .andExpect(status().isForbidden());
    }

    @Test
    void webhooksAreSignedRetriedWhileTheyFailAndKeptInAHistory() throws Exception {
        api.postJsonAs(dispatcher, HOOKS, json("{'url':'%s','events':['order.delivered']}", receiver.url("/x")))
                .andExpect(status().isForbidden());
        api.postJsonAs(owner, HOOKS, json("{'url':'ftp://pos.example.com','events':['order.delivered']}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_URL"));
        api.postJsonAs(owner, HOOKS, json("{'url':'%s','events':['ping']}", receiver.url("/x")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_EVENT"));

        String created = api.postJsonAs(owner, HOOKS, json("{'url':'%s','description':'Punto de venta',"
                        + "'events':['order.delivered','order.failed']}", receiver.url("/hooks/rutas")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.webhook.active").value(true))
                .andExpect(jsonPath("$.webhook.events", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        String hookId = JsonPath.read(created, "$.webhook.id");
        String secret = JsonPath.read(created, "$.secret");
        assertThat(secret).startsWith("whsec_");
        assertThat(api.getAs(owner, HOOKS).andReturn().getResponse().getContentAsString()).doesNotContain(secret);

        // A ping goes out at once, signed with the secret over its timestamp and body
        api.postJsonAs(owner, HOOKS + "/" + hookId + "/test", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempts").value(1))
                .andExpect(jsonPath("$.responseStatus").value(200));
        Received ping = receiver.await(post -> post.path().equals("/hooks/rutas"), Duration.ofSeconds(5));
        assertThat(ping.header("X-Webhook-Event")).isEqualTo("ping");
        ping.assertSignedWith(secret);
        assertThat((String) JsonPath.read(ping.body(), "$.type")).isEqualTo("ping");
        assertThat((String) JsonPath.read(ping.body(), "$.id")).isEqualTo(ping.header("X-Webhook-Id"));

        // The endpoint is down: the delivery waits a minute, then a manual retry goes through
        receiver.answerWith(503);
        String failed = api.postJsonAs(owner, HOOKS + "/" + hookId + "/test", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.responseStatus").value(503))
                .andExpect(jsonPath("$.lastError").value("Answered 503"))
                .andReturn().getResponse().getContentAsString();
        Instant next = Instant.parse(JsonPath.read(failed, "$.nextAttemptAt"));
        assertThat(next).isBetween(Instant.now().plusSeconds(30), Instant.now().plusSeconds(90));
        // Not due yet: the job's round leaves it alone
        TenantContext.runAs(owner.organizationId(), () -> assertThat(delivery.deliverDue()).isZero());
        receiver.answerWith(200);
        String deliveryId = JsonPath.read(failed, "$.id");
        api.postJsonAs(owner, HOOKS + "/deliveries/" + deliveryId + "/retry", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempts").value(2));

        api.getAs(owner, HOOKS + "/" + hookId + "/deliveries").andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].eventType").value("ping"));
        api.getAs(owner, HOOKS).andExpect(jsonPath("$[0].latestDelivery.status").value("SUCCEEDED"));

        // A rotated secret signs from then on
        String rotated = JsonPath.read(api.postJsonAs(owner, HOOKS + "/" + hookId + "/secret", "{}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.secret");
        int before = receiver.received().size();
        api.postJsonAs(owner, HOOKS + "/" + hookId + "/test", "{}").andExpect(jsonPath("$.status").value("SUCCEEDED"));
        receiver.received().get(before).assertSignedWith(rotated);

        // Switched off, it keeps its settings; another organization cannot see or touch it
        api.putJsonAs(owner, HOOKS + "/" + hookId, json("{'url':'%s','events':['order.failed'],'active':false}",
                        receiver.url("/hooks/rutas")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.events[0]").value("order.failed"));
        Operator other = api.newOperator("Otra Distribuidora");
        api.getAs(other, HOOKS).andExpect(jsonPath("$", hasSize(0)));
        api.getAs(other, HOOKS + "/" + hookId + "/deliveries").andExpect(status().isNotFound());
        api.postJsonAs(other, HOOKS + "/deliveries/" + deliveryId + "/retry", "{}")
                .andExpect(status().isNotFound());

        api.deleteAs(owner, HOOKS + "/" + hookId).andExpect(status().isNoContent());
        api.getAs(owner, HOOKS).andExpect(jsonPath("$", hasSize(0)));
    }

    private ResultActions withKey(String key,
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("X-Api-Key", key));
    }
}
