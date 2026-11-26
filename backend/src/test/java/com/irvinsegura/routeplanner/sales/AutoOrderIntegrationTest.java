package com.irvinsegura.routeplanner.sales;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.orders.OrderIntake;
import com.irvinsegura.routeplanner.orders.OrderIntake.OrderCapture;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Auto-orders from the office to the store: the stores the forecast expects on the next delivery day get their
 * suggested order by email with their own link; from it the store confirms, changes or skips it, and sees its
 * deliveries. Stores without contact or that already ordered get nothing.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AutoOrderIntegrationTest {

    private static final Pattern STORE_LINK = Pattern.compile("/t/([A-Za-z0-9_-]{20,100})");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderIntake intake;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcClient jdbc;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;
    private LocalDate today;
    private LocalDate delivery;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Purificadora del Valle");
        dispatcher = api.newMember(owner, "DISPATCHER");
        today = LocalDate.now(ZoneId.of("America/Mexico_City"));
        LocalDate next = today.plusDays(1);
        delivery = next.getDayOfWeek() == DayOfWeek.SUNDAY ? next.plusDays(1) : next;

        // T-0 can be reached, T-1 has no phone or email, T-2 already ordered for the delivery day
        for (int i = 0; i < 3; i++) {
            String contact = i == 1 ? "" : ",'phone':'81 5555 00%02d','email':'tienda%d@example.com'".formatted(i, i);
            String customer = api.postJsonAs(dispatcher, "/api/v1/customers", json(
                            "{'customer':{'code':'T-%d','name':'Tienda %d'%s},'location':{'addressLine':"
                                    + "'Av. Juárez %d','city':'Monterrey','latitude':25.68,'longitude':-100.31}}",
                            i, i, contact, 100 + i))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            UUID customerId = UUID.fromString(JsonPath.read(customer, "$.id"));
            UUID locationId = UUID.fromString(JsonPath.read(customer, "$.locations[0].id"));
            // Eight weeks of ordering on the delivery day's weekday: the forecast expects them that day
            for (int week = 1; week <= 8; week++) {
                capture("H-%d-%d".formatted(i, week), customerId, locationId, delivery.minusWeeks(week));
            }
            if (i == 2) {
                capture("YA-2", customerId, locationId, delivery);
            }
        }
    }

    @Test
    void theStoreConfirmsChangesAndSkipsItsSuggestedOrder() throws Exception {
        // Off until an administrator turns it on and says when
        api.getAs(dispatcher, "/api/v1/sales/auto-orders/settings")
                .andExpect(jsonPath("$.enabled").value(false));
        String settings = "{\"enabled\":true,\"sendAt\":\"00:00\",\"respondBy\":\"23:59\",\"minConfidence\":\"LOW\"}";
        api.putJsonAs(dispatcher, "/api/v1/sales/auto-orders/settings", settings)
                .andExpect(status().isForbidden());
        api.putJsonAs(owner, "/api/v1/sales/auto-orders/settings",
                        "{\"enabled\":true,\"sendAt\":\"20:00\",\"respondBy\":\"18:00\",\"minConfidence\":\"LOW\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_AUTO_ORDER_SETTINGS"));
        api.putJsonAs(owner, "/api/v1/sales/auto-orders/settings", settings).andExpect(status().isOk());

        // Only the store that can be reached and has not ordered gets one, once
        api.postJsonAs(dispatcher, "/api/v1/sales/auto-orders:send", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(1));
        api.postJsonAs(dispatcher, "/api/v1/sales/auto-orders:send", "{}")
                .andExpect(jsonPath("$.sent").value(0));
        String day = api.getAs(dispatcher, "/api/v1/sales/auto-orders")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryDate").value(delivery.toString()))
                .andExpect(jsonPath("$.offers", hasSize(1)))
                .andExpect(jsonPath("$.offers[0].customerName").value("Tienda 0"))
                .andExpect(jsonPath("$.offers[0].status").value("OFFERED"))
                .andExpect(jsonPath("$.offers[0].suggested[0]").value(20000))
                .andExpect(jsonPath("$.waiting").value(1))
                .andReturn().getResponse().getContentAsString();
        String offerId = JsonPath.read(day, "$.offers[0].id");
        String locationId = JsonPath.read(day, "$.offers[0].locationId");

        // The email says what and until when, with the store's own link
        String notices = api.getAs(dispatcher, "/api/v1/notifications?date=" + today)
                .andReturn().getResponse().getContentAsString();
        List<String> bodies = JsonPath.read(notices, "$[?(@.kind=='SUGGESTED_ORDER')].body");
        assertThat(bodies).hasSize(1);
        assertThat(bodies.getFirst()).contains("20 kg · 3 cajas").contains("23:59");
        Matcher link = STORE_LINK.matcher(bodies.getFirst());
        assertThat(link.find()).isTrue();
        String token = link.group(1);

        store(token).andExpect(status().isOk())
                .andExpect(jsonPath("$.customerName").value("Tienda 0"))
                .andExpect(jsonPath("$.organizationName").value("Purificadora del Valle"))
                .andExpect(jsonPath("$.offer.id").value(offerId))
                .andExpect(jsonPath("$.offer.status").value("OFFERED"))
                .andExpect(jsonPath("$.offer.open").value(true))
                .andExpect(jsonPath("$.deliveries", hasSize(0)));

        // Confirmed with other quantities, then changed: the same order
        String confirmed = answer(token, offerId, "confirm", "{\"quantities\":[25000,3]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.ordered[0]").value(25000))
                .andExpect(jsonPath("$.orderRef", startsWith("AP-")))
                .andReturn().getResponse().getContentAsString();
        String ref = JsonPath.read(confirmed, "$.orderRef");
        answer(token, offerId, "confirm", "{\"quantities\":[30000,4]}")
                .andExpect(jsonPath("$.orderRef").value(ref))
                .andExpect(jsonPath("$.ordered[1]").value(4));
        answer(token, offerId, "confirm", "{\"quantities\":[0,0]}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_AUTO_ORDER"));
        api.getAs(dispatcher, "/api/v1/orders?date=" + delivery)
                .andExpect(jsonPath("$.items[?(@.externalRef=='" + ref + "')].status").value("PENDING"));

        // "Not this time" cancels it; confirming after all is a new order
        answer(token, offerId, "decline", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.orderRef").doesNotExist());
        api.getAs(dispatcher, "/api/v1/orders?date=" + delivery + "&status=CANCELLED")
                .andExpect(jsonPath("$.items[?(@.externalRef=='" + ref + "')]", hasSize(1)));
        answer(token, offerId, "confirm", "{\"quantities\":[20000,3]}")
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.orderRef", startsWith("AP-")))
                .andExpect(jsonPath("$.orderRef").value(org.hamcrest.Matchers.not(ref)));
        api.getAs(dispatcher, "/api/v1/sales/auto-orders")
                .andExpect(jsonPath("$.confirmed").value(1));

        // The office can share the same link by hand; a made-up link or another store's offer finds nothing
        api.postJsonAs(dispatcher, "/api/v1/notifications/store-links/" + locationId, "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url", endsWith("/t/" + token)));
        store("x".repeat(40)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORE_LINK_NOT_FOUND"));
        answer(token, UUID.randomUUID().toString(), "decline", "{}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AUTO_ORDER_NOT_FOUND"));

        // Another company sees none of it
        Operator other = api.newOperator("Otra Distribuidora");
        api.getAs(other, "/api/v1/sales/auto-orders").andExpect(jsonPath("$.offers", hasSize(0)));
        api.postJsonAs(other, "/api/v1/notifications/store-links/" + locationId, "{}")
                .andExpect(status().isNotFound());
    }

    // Orders are captured for today or later, so past ones are moved to their day afterwards
    private void capture(String ref, UUID customerId, UUID locationId, LocalDate date) {
        TenantContext.runAs(owner.organizationId(), () -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> {
                    intake.capture(new OrderCapture(ref, customerId, locationId, today, List.of(20000L, 3L), null,
                            null));
                    jdbc.sql("UPDATE orders SET service_date = :date WHERE external_ref = :ref")
                            .param("date", date)
                            .param("ref", ref)
                            .update();
                }));
    }

    private ResultActions store(String token) throws Exception {
        return mockMvc.perform(get("/api/v1/public/store/" + token));
    }

    private ResultActions answer(String token, String offerId, String action, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/public/store/" + token + "/auto-orders/" + offerId + "/" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
