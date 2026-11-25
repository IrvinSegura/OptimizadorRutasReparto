package com.irvinsegura.routeplanner.customers;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Customers as the dispatcher keeps them: found while typing, archived and restored.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CustomerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private ApiClient api;
    private Operator dispatcher;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        Operator owner = api.newOperator("Distribuidora Norte");
        dispatcher = api.newMember(owner, "DISPATCHER");
        createCustomer("T-001", "Abarrotes Lupita", 25.6866, -100.3161);
        createCustomer("T-002", "Miscelánea El Sol", 25.7210, -100.2950);
    }

    @Test
    void anArchivedCustomerComesBackUnlessItsCodeWasReused() throws Exception {
        String found = api.getAs(dispatcher, "/api/v1/customers?q=T-001").andReturn().getResponse()
                .getContentAsString();
        String customerId = JsonPath.read(found, "$.items[0].id");
        api.deleteAs(dispatcher, "/api/v1/customers/" + customerId).andExpect(status().isNoContent());
        api.getAs(dispatcher, "/api/v1/customers/archived").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("T-001"))
                .andExpect(jsonPath("$[0].codeTaken").value(false));

        // Another customer took the code meanwhile: the archived one stays archived
        createCustomer("T-001", "Abarrotes Nuevos", 25.70, -100.30);
        api.postJsonAs(dispatcher, "/api/v1/customers/" + customerId + "/restore", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_CUSTOMER_CODE"));
        String newer = JsonPath.read(api.getAs(dispatcher, "/api/v1/customers?q=Nuevos").andReturn().getResponse()
                .getContentAsString(), "$.items[0].id");
        api.deleteAs(dispatcher, "/api/v1/customers/" + newer).andExpect(status().isNoContent());
        api.postJsonAs(dispatcher, "/api/v1/customers/" + customerId + "/restore", "{}")
                .andExpect(status().isNoContent());
        api.getAs(dispatcher, "/api/v1/customers/" + customerId).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Abarrotes Lupita"))
                .andExpect(jsonPath("$.locations", hasSize(1)));
    }

    // What the order form's customer field asks while the person types
    @Test
    void theCustomerIsFoundByPartOfItsCodeOrNameIgnoringAccents() throws Exception {
        api.getAs(dispatcher, "/api/v1/customers?q=miscelanea el")
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].code").value("T-002"));
        api.getAs(dispatcher, "/api/v1/customers?q=sol misc")
                .andExpect(jsonPath("$.items[0].code").value("T-002"));
        api.getAs(dispatcher, "/api/v1/customers?q=t-001")
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Abarrotes Lupita"));
        api.getAs(dispatcher, "/api/v1/customers?q=T-")
                .andExpect(jsonPath("$.total").value(2));
        api.getAs(dispatcher, "/api/v1/customers?q=100%")
                .andExpect(jsonPath("$.total").value(0));
    }

    private void createCustomer(String code, String name, double latitude, double longitude) throws Exception {
        api.postJsonAs(dispatcher, "/api/v1/customers", json(
                        "{'customer':{'code':'%s','name':'%s'},'location':{'addressLine':'Av. Juárez 100',"
                                + "'city':'Monterrey','latitude':%s,'longitude':%s}}", code, name, latitude,
                        longitude))
                .andExpect(status().isCreated());
    }
}
