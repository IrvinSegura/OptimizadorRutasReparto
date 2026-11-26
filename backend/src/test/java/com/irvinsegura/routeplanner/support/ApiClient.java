package com.irvinsegura.routeplanner.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Drives the API the way the dispatch panel does, so tests read as user journeys.
 */
public final class ApiClient {

    public static final String PASSWORD = "correct horse battery staple";
    public static final String CSRF_HEADER = "X-CSRF-Protection";
    public static final String REFRESH_COOKIE = "routeplanner_refresh";
    /** What every driver needs besides the name: a phone and a license, to put inside a driver's JSON. */
    public static final String DRIVER_PAPERS =
            "'phone':'+52 81 1000 0000','licenseNumber':'NL-0001','licenseExpiresOn':'2030-12-31',";

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private final MockMvc mockMvc;

    public ApiClient(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    public static String uniqueEmail() {
        return "operator-" + UUID.randomUUID().toString().substring(0, 8) + "-" + SEQUENCE.incrementAndGet()
                + "@example.com";
    }

    public static String json(String template, Object... args) {
        return template.formatted(args).replace('\'', '"');
    }

    public ResultActions register(String email, String password, String organizationName) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'%s','password':'%s','displayName':'Operator','organizationName':'%s',"
                        + "'acceptTerms':true}", email, password, organizationName)));
    }

    public ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'%s','password':'%s'}", email, password)));
    }

    /**
     * Registers an operator with a new organization they own.
     */
    public Operator newOperator(String organizationName) throws Exception {
        String email = uniqueEmail();
        MvcResult result = register(email, PASSWORD, organizationName).andExpect(status().isCreated()).andReturn();
        return operatorFrom(email, result);
    }

    public ResultActions getAs(Operator operator, String path) throws Exception {
        return mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, operator.bearer()));
    }

    public ResultActions postJsonAs(Operator operator, String path, String body) throws Exception {
        return mockMvc.perform(post(path)
                .header(HttpHeaders.AUTHORIZATION, operator.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    public ResultActions putJsonAs(Operator operator, String path, String body) throws Exception {
        return mockMvc.perform(put(path)
                .header(HttpHeaders.AUTHORIZATION, operator.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    /**
     * Uploads a file as the multipart part {@code file}; the path may carry query parameters.
     */
    public ResultActions uploadAs(Operator operator, String path, String fileName, String content) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path)
                .file(new org.springframework.mock.web.MockMultipartFile("file", fileName, "text/csv",
                        content.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .header(HttpHeaders.AUTHORIZATION, operator.bearer()));
    }

    public ResultActions deleteAs(Operator operator, String path) throws Exception {
        return mockMvc.perform(delete(path).header(HttpHeaders.AUTHORIZATION, operator.bearer()));
    }

    /**
     * Invites someone to the operator's organization and returns the token of the link.
     */
    public String invite(Operator operator, String email, String role) throws Exception {
        String body = postJsonAs(operator, "/api/v1/organization/invitations",
                        json("{'email':'%s','role':'%s'}", email, role))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    public ResultActions acceptInvitation(String token, String displayName, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/invitations/acceptance")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("{'token':'%s','displayName':'%s','password':'%s','acceptTerms':true}", token,
                        displayName, password)));
    }

    /**
     * Invites a new person and signs them in through the link.
     */
    public Operator newMember(Operator inviter, String role) throws Exception {
        String email = uniqueEmail();
        MvcResult result = acceptInvitation(invite(inviter, email, role), "Laura", PASSWORD)
                .andExpect(status().isOk())
                .andReturn();
        return operatorFrom(email, result);
    }

    /**
     * The settings body the panel sends, with the given time zone and geofence radius and sensible values elsewhere.
     */
    public static String settings(String timeZone, int geofenceRadiusMeters) {
        return json("{'timeZone':'%s','currency':'MXN','locale':'es-MX','capacityDimensions':['WEIGHT','VOLUME'],"
                + "'costPerKmCents':900,'costPerHourCents':15000,'vehicleFixedCostCents':40000,"
                + "'geofenceRadiusMeters':%d,'windowToleranceMinutes':15,'requirePhoto':true,"
                + "'requireSignature':true,'cashOnDelivery':false,'locationRetentionDays':60}",
                timeZone, geofenceRadiusMeters);
    }

    private static Operator operatorFrom(String email, MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        return new Operator(email, JsonPath.read(body, "$.accessToken"),
                UUID.fromString(JsonPath.read(body, "$.organizationId")),
                result.getResponse().getCookie(REFRESH_COOKIE));
    }

    public record Operator(String email, String accessToken, UUID organizationId, Cookie refreshCookie) {

        public String bearer() {
            return "Bearer " + accessToken;
        }
    }
}
