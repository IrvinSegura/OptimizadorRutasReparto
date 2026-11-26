package com.irvinsegura.routeplanner.organizations;

import static com.irvinsegura.routeplanner.support.ApiClient.PASSWORD;
import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static com.irvinsegura.routeplanner.support.ApiClient.settings;
import static com.irvinsegura.routeplanner.support.ApiClient.uniqueEmail;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * How an organization operates: the defaults it starts with and who may change them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OrganizationSettingsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private ApiClient api;
    private Operator owner;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Distribuidora Norte");
    }

    @Test
    void aNewOrganizationStartsWithSensibleDefaultsForMexico() throws Exception {
        api.getAs(owner, "/api/v1/organization").andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Distribuidora Norte"))
                .andExpect(jsonPath("$.timeZone").value("America/Mexico_City"))
                .andExpect(jsonPath("$.currency").value("MXN"))
                .andExpect(jsonPath("$.locale").value("es-MX"))
                .andExpect(jsonPath("$.capacityDimensions", contains("WEIGHT", "BOXES")))
                .andExpect(jsonPath("$.geofenceRadiusMeters").value(300))
                .andExpect(jsonPath("$.requirePhoto").value(true))
                .andExpect(jsonPath("$.locationRetentionDays").value(90));
    }

    @Test
    void theTimeZoneCanBeChosenWhenRegistering() throws Exception {
        String body = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'email':'%s','password':'%s','displayName':'Ana','organizationName':'Tijuana',"
                                + "'timeZone':'America/Tijuana','acceptTerms':true}", uniqueEmail(), PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/organization")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + JsonPath.read(body, "$.accessToken")))
                .andExpect(jsonPath("$.timeZone").value("America/Tijuana"));
    }

    @Test
    void ownersAndAdminsChangeTheSettings() throws Exception {
        api.putJsonAs(owner, "/api/v1/organization/settings", settings("America/Monterrey", 250))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeZone").value("America/Monterrey"))
                .andExpect(jsonPath("$.capacityDimensions", contains("WEIGHT", "VOLUME")))
                .andExpect(jsonPath("$.costPerKmCents").value(900))
                .andExpect(jsonPath("$.requireSignature").value(true));
        api.getAs(owner, "/api/v1/organization").andExpect(jsonPath("$.geofenceRadiusMeters").value(250));

        Operator admin = api.newMember(owner, "ADMIN");
        api.putJsonAs(admin, "/api/v1/organization/settings", settings("America/Hermosillo", 400))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeZone").value("America/Hermosillo"));
    }

    @Test
    void dispatchersAndViewersReadTheSettingsButCannotChangeThem() throws Exception {
        for (String role : new String[] {"DISPATCHER", "VIEWER"}) {
            Operator member = api.newMember(owner, role);

            api.getAs(member, "/api/v1/organization").andExpect(status().isOk());
            api.putJsonAs(member, "/api/v1/organization/settings", settings("America/Monterrey", 250))
                    .andExpect(status().isForbidden());
        }
        api.getAs(owner, "/api/v1/organization").andExpect(jsonPath("$.timeZone").value("America/Mexico_City"));
    }

    @Test
    void invalidSettingsAreRejectedWithAReason() throws Exception {
        api.putJsonAs(owner, "/api/v1/organization/settings", settings("Mars/Olympus_Mons", 250))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_SETTINGS"));
        api.putJsonAs(owner, "/api/v1/organization/settings", settings("America/Monterrey", 10))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_SETTINGS"));
        api.putJsonAs(owner, "/api/v1/organization/settings",
                        settings("America/Monterrey", 250).replace("\"MXN\"", "\"XYZ\""))
                .andExpect(status().isUnprocessableContent());
    }
}
