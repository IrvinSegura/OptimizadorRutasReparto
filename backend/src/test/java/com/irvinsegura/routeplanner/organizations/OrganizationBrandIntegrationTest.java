package com.irvinsegura.routeplanner.organizations;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The color and logo customers see on their tracking page, and who may change them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OrganizationBrandIntegrationTest {

    // The PNG signature and a few bytes: enough for the type check, which reads the first bytes
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D};

    @Autowired
    private MockMvc mockMvc;

    private ApiClient api;
    private Operator owner;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Lácteos del Valle");
    }

    @Test
    void aNewOrganizationHasNoBrandYet() throws Exception {
        api.getAs(owner, "/api/v1/organization/brand").andExpect(status().isOk())
                .andExpect(jsonPath("$.color").doesNotExist())
                .andExpect(jsonPath("$.logoUrl").doesNotExist());
    }

    @Test
    void theColorIsSavedInLowerCaseAndCanBeCleared() throws Exception {
        api.putJsonAs(owner, "/api/v1/organization/brand/color", json("{'color':'0F7A3D'}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.color").value("#0f7a3d"));
        api.getAs(owner, "/api/v1/organization/brand").andExpect(jsonPath("$.color").value("#0f7a3d"));

        api.putJsonAs(owner, "/api/v1/organization/brand/color", json("{'color':''}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.color").doesNotExist());
    }

    @Test
    void aColorThatIsNotHexIsRejected() throws Exception {
        api.putJsonAs(owner, "/api/v1/organization/brand/color", json("{'color':'red'}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_SETTINGS"));
    }

    @Test
    void aLogoGetsANewLinkOnEveryUploadAndCanBeRemoved() throws Exception {
        String first = JsonPath.read(uploadLogo(owner, PNG, "image/png").andExpect(status().isOk())
                .andExpect(jsonPath("$.logoUrl", endsWith(".png")))
                .andReturn().getResponse().getContentAsString(), "$.logoUrl");

        uploadLogo(owner, PNG, "image/png").andExpect(status().isOk())
                .andExpect(jsonPath("$.logoUrl", not(first)));

        api.deleteAs(owner, "/api/v1/organization/brand/logo").andExpect(status().isOk())
                .andExpect(jsonPath("$.logoUrl").doesNotExist());
    }

    @Test
    void onlyPngJpegOrWebpUpTo1MbAreAccepted() throws Exception {
        byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>"
                .getBytes(StandardCharsets.UTF_8);
        uploadLogo(owner, svg, "image/svg+xml").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail", containsString("PNG, JPEG or WebP")));

        // Claims to be a JPEG but its bytes say PNG
        uploadLogo(owner, PNG, "image/jpeg").andExpect(status().isUnprocessableContent());

        byte[] huge = Arrays.copyOf(PNG, 1024 * 1024 + 1);
        uploadLogo(owner, huge, "image/png").andExpect(status().isUnprocessableContent());
    }

    @Test
    void dispatchersSeeTheBrandButCannotChangeIt() throws Exception {
        Operator dispatcher = api.newMember(owner, "DISPATCHER");

        api.getAs(dispatcher, "/api/v1/organization/brand").andExpect(status().isOk());
        api.putJsonAs(dispatcher, "/api/v1/organization/brand/color", json("{'color':'#0f7a3d'}"))
                .andExpect(status().isForbidden());
        uploadLogo(dispatcher, PNG, "image/png").andExpect(status().isForbidden());
        api.deleteAs(dispatcher, "/api/v1/organization/brand/logo").andExpect(status().isForbidden());
    }

    private ResultActions uploadLogo(Operator operator, byte[] content, String contentType) throws Exception {
        return mockMvc.perform(put("/api/v1/organization/brand/logo")
                .header(HttpHeaders.AUTHORIZATION, operator.bearer())
                .contentType(contentType)
                .content(content));
    }
}
