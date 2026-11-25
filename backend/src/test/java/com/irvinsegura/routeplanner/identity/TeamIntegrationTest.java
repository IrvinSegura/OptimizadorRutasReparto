package com.irvinsegura.routeplanner.identity;

import static com.irvinsegura.routeplanner.support.ApiClient.CSRF_HEADER;
import static com.irvinsegura.routeplanner.support.ApiClient.PASSWORD;
import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static com.irvinsegura.routeplanner.support.ApiClient.uniqueEmail;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * Bringing people into an organization through invitation links, and what each role may do to the team.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class TeamIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private ApiClient api;
    private Operator owner;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Acme");
    }

    @Test
    void someoneWithoutAnAccountJoinsThroughTheLinkOnce() throws Exception {
        String email = uniqueEmail();
        String token = api.invite(owner, email, "DISPATCHER");

        preview(token).andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationName").value("Acme"))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("DISPATCHER"))
                .andExpect(jsonPath("$.accountExists").value(false));

        api.acceptInvitation(token, "Laura", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(owner.organizationId().toString()))
                .andExpect(jsonPath("$.role").value("DISPATCHER"));

        api.getAs(owner, "/api/v1/organization/members").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].role", containsInAnyOrder("OWNER", "DISPATCHER")));
        api.acceptInvitation(token, "Laura", PASSWORD).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVALID_INVITATION"));
        api.getAs(owner, "/api/v1/organization/invitations").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void anExistingAccountProvesItsPasswordAndCanSwitchBetweenOrganizations() throws Exception {
        Operator other = api.newOperator("Other shop");
        String token = api.invite(owner, other.email(), "ADMIN");
        preview(token).andExpect(jsonPath("$.accountExists").value(true));

        api.acceptInvitation(token, "", "not the password at all").andExpect(status().isUnauthorized());
        String body = api.acceptInvitation(token, "", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(owner.organizationId().toString()))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andReturn().getResponse().getContentAsString();
        String accessToken = JsonPath.read(body, "$.accessToken");
        Operator asAdmin = new Operator(other.email(), accessToken, owner.organizationId(), other.refreshCookie());

        api.getAs(asAdmin, "/api/v1/me/organizations").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].organizationName", containsInAnyOrder("Acme", "Other shop")));
        switchTo(asAdmin, other.organizationId().toString()).andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(other.organizationId().toString()))
                .andExpect(jsonPath("$.role").value("OWNER"));
        switchTo(asAdmin, api.newOperator("Stranger").organizationId().toString())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORGANIZATION_ACCESS_DENIED"));
    }

    @Test
    void eachRoleOnlyManagesTheMembersBelowIt() throws Exception {
        Operator admin = api.newMember(owner, "ADMIN");
        Operator dispatcher = api.newMember(owner, "DISPATCHER");

        api.postJsonAs(dispatcher, "/api/v1/organization/invitations", json("{'email':'%s','role':'DISPATCHER'}", uniqueEmail()))
                .andExpect(status().isForbidden());
        api.postJsonAs(admin, "/api/v1/organization/invitations", json("{'email':'%s','role':'ADMIN'}", uniqueEmail()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEMBER_ACTION_NOT_ALLOWED"));
        api.postJsonAs(owner, "/api/v1/organization/invitations", json("{'email':'%s','role':'OWNER'}", uniqueEmail()))
                .andExpect(status().isForbidden());
        api.putJsonAs(admin, "/api/v1/organization/members/" + memberId(dispatcher) + "/role", "{\"role\":\"ADMIN\"}")
                .andExpect(status().isForbidden());
        api.deleteAs(admin, "/api/v1/organization/members/" + memberId(owner))
                .andExpect(status().isForbidden());

        api.putJsonAs(owner, "/api/v1/organization/members/" + memberId(dispatcher) + "/role", "{\"role\":\"ADMIN\"}")
                .andExpect(status().isNoContent());
        api.deleteAs(owner, "/api/v1/organization/members/" + memberId(dispatcher)).andExpect(status().isNoContent());
        // The removed member's login ends at the next refresh
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(dispatcher.refreshCookie()).header(CSRF_HEADER, "1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aRevokedOrReplacedLinkStopsWorking() throws Exception {
        String email = uniqueEmail();
        String first = api.invite(owner, email, "DISPATCHER");
        String second = api.invite(owner, email, "DISPATCHER");
        preview(first).andExpect(status().isNotFound());

        String invitationId = JsonPath.read(api.getAs(owner, "/api/v1/organization/invitations")
                .andReturn().getResponse().getContentAsString(), "$[0].id");
        api.deleteAs(owner, "/api/v1/organization/invitations/" + invitationId).andExpect(status().isNoContent());
        preview(second).andExpect(status().isNotFound());
        preview("made-up-token").andExpect(status().isNotFound());
    }

    private ResultActions preview(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/invitations/preview")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("{'token':'%s'}", token)));
    }

    private ResultActions switchTo(Operator operator, String organizationId) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/organization-switch")
                .header(HttpHeaders.AUTHORIZATION, operator.bearer())
                .header(CSRF_HEADER, "1")
                .cookie(operator.refreshCookie())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("{'organizationId':'%s'}", organizationId)));
    }

    private String memberId(Operator operator) throws Exception {
        return JsonPath.read(api.getAs(operator, "/api/v1/me").andReturn().getResponse().getContentAsString(), "$.id");
    }
}
