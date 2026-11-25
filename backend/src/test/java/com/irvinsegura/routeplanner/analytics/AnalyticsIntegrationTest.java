package com.irvinsegura.routeplanner.analytics;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
 * A day ends and its results show up: one driver delivers a stop, finds the others closed and finishes with the
 * odometer; the other never leaves. The read model follows the driver's actions on its own, and the period reads the
 * same in the summary, by driver, by customer, on the heat map and in the workbook.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AnalyticsIntegrationTest {

    private static final String ALL_WEEK = "{'MONDAY':{'starts':'00:00','ends':'23:59'},"
            + "'TUESDAY':{'starts':'00:00','ends':'23:59'},'WEDNESDAY':{'starts':'00:00','ends':'23:59'},"
            + "'THURSDAY':{'starts':'00:00','ends':'23:59'},'FRIDAY':{'starts':'00:00','ends':'23:59'},"
            + "'SATURDAY':{'starts':'00:00','ends':'23:59'},'SUNDAY':{'starts':'00:00','ends':'23:59'}}";
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};

    @Autowired
    private MockMvc mockMvc;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;
    private LocalDate today;
    private String driverId;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Distribuidora Resultados");
        dispatcher = api.newMember(owner, "DISPATCHER");
        today = LocalDate.now(ZoneId.of("America/Mexico_City"));

        String depotId = id(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS Apodaca','address':'Carretera Miguel Alemán km 20','latitude':25.7781,"
                                + "'longitude':-100.1880,'loadingOpens':'00:00','loadingCloses':'23:59'}"))
                .andExpect(status().isCreated()));
        for (int i = 1; i <= 2; i++) {
            String vehicleId = id(api.postJsonAs(owner, "/api/v1/vehicles", json(
                            "{'name':'Camión %d','plate':'NL-34%d-A','type':'TRUCK_3_5T','capacity':[100000,36],"
                                    + "'depotId':'%s'}", i, i, depotId))
                    .andExpect(status().isCreated()));
            String id = id(api.postJsonAs(owner, "/api/v1/drivers", json(
                            "{'fullName':'%s'," + ApiClient.DRIVER_PAPERS + "'defaultVehicleId':'%s',"
                                    + "'maxWorkMinutes':960,'shifts':%s}", i == 1 ? "Juan Pérez" : "Ana López",
                            vehicleId, ALL_WEEK))
                    .andExpect(status().isCreated()));
            if (i == 1) {
                driverId = id;
            }
        }
        double[][] stores = {{25.6866, -100.3161}, {25.7210, -100.2950}, {25.6700, -100.2500},
                {25.7500, -100.2200}, {25.6500, -100.3700}, {25.7000, -100.3300}};
        for (int i = 0; i < stores.length; i++) {
            api.postJsonAs(dispatcher, "/api/v1/customers", json(
                            "{'customer':{'code':'R-%d','name':'Tienda %d'},'location':{'addressLine':'Av. Juárez %d',"
                                    + "'city':'Monterrey','latitude':%s,'longitude':%s}}", i, i, 100 + i,
                            stores[i][0], stores[i][1]))
                    .andExpect(status().isCreated());
            api.postJsonAs(dispatcher, "/api/v1/orders", json(
                            "{'externalRef':'P-%d','customerCode':'R-%d','serviceDate':'%s','demand':[25000,12]}", i,
                            i, today))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void aFinishedDayShowsUpInEveryReport() throws Exception {
        publishTodaysPlan();
        awaitRoutes(2);
        String driver = activatePhone();
        String day = mockMvc.perform(get("/api/v1/driver/routes/today").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String routeId = JsonPath.read(day, "$.route.id");
        List<String> stops = JsonPath.read(day, "$.route.stops[*].id");
        List<String> firstOrders = JsonPath.read(day, "$.route.stops[0].orders[*].orderId");
        int failed = stops.size() - 1;

        // Leaves with the odometer at 1200, delivers the first stop, finds the rest closed, is back at 1260
        Instant started = Instant.now().minus(90, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        UUID photo = UUID.randomUUID();
        UUID signature = UUID.randomUUID();
        upload(driver, photo);
        upload(driver, signature);
        mockMvc.perform(post("/api/v1/driver/actions:batch").header(HttpHeaders.AUTHORIZATION, driver)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actions\":[" + json("{'clientActionId':'%s','kind':'START_ROUTE','deviceTime':"
                                + "'%s','routeId':'%s','odometerKm':1200}", UUID.randomUUID(), started, routeId) + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].result").value("APPLIED"));
        // On the street every stop gets its first estimate: what the customer is told
        mockMvc.perform(get("/api/v1/driver/routes/" + routeId + "/etas").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(stops.size())));
        List<String> actions = new ArrayList<>();
        actions.add(json("{'clientActionId':'%s','kind':'ARRIVE','deviceTime':'%s','routeId':'%s','stopId':'%s'}",
                UUID.randomUUID(), started.plusSeconds(600), routeId, stops.getFirst()));
        actions.add(json("{'clientActionId':'%s','kind':'DELIVER','deviceTime':'%s','routeId':'%s','stopId':'%s',"
                        + "'receivedBy':'Encargado','orders':[%s],'photoIds':['%s'],'signatureId':'%s',"
                        + "'paymentMethod':'CASH','amountCollectedCents':0}",
                UUID.randomUUID(), started.plusSeconds(900), routeId, stops.getFirst(),
                String.join(",", firstOrders.stream()
                        .map(order -> json("{'orderId':'%s','outcome':'DELIVERED'}", order)).toList()),
                photo, signature));
        for (int i = 1; i < stops.size(); i++) {
            UUID failPhoto = UUID.randomUUID();
            upload(driver, failPhoto);
            actions.add(json("{'clientActionId':'%s','kind':'FAIL','deviceTime':'%s','routeId':'%s','stopId':'%s',"
                            + "'reason':'CUSTOMER_CLOSED','photoIds':['%s']}", UUID.randomUUID(),
                    started.plusSeconds(900 + 300L * i), routeId, stops.get(i), failPhoto));
        }
        actions.add(json("{'clientActionId':'%s','kind':'COMPLETE_ROUTE','deviceTime':'%s','routeId':'%s',"
                + "'odometerKm':1260}", UUID.randomUUID(), started.plusSeconds(1500 + 300L * stops.size()), routeId));
        mockMvc.perform(post("/api/v1/driver/actions:batch").header(HttpHeaders.AUTHORIZATION, driver)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actions\":[" + String.join(",", actions) + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[?(@.result != 'APPLIED')]", hasSize(0)));

        // The read model follows on its own, after dispatch commits
        String period = "?from=" + today.minusDays(6) + "&to=" + today;
        awaitSummary(period, failed + 1);
        api.getAs(dispatcher, "/api/v1/analytics/summary" + period).andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.routes").value(2))
                .andExpect(jsonPath("$.kpis.routesCompleted").value(1))
                .andExpect(jsonPath("$.kpis.visited").value(failed + 1))
                .andExpect(jsonPath("$.kpis.delivered").value(1))
                .andExpect(jsonPath("$.kpis.failed").value(failed))
                // No store has hours: the delivery is on time, and complete
                .andExpect(jsonPath("$.kpis.onTimeRate").value(1.0))
                .andExpect(jsonPath("$.kpis.otifRate").value(closeTo(1.0 / (failed + 1), 1e-9)))
                .andExpect(jsonPath("$.kpis.failureRate").value(closeTo((double) failed / (failed + 1), 1e-9)))
                // Driven by the odometer, against the planned km of that same route
                .andExpect(jsonPath("$.kpis.drivenKm").value(60.0))
                .andExpect(jsonPath("$.kpis.measuredRoutes").value(1))
                .andExpect(jsonPath("$.kpis.costPerDeliveryCents").isNumber())
                .andExpect(jsonPath("$.kpis.utilization").isNumber())
                // Every visit is compared with its first estimate, given after the (backdated) start
                .andExpect(jsonPath("$.kpis.eta.measured").value(failed + 1))
                .andExpect(jsonPath("$.kpis.eta.averageErrorMinutes").isNumber())
                .andExpect(jsonPath("$.kpis.eta.averageBiasMinutes").value(lessThan(java.math.BigDecimal.ZERO)))
                .andExpect(jsonPath("$.kpis.eta.accurateMinutes").value(15))
                .andExpect(jsonPath("$.failureReasons[0].reason").value("CUSTOMER_CLOSED"))
                .andExpect(jsonPath("$.failureReasons[0].count").value(failed))
                .andExpect(jsonPath("$.days", hasSize(1)))
                .andExpect(jsonPath("$.days[0].date").value(today.toString()));

        api.getAs(dispatcher, "/api/v1/analytics/drivers" + period).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].driverId").value(driverId))
                .andExpect(jsonPath("$[0].driverName").value("Juan Pérez"))
                .andExpect(jsonPath("$[0].visited").value(failed + 1))
                .andExpect(jsonPath("$[0].drivenKm").value(60.0))
                .andExpect(jsonPath("$[1].visited").value(0));
        // Stores that failed come first, with why
        api.getAs(dispatcher, "/api/v1/analytics/customers" + period).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(failed + 1)))
                .andExpect(jsonPath("$[0].failed").value(1))
                .andExpect(jsonPath("$[0].topFailureReason").value("CUSTOMER_CLOSED"))
                .andExpect(jsonPath("$[" + failed + "].delivered").value(1))
                .andExpect(jsonPath("$[" + failed + "].averageServiceMinutes").value(5.0));
        api.getAs(dispatcher, "/api/v1/analytics/heatmap" + period + "&kind=FAILURES").andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("FAILURES"))
                .andExpect(jsonPath("$.total").value(failed))
                .andExpect(jsonPath("$.max").value(1));
        api.getAs(dispatcher, "/api/v1/analytics/heatmap" + period).andExpect(jsonPath("$.total").value(1));

        // Building it again from scratch reads the same
        api.postJsonAs(owner, "/api/v1/analytics/refresh" + period, "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.routes").value(2));
        api.postJsonAs(dispatcher, "/api/v1/analytics/refresh" + period, "{}").andExpect(status().isForbidden());
        api.getAs(dispatcher, "/api/v1/analytics/summary" + period)
                .andExpect(jsonPath("$.kpis.visited").value(failed + 1))
                .andExpect(jsonPath("$.kpis.drivenKm").value(60.0))
                .andExpect(jsonPath("$.kpis.eta.measured").value(failed + 1));

        // The finished route left the leg it drove to the stop it reached, for traffic learning
        awaitLegs(1);

        // The workbook carries the same, one sheet per view and a row per stop
        byte[] workbook = api.getAs(dispatcher, "/api/v1/analytics/export.xlsx" + period)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(workbook))) {
            assertThat(book.getNumberOfSheets()).isEqualTo(5);
            assertThat(book.getSheetAt(0).getSheetName()).isEqualTo("Resumen");
            Sheet stopsSheet = book.getSheet("Paradas");
            assertThat(stopsSheet.getLastRowNum()).isGreaterThanOrEqualTo(failed + 1);
            assertThat(book.getSheet("Choferes").getRow(1).getCell(0).getStringCellValue()).isEqualTo("Juan Pérez");
        }

        // Viewers read results; a period longer than a quarter is refused; another organization sees nothing
        api.getAs(api.newMember(owner, "VIEWER"), "/api/v1/analytics/summary" + period).andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/analytics/summary?from=" + today.minusDays(200) + "&to=" + today)
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        Operator other = api.newOperator("Abarrotes Ajenos");
        api.getAs(other, "/api/v1/analytics/summary" + period).andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.routes").value(0))
                .andExpect(jsonPath("$.kpis.onTimeRate").doesNotExist());
        api.getAs(other, "/api/v1/analytics/heatmap" + period).andExpect(jsonPath("$.cells", hasSize(0)));
    }

    private void awaitSummary(String period, int visited) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(deadline)) {
            String body = api.getAs(dispatcher, "/api/v1/analytics/summary" + period).andReturn().getResponse()
                    .getContentAsString();
            Number seen = JsonPath.read(body, "$.kpis.visited");
            Number completed = JsonPath.read(body, "$.kpis.routesCompleted");
            if (seen.intValue() == visited && completed.intValue() == 1) {
                return;
            }
            Thread.sleep(200);
        }
        fail("The report facts did not follow the driver's actions in time");
    }

    private void awaitLegs(int legs) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(deadline)) {
            String body = api.getAs(dispatcher, "/api/v1/analytics/suggestions/traffic").andReturn().getResponse()
                    .getContentAsString();
            if (((Number) JsonPath.read(body, "$.legs")).intValue() == legs) {
                return;
            }
            Thread.sleep(200);
        }
        fail("The finished route's legs were not kept in time");
    }

    private String activatePhone() throws Exception {
        String token = JsonPath.read(api.postJsonAs(owner, "/api/v1/drivers/" + driverId + "/devices/activation", "{}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.token");
        String session = mockMvc.perform(post("/api/v1/auth/driver/activation").contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'token':'%s','pin':'4826','deviceName':'Moto G'}", token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(session, "$.accessToken");
    }

    private void publishTodaysPlan() throws Exception {
        String id = JsonPath.read(api.postJsonAs(dispatcher, "/api/v1/plans", json(
                                "{'serviceDate':'%s','timeLimitSeconds':5}", today))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString(), "$.summary.id");
        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isAccepted());
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (!"DRAFT".equals(JsonPath.read(api.getAs(dispatcher, "/api/v1/plans/" + id).andReturn()
                .getResponse().getContentAsString(), "$.summary.status"))) {
            if (Instant.now().isAfter(deadline)) {
                fail("The optimization did not finish in time");
            }
            Thread.sleep(250);
        }
        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/publish", "{}").andExpect(status().isOk());
    }

    private void awaitRoutes(int count) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(deadline)) {
            List<String> ids = JsonPath.read(api.getAs(dispatcher, "/api/v1/routes?date=" + today).andReturn()
                    .getResponse().getContentAsString(), "$[*].id");
            if (ids.size() >= count) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("The routes of the published plan were not created in time");
    }

    private void upload(String driver, UUID fileId) throws Exception {
        mockMvc.perform(put("/api/v1/driver/files/" + fileId).header(HttpHeaders.AUTHORIZATION, driver)
                        .contentType(MediaType.IMAGE_JPEG).content(JPEG))
                .andExpect(status().isNoContent());
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
