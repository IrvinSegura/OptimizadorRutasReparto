package com.irvinsegura.routeplanner.shared;

import static com.irvinsegura.routeplanner.support.ApiClient.settings;
import static com.irvinsegura.routeplanner.support.ApiClient.uniqueEmail;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Two organizations on the same database never see or touch each other's data: through the API, and in the database
 * itself, where row-level security holds even if a query forgets to filter by organization.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class TenantIsolationIntegrationTest {

    // Tables with an organization_id that are read before an organization is known (sign-in, choosing an
    // organization, opening an invitation link, a tracking or store link, a WhatsApp webhook or an API key); every
    // query on them filters by organization explicitly
    private static final Set<String> TABLES_WITHOUT_ROW_LEVEL_SECURITY = Set.of("organization_members",
            "invitations", "refresh_tokens", "tracking_link_keys", "store_link_keys", "whatsapp_channel_keys",
            "api_key_lookup");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private ApiClient api;
    private Operator northOwner;
    private Operator southOwner;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        northOwner = api.newOperator("Distribuidora Norte");
        southOwner = api.newOperator("Abarrotes del Sur");
        api.putJsonAs(northOwner, "/api/v1/organization/settings", settings("America/Monterrey", 250))
                .andExpect(status().isOk());
        api.putJsonAs(southOwner, "/api/v1/organization/settings", settings("America/Merida", 500))
                .andExpect(status().isOk());
    }

    @Test
    void eachOrganizationOnlySeesItsOwnSettingsAndTeam() throws Exception {
        Operator northDispatcher = api.newMember(northOwner, "DISPATCHER");

        api.getAs(northDispatcher, "/api/v1/organization").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(northOwner.organizationId().toString()))
                .andExpect(jsonPath("$.name").value("Distribuidora Norte"))
                .andExpect(jsonPath("$.timeZone").value("America/Monterrey"))
                .andExpect(jsonPath("$.geofenceRadiusMeters").value(250));
        api.getAs(southOwner, "/api/v1/organization").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(southOwner.organizationId().toString()))
                .andExpect(jsonPath("$.timeZone").value("America/Merida"));

        api.getAs(northOwner, "/api/v1/organization/members").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].email", not(hasItem(southOwner.email()))));
        api.getAs(southOwner, "/api/v1/organization/members").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].email").value(southOwner.email()));
    }

    @Test
    void anOrganizationCannotActOnAnotherOrganizationsMembersOrInvitations() throws Exception {
        Operator southDispatcher = api.newMember(southOwner, "DISPATCHER");
        api.invite(southOwner, uniqueEmail(), "VIEWER");
        String southInvitationId = JsonPath.read(api.getAs(southOwner, "/api/v1/organization/invitations")
                .andReturn().getResponse().getContentAsString(), "$[0].id");

        // The ids are real, but they belong to the other organization: to the north they do not exist
        api.deleteAs(northOwner, "/api/v1/organization/members/" + userId(southDispatcher))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
        api.putJsonAs(northOwner, "/api/v1/organization/members/" + userId(southDispatcher) + "/role",
                        "{\"role\":\"ADMIN\"}")
                .andExpect(status().isNotFound());
        api.deleteAs(northOwner, "/api/v1/organization/invitations/" + southInvitationId)
                .andExpect(status().isNotFound());
        api.getAs(northOwner, "/api/v1/organization/invitations").andExpect(jsonPath("$", hasSize(0)));

        // Nothing changed on the south side
        api.getAs(southOwner, "/api/v1/organization/members").andExpect(jsonPath("$", hasSize(2)));
        api.getAs(southOwner, "/api/v1/organization/invitations").andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void theDatabaseOnlyShowsTheBoundOrganizationsRows() {
        UUID north = northOwner.organizationId();
        UUID south = southOwner.organizationId();

        // No WHERE clause on purpose: row-level security does the filtering
        List<UUID> visibleToNorth = TenantContext.callAs(north, () -> inTransaction(() ->
                jdbc.sql("SELECT organization_id FROM organization_settings").query(UUID.class).list()));
        assertThat(visibleToNorth).containsExactly(north);

        // With no organization bound, nothing is visible: a forgotten binding fails closed
        long visibleUnbound = inTransaction(() ->
                jdbc.sql("SELECT count(*) FROM organization_settings").query(Long.class).single());
        assertThat(visibleUnbound).isZero();

        // Writing another organization's rows is impossible too
        int updated = TenantContext.callAs(north, () -> inTransaction(() ->
                jdbc.sql("UPDATE organization_settings SET geofence_radius_m = 1999 WHERE organization_id = :id")
                        .param("id", south)
                        .update()));
        assertThat(updated).isZero();
        int deleted = TenantContext.callAs(north, () -> inTransaction(() ->
                jdbc.sql("DELETE FROM organization_settings WHERE organization_id = :id").param("id", south).update()));
        assertThat(deleted).isZero();
        assertThatThrownBy(() -> TenantContext.runAs(north, () -> inTransaction(() ->
                jdbc.sql("""
                                INSERT INTO organization_settings (organization_id, time_zone, currency, locale,
                                    capacity_dimensions, cost_per_km, cost_per_hour, vehicle_fixed_cost,
                                    geofence_radius_m, window_tolerance_min, require_photo, require_signature,
                                    cash_on_delivery, location_retention_days, updated_at)
                                VALUES (:id, 'UTC', 'MXN', 'es-MX', ARRAY['WEIGHT'], 0, 0, 0, 300, 10, true, false,
                                    true, 90, now())
                                """)
                        .param("id", south)
                        .update())))
                .isInstanceOf(DataAccessException.class)
                // PostgreSQL reports it as insufficient_privilege, which Spring wraps; its own message says why
                .rootCause()
                .hasMessageContaining("row-level security");

        int southRadius = TenantContext.callAs(south, () -> inTransaction(() ->
                jdbc.sql("SELECT geofence_radius_m FROM organization_settings").query(Integer.class).single()));
        assertThat(southRadius).isEqualTo(500);
    }

    @Test
    void theApplicationConnectsWithARoleThatCannotBypassRowLevelSecurity() {
        Map<String, Object> role = jdbc.sql("SELECT rolsuper, rolbypassrls FROM pg_roles WHERE rolname = current_user")
                .query().singleRow();

        assertThat(role).containsEntry("rolsuper", false).containsEntry("rolbypassrls", false);
    }

    @Test
    void everyTableOwnedByAnOrganizationHasForcedRowLevelSecurity() {
        // Guards future migrations: a new tenant table without a policy fails here instead of leaking in production
        List<String> unprotected = jdbc.sql("""
                        SELECT c.relname
                        FROM pg_class c
                        JOIN pg_namespace n ON n.oid = c.relnamespace
                        JOIN pg_attribute a ON a.attrelid = c.oid AND a.attname = 'organization_id' AND NOT a.attisdropped
                        WHERE n.nspname = 'public'
                          AND c.relkind IN ('r', 'p')
                          AND NOT (c.relrowsecurity AND c.relforcerowsecurity)
                        ORDER BY c.relname
                        """)
                .query(String.class)
                .list();

        assertThat(unprotected).allMatch(TABLES_WITHOUT_ROW_LEVEL_SECURITY::contains);
        // And the protected ones have a policy, not just the switch (with no policy every row would be hidden)
        long settingsPolicies = jdbc.sql("SELECT count(*) FROM pg_policies WHERE tablename = 'organization_settings'")
                .query(Long.class).single();
        assertThat(settingsPolicies).isPositive();
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    private String userId(Operator operator) throws Exception {
        return JsonPath.read(api.getAs(operator, "/api/v1/me").andReturn().getResponse().getContentAsString(), "$.id");
    }
}
