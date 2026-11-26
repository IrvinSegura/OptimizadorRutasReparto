package com.irvinsegura.routeplanner.orders;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.orders.domain.model.OrderStateException;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.ZoneId;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * Orders from capture to planned: by hand, from a spreadsheet, cancelled, rescheduled and marked by planning.
 * The customers they are for are tested in {@code CustomerIntegrationTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OrderIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderQueries orderQueries;

    @Autowired
    private OrderPlanning orderPlanning;

    private ApiClient api;
    private Operator dispatcher;
    private LocalDate tomorrow;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        Operator owner = api.newOperator("Distribuidora Norte");
        dispatcher = api.newMember(owner, "DISPATCHER");
        tomorrow = LocalDate.now(ZoneId.of("America/Mexico_City")).plusDays(1);
        createCustomer("T-001", "Abarrotes Lupita", 25.6866, -100.3161);
        createCustomer("T-002", "Miscelánea El Sol", 25.7210, -100.2950);
    }

    @Test
    void anOrderIsCapturedEditedAndCancelled() throws Exception {
        String id = id(api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'externalRef':'PED-1','customerCode':'T-001','serviceDate':'%s','demand':[25000,12],"
                                + "'windowOpens':'09:00','windowCloses':'12:00','amountDueCents':185050}", tomorrow))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerName").value("Abarrotes Lupita"))
                .andExpect(jsonPath("$.kind").value("DELIVERY"))
                .andExpect(jsonPath("$.pickup", contains(0, 0)))
                .andExpect(jsonPath("$.currency").value("MXN"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.version").value(0)));

        api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'externalRef':'PED-1','customerCode':'T-002','serviceDate':'%s'}", tomorrow))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_ORDER_REF"));

        String edit = json("{'customerCode':'T-001','serviceDate':'%s','demand':[30000,14],'priority':'HIGH',"
                + "'version':0}", tomorrow);
        api.putJsonAs(dispatcher, "/api/v1/orders/" + id, edit).andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.version").value(1));
        // The same edit again was made on version 0, which is no longer current
        api.putJsonAs(dispatcher, "/api/v1/orders/" + id, edit).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_CHANGED"));

        api.postJsonAs(dispatcher, "/api/v1/orders/" + id + "/cancel", json("{'reason':'La tienda cerró'}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        api.postJsonAs(dispatcher, "/api/v1/orders/" + id + "/reschedule",
                        json("{'serviceDate':'%s'}", tomorrow.plusDays(1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_STATE"));
    }

    @Test
    void ordersAreRejectedForPastDaysOrUnknownCustomers() throws Exception {
        api.postJsonAs(dispatcher, "/api/v1/orders", json("{'customerCode':'T-001','serviceDate':'%s'}",
                        tomorrow.minusDays(3)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_ORDER"));
        api.postJsonAs(dispatcher, "/api/v1/orders", json("{'customerCode':'NO-EXISTE','serviceDate':'%s'}",
                        tomorrow))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_CUSTOMER_LOCATION"));
    }

    @Test
    void aSpreadsheetIsImportedAllOrNothingAndCanBeImportedAgain() throws Exception {
        String withError = """
                referencia,cliente,peso_kg,cajas,recoleccion_cajas,ventana,cobro
                A-1,T-001,25.5,12,,08:00-11:00,"$1,250.50"
                A-2,T-999,10,4,,,
                """;
        api.uploadAs(dispatcher, "/api/v1/orders/import?serviceDate=" + tomorrow, "pedidos.csv", withError)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(false))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].line").value(3))
                .andExpect(jsonPath("$.errors[0].column").value("cliente"));
        api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow).andExpect(jsonPath("$.total").value(0));

        String valid = """
                referencia,cliente,peso_kg,cajas,recoleccion_cajas,ventana,cobro
                A-1,T-001,25.5,12,,08:00-11:00,"$1,250.50"
                A-2,T-002,10,4,6,,
                """;
        api.uploadAs(dispatcher, "/api/v1/orders/import?serviceDate=" + tomorrow, "pedidos.csv", valid)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(true))
                .andExpect(jsonPath("$.created").value(2));
        api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[?(@.externalRef == 'A-1')].demand[0]").value(25_500))
                .andExpect(jsonPath("$.items[?(@.externalRef == 'A-1')].amountDueCents").value(125_050))
                .andExpect(jsonPath("$.items[?(@.externalRef == 'A-2')].kind").value("DELIVERY_AND_RETURN"));

        // The same references update the pending orders instead of duplicating them
        api.uploadAs(dispatcher, "/api/v1/orders/import?serviceDate=" + tomorrow, "pedidos.csv", valid)
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.updated").value(2));
        api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow).andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void planningReadsTheDaysOrdersAndMarksThemPlanned() throws Exception {
        String id = id(api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'customerCode':'T-002','serviceDate':'%s','demand':[5000,2]}", tomorrow))
                .andExpect(status().isCreated()));
        UUID orderId = UUID.fromString(id);
        UUID organizationId = dispatcher.organizationId();

        List<PlannableOrder> plannable = TenantContext.callAs(organizationId,
                () -> orderQueries.plannableOn(tomorrow));
        assertThat(plannable).singleElement().satisfies(order -> {
            assertThat(order.orderId()).isEqualTo(orderId);
            assertThat(order.demand()).containsExactly(5000L, 2L);
            assertThat(order.planned()).isFalse();
        });

        // An order moved to another day is not planned on this day's plan
        assertThatThrownBy(() -> TenantContext.runAs(organizationId,
                () -> orderPlanning.markPlanned(tomorrow.plusDays(1), List.of(orderId))))
                .isInstanceOf(OrderStateException.class);
        TenantContext.runAs(organizationId, () -> orderPlanning.markPlanned(tomorrow, List.of(orderId)));
        api.getAs(dispatcher, "/api/v1/orders/" + id).andExpect(jsonPath("$.status").value("PLANNED"));
        // A planned order is on a truck's route: it no longer changes by hand
        api.putJsonAs(dispatcher, "/api/v1/orders/" + id, json("{'customerCode':'T-002','serviceDate':'%s'}",
                        tomorrow))
                .andExpect(status().isConflict());

        TenantContext.runAs(organizationId, () -> orderPlanning.markUnplanned(List.of(orderId)));
        api.getAs(dispatcher, "/api/v1/orders/" + id).andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void anotherOrganizationDoesNotSeeTheOrders() throws Exception {
        String id = id(api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'customerCode':'T-001','serviceDate':'%s'}", tomorrow))
                .andExpect(status().isCreated()));
        Operator other = api.newOperator("Abarrotes del Sur");

        api.getAs(other, "/api/v1/orders/" + id).andExpect(status().isNotFound());
        api.postJsonAs(other, "/api/v1/orders/" + id + "/cancel", "{}").andExpect(status().isNotFound());
        api.getAs(other, "/api/v1/orders").andExpect(jsonPath("$.total").value(0));
    }

    private void createCustomer(String code, String name, double latitude, double longitude) throws Exception {
        api.postJsonAs(dispatcher, "/api/v1/customers", json(
                        "{'customer':{'code':'%s','name':'%s'},'location':{'addressLine':'Av. Juárez 100',"
                                + "'city':'Monterrey','latitude':%s,'longitude':%s}}", code, name, latitude,
                        longitude))
                .andExpect(status().isCreated());
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
