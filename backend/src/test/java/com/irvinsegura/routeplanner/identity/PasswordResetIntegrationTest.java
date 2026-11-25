package com.irvinsegura.routeplanner.identity;

import static com.irvinsegura.routeplanner.support.ApiClient.CSRF_HEADER;
import static com.irvinsegura.routeplanner.support.ApiClient.PASSWORD;
import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static com.irvinsegura.routeplanner.support.ApiClient.uniqueEmail;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.support.ApiClient;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class PasswordResetIntegrationTest {

    private static final String NEW_PASSWORD = "another long passphrase here";

    @Autowired
    private MockMvc mockMvc;

    // Stands in for the email: the test reads the link the account owner would get
    @MockitoBean
    private PasswordResetMailer mailer;

    private ApiClient api;

    @BeforeEach
    void setUp() {
        api = new ApiClient(mockMvc);
        clearInvocations(mailer);
    }

    @Test
    void theEmailedLinkSetsANewPasswordAndEndsEveryOpenLogin() throws Exception {
        String email = uniqueEmail();
        Cookie session = api.register(email, PASSWORD, "Acme").andExpect(status().isCreated()).andReturn()
                .getResponse().getCookie(ApiClient.REFRESH_COOKIE);

        String token = requestLink(email);

        send("/api/v1/auth/password-reset/preview", json("{\"token\":\"%s\"}", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
        send("/api/v1/auth/password-reset/confirmation",
                json("{\"token\":\"%s\",\"password\":\"%s\"}", token, NEW_PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));

        api.login(email, PASSWORD).andExpect(status().isUnauthorized());
        api.login(email, NEW_PASSWORD).andExpect(status().isOk());
        // Whoever had the old password and a session open is out
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(session).header(CSRF_HEADER, "1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aLinkWorksOnlyOnce() throws Exception {
        String email = uniqueEmail();
        api.register(email, PASSWORD, "Acme").andExpect(status().isCreated());
        String token = requestLink(email);
        String confirmation = json("{\"token\":\"%s\",\"password\":\"%s\"}", token, NEW_PASSWORD);
        send("/api/v1/auth/password-reset/confirmation", confirmation).andExpect(status().isOk());

        send("/api/v1/auth/password-reset/confirmation", confirmation)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_LINK"));
        send("/api/v1/auth/password-reset/preview", json("{\"token\":\"%s\"}", token))
                .andExpect(status().isNotFound());
    }

    @Test
    void aWeakNewPasswordIsRejectedAndTheLinkStillWorks() throws Exception {
        String email = uniqueEmail();
        api.register(email, PASSWORD, "Acme").andExpect(status().isCreated());
        String token = requestLink(email);

        send("/api/v1/auth/password-reset/confirmation", json("{\"token\":\"%s\",\"password\":\"short\"}", token))
                .andExpect(status().is4xxClientError());
        send("/api/v1/auth/password-reset/preview", json("{\"token\":\"%s\"}", token)).andExpect(status().isOk());
    }

    @Test
    void anUnknownEmailGetsTheSameAnswerAndNoEmail() throws Exception {
        send("/api/v1/auth/password-reset", json("{\"email\":\"%s\"}", uniqueEmail()))
                .andExpect(status().isAccepted());

        verify(mailer, never()).sendResetLink(anyString(), any(), anyString(), any());
    }

    @Test
    void anInventedTokenDoesNothing() throws Exception {
        send("/api/v1/auth/password-reset/confirmation",
                json("{\"token\":\"%s\",\"password\":\"%s\"}", "x".repeat(43), NEW_PASSWORD))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_LINK"));
    }

    private String requestLink(String email) throws Exception {
        send("/api/v1/auth/password-reset", json("{\"email\":\"%s\"}", email)).andExpect(status().isAccepted());
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendResetLink(eq(email), any(), link.capture(), any(Duration.class));
        assertThat(link.getValue()).contains("/restablecer#");
        return link.getValue().substring(link.getValue().indexOf('#') + 1);
    }

    private ResultActions send(String path, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
