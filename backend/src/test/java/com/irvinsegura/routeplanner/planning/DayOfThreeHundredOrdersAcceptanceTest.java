package com.irvinsegura.routeplanner.planning;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * What finishes phase 1 (docs/roadmap.md): 300 orders imported from files are optimized in under a minute without
 * breaking a hard rule, and every route's paperwork prints. Travel times come from straight lines (the test profile
 * has no routing engine), so it measures the optimizer, not OSRM.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DayOfThreeHundredOrdersAcceptanceTest {

    private static final int ORDERS = 300;
    private static final int TRUCKS = 15;
    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);
    private static final String ALL_WEEK = "{'MONDAY':{'starts':'07:00','ends':'16:00'},"
            + "'TUESDAY':{'starts':'07:00','ends':'16:00'},'WEDNESDAY':{'starts':'07:00','ends':'16:00'},"
            + "'THURSDAY':{'starts':'07:00','ends':'16:00'},'FRIDAY':{'starts':'07:00','ends':'16:00'},"
            + "'SATURDAY':{'starts':'07:00','ends':'16:00'},'SUNDAY':{'starts':'07:00','ends':'16:00'}}";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void threeHundredOrdersAreOptimizedInUnderAMinuteWithoutBreakingHardRules() throws Exception {
        ApiClient api = new ApiClient(mockMvc);
        Operator owner = api.newOperator("Distribuidora Norte");
        LocalDate tomorrow = LocalDate.now(ZoneId.of("America/Mexico_City")).plusDays(1);
        fleet(api, owner);
        importDay(api, owner, tomorrow);

        String id = JsonPath.read(api.postJsonAs(owner, "/api/v1/plans", json(
                        "{'serviceDate':'%s','name':'Día completo','timeLimitSeconds':50}", tomorrow))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.orders").value(ORDERS))
                .andExpect(jsonPath("$.summary.skippedOrders").value(0))
                .andExpect(jsonPath("$.summary.vehicles").value(TRUCKS))
                .andReturn().getResponse().getContentAsString(), "$.summary.id");

        Instant started = Instant.now();
        api.postJsonAs(owner, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isAccepted());
        String plan = awaitDraft(api, owner, id, started.plus(ONE_MINUTE));
        Duration took = Duration.between(started, Instant.now());

        assertThat(took).isLessThan(ONE_MINUTE);
        assertThat((Boolean) JsonPath.read(plan, "$.summary.feasible")).isTrue();
        assertThat((String) JsonPath.read(plan, "$.summary.score")).startsWith("0hard/");
        assertThat((Integer) JsonPath.read(plan, "$.summary.kpis.assignedOrders")).isEqualTo(ORDERS);
        assertThat((Integer) JsonPath.read(plan, "$.summary.kpis.unassignedOrders")).isZero();

        List<String> vehiclesUsed = JsonPath.read(plan, "$.solution.routes[?(@.stops.length() > 0)].vehicleId");
        assertThat(vehiclesUsed).isNotEmpty();
        for (String vehicleId : vehiclesUsed) {
            api.getAs(owner, "/api/v1/plans/" + id + "/routes/" + vehicleId + "/route-sheet.pdf")
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF));
        }
        api.getAs(owner, "/api/v1/plans/" + id + "/route-sheets.pdf")
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
        api.postJsonAs(owner, "/api/v1/plans/" + id + "/publish", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
    }

    private static void fleet(ApiClient api, Operator owner) throws Exception {
        String depotId = JsonPath.read(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS Apodaca','address':'Carretera Miguel Alemán km 20','latitude':25.7781,"
                                + "'longitude':-100.1880,'loadingOpens':'05:00','loadingCloses':'09:00'}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        for (int i = 1; i <= TRUCKS; i++) {
            String vehicleId = JsonPath.read(api.postJsonAs(owner, "/api/v1/vehicles", json(
                            "{'name':'Camión %d','plate':'NL-%03d-A','type':'TRUCK_3_5T','capacity':[3500000,300],"
                                    + "'depotId':'%s'}", i, i, depotId))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString(), "$.id");
            api.postJsonAs(owner, "/api/v1/drivers", json("{'fullName':'Chofer %d'," + ApiClient.DRIVER_PAPERS
                            + "'defaultVehicleId':'%s',"
                            + "'maxWorkMinutes':540,'shifts':%s}", i, vehicleId, ALL_WEEK))
                    .andExpect(status().isCreated());
        }
    }

    // Stores around Monterrey's metropolitan area; a third receive only in the morning
    private static void importDay(ApiClient api, Operator owner, LocalDate date) throws Exception {
        Random random = new Random(7);
        StringBuilder customers = new StringBuilder(
                "codigo,nombre,direccion,ciudad,latitud,longitud,minutos_servicio,ventanas,dias\n");
        StringBuilder orders = new StringBuilder("referencia,cliente,peso_kg,cajas,cobro\n");
        for (int i = 1; i <= ORDERS; i++) {
            double latitude = 25.60 + random.nextDouble() * 0.20;
            double longitude = -100.42 + random.nextDouble() * 0.26;
            customers.append(String.format(Locale.ROOT, "T-%03d,Tienda %d,Av. Juárez %d,Monterrey,%.6f,%.6f,%d,%s,todos%n",
                    i, i, 100 + i, latitude, longitude, 5 + random.nextInt(6), i % 3 == 0 ? "08:00-12:00" : ""));
            orders.append(String.format(Locale.ROOT, "P-%04d,T-%03d,%d,%d,%d.%02d%n", i, i, 40 + random.nextInt(100),
                    2 + random.nextInt(8), 300 + random.nextInt(2_000), random.nextInt(100)));
        }
        api.uploadAs(owner, "/api/v1/customers/import", "clientes.csv", customers.toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(ORDERS));
        api.uploadAs(owner, "/api/v1/orders/import?serviceDate=" + date, "pedidos.csv", orders.toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(ORDERS));
    }

    private static String awaitDraft(ApiClient api, Operator owner, String id, Instant deadline) throws Exception {
        // A little past the deadline, so a slow run fails on the time assertion with how long it took
        while (Instant.now().isBefore(deadline.plusSeconds(30))) {
            String body = api.getAs(owner, "/api/v1/plans/" + id).andReturn().getResponse().getContentAsString();
            if ("DRAFT".equals(JsonPath.read(body, "$.summary.status"))) {
                return body;
            }
            Thread.sleep(250);
        }
        fail("The optimization did not finish");
        return null;
    }
}
