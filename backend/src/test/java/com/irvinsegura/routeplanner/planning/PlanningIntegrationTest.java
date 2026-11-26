package com.irvinsegura.routeplanner.planning;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * A day planned end to end: snapshot, background optimization, explanation, publication and withdrawal.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class PlanningIntegrationTest {

    private static final String ALL_WEEK = "{'MONDAY':{'starts':'07:00','ends':'16:00'},"
            + "'TUESDAY':{'starts':'07:00','ends':'16:00'},'WEDNESDAY':{'starts':'07:00','ends':'16:00'},"
            + "'THURSDAY':{'starts':'07:00','ends':'16:00'},'FRIDAY':{'starts':'07:00','ends':'16:00'},"
            + "'SATURDAY':{'starts':'07:00','ends':'16:00'},'SUNDAY':{'starts':'07:00','ends':'16:00'}}";

    @Autowired
    private MockMvc mockMvc;

    private ApiClient api;
    private Operator owner;
    private Operator dispatcher;
    private LocalDate tomorrow;
    private String depotId;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Distribuidora Norte");
        dispatcher = api.newMember(owner, "DISPATCHER");
        tomorrow = LocalDate.now(ZoneId.of("America/Mexico_City")).plusDays(1);

        depotId = id(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS Apodaca','address':'Carretera Miguel Alemán km 20','latitude':25.7781,"
                                + "'longitude':-100.1880,'loadingOpens':'05:00','loadingCloses':'09:00'}"))
                .andExpect(status().isCreated()));
        String vehicleId = id(api.postJsonAs(owner, "/api/v1/vehicles", json(
                        "{'name':'Camión 1','plate':'NL-123-A','type':'TRUCK_3_5T','capacity':[3500000,300],"
                                + "'skills':['LIFTGATE'],'depotId':'%s'}", depotId))
                .andExpect(status().isCreated()));
        api.postJsonAs(owner, "/api/v1/drivers", json("{'fullName':'Juan Pérez'," + ApiClient.DRIVER_PAPERS
                        + "'defaultVehicleId':'%s',"
                        + "'maxWorkMinutes':540,'shifts':%s}", vehicleId, ALL_WEEK))
                .andExpect(status().isCreated());

        double[][] stores = {{25.6866, -100.3161}, {25.7210, -100.2950}, {25.6700, -100.2500},
                {25.7500, -100.2200}, {25.6500, -100.3700}};
        for (int i = 0; i < stores.length; i++) {
            api.postJsonAs(dispatcher, "/api/v1/customers", json(
                            "{'customer':{'code':'T-%d','name':'Tienda %d'},'location':{'addressLine':'Av. Juárez %d',"
                                    + "'city':'Monterrey','latitude':%s,'longitude':%s}}", i, i, 100 + i,
                            stores[i][0], stores[i][1]))
                    .andExpect(status().isCreated());
            order("P-" + i, "T-" + i);
        }
        // A second order for the first store rides on the same stop
        order("P-5", "T-0");
    }

    @Test
    void aDayIsOptimizedExplainedPublishedAndWithdrawn() throws Exception {
        String id = planId(api.postJsonAs(dispatcher, "/api/v1/plans", json(
                        "{'serviceDate':'%s','name':'Mañana','timeLimitSeconds':5}", tomorrow))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.status").value("DRAFT"))
                .andExpect(jsonPath("$.summary.stops").value(5))
                .andExpect(jsonPath("$.summary.orders").value(6))
                .andExpect(jsonPath("$.summary.vehicles").value(1))
                .andExpect(jsonPath("$.problem.shifts[0].driverName").value("Juan Pérez")));

        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/publish", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_STATE"));

        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/solve", "{}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("SOLVING"));
        api.getAs(dispatcher, "/api/v1/plans/" + id + "/events")
                .andExpect(request().asyncStarted());
        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/solve", "{}")
                .andExpect(status().isConflict());

        awaitDraft(id);
        api.getAs(dispatcher, "/api/v1/plans/" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.feasible").value(true))
                .andExpect(jsonPath("$.summary.finished").value(true))
                .andExpect(jsonPath("$.summary.kpis.assignedOrders").value(6))
                .andExpect(jsonPath("$.summary.kpis.vehiclesUsed").value(1))
                // The vehicle was entered without its fuel: its type's usual one gives the route its CO2
                .andExpect(jsonPath("$.summary.kpis.co2Grams", greaterThan(0)))
                .andExpect(jsonPath("$.solution.routes[0].co2Grams", greaterThan(0)))
                .andExpect(jsonPath("$.solution.routes[0].stops", hasSize(5)))
                .andExpect(jsonPath("$.solution.unassignedVisitIds", hasSize(0)));
        api.getAs(dispatcher, "/api/v1/plans/" + id + "/explanation").andExpect(status().isOk())
                .andExpect(jsonPath("$.unassigned", hasSize(0)))
                .andExpect(jsonPath("$.violations", hasSize(0)));
        api.getAs(dispatcher, "/api/v1/plans/" + id + "/geometry").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].points", hasSize(7)));

        String vehicleId = JsonPath.read(api.getAs(dispatcher, "/api/v1/plans/" + id).andReturn().getResponse()
                .getContentAsString(), "$.solution.routes[0].vehicleId");
        String route = "/api/v1/plans/" + id + "/routes/" + vehicleId;
        expectPdf(api.getAs(dispatcher, route + "/route-sheet.pdf"), "hoja-de-ruta-" + tomorrow + "-nl-123-a.pdf");
        expectPdf(api.getAs(dispatcher, route + "/manifest.pdf"),
                "manifiesto-de-carga-" + tomorrow + "-nl-123-a.pdf");
        expectPdf(api.getAs(dispatcher, "/api/v1/plans/" + id + "/route-sheets.pdf"), "rutas-" + tomorrow + ".pdf");
        api.getAs(dispatcher, "/api/v1/plans/" + id + "/routes/" + UUID.randomUUID() + "/route-sheet.pdf")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLAN_ROUTE_NOT_FOUND"));

        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/publish", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.publishedBy").isNotEmpty());
        api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow)
                .andExpect(jsonPath("$.items[*].status", everyItem(is("PLANNED"))));
        // A published plan is not archived by accident
        api.deleteAs(dispatcher, "/api/v1/plans/" + id).andExpect(status().isConflict());

        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/unpublish", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
        api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow)
                .andExpect(jsonPath("$.items[*].status", everyItem(is("PENDING"))));

        api.deleteAs(dispatcher, "/api/v1/plans/" + id).andExpect(status().isNoContent());
        api.getAs(dispatcher, "/api/v1/plans?date=" + tomorrow).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void aDraftIsBroughtUpToDateWithTheDaysOrdersKeepingItsPlan() throws Exception {
        String id = planId(api.postJsonAs(dispatcher, "/api/v1/plans", json(
                        "{'serviceDate':'%s','timeLimitSeconds':5}", tomorrow))
                .andExpect(status().isCreated()));
        api.getAs(dispatcher, "/api/v1/plans/" + id + "/changes").andExpect(status().isOk())
                .andExpect(jsonPath("$.newOrders").value(0))
                .andExpect(jsonPath("$.removedOrders").value(0));
        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isAccepted());
        awaitDraft(id);

        // One order arrives and another one is cancelled after the snapshot
        order("P-6", "T-2");
        String orders = api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow).andReturn().getResponse()
                .getContentAsString();
        List<String> found = JsonPath.read(orders, "$.items[?(@.externalRef=='P-4')].id");
        api.postJsonAs(dispatcher, "/api/v1/orders/" + found.getFirst() + "/cancel",
                        json("{'reason':'Ya no lo quiere'}"))
                .andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/plans/" + id + "/changes")
                .andExpect(jsonPath("$.newOrders").value(1))
                .andExpect(jsonPath("$.newOrderRefs", contains("P-6")))
                .andExpect(jsonPath("$.removedOrders").value(1))
                .andExpect(jsonPath("$.routesStarted").value(false));

        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/refresh", "{}").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("SOLVING"))
                .andExpect(jsonPath("$.orders").value(6));
        awaitDraft(id);
        api.getAs(dispatcher, "/api/v1/plans/" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.kpis.assignedOrders").value(6))
                .andExpect(jsonPath("$.problem.visits[*].orderRefs[*]", hasItem("P-6")))
                .andExpect(jsonPath("$.problem.visits[*].orderRefs[*]", not(hasItem("P-4"))));
        api.getAs(dispatcher, "/api/v1/plans/" + id + "/changes")
                .andExpect(jsonPath("$.newOrders").value(0))
                .andExpect(jsonPath("$.removedOrders").value(0));

        // Viewers see the news but cannot act on it
        Operator viewer = api.newMember(owner, "VIEWER");
        api.getAs(viewer, "/api/v1/plans/" + id + "/changes").andExpect(status().isOk());
        api.postJsonAs(viewer, "/api/v1/plans/" + id + "/refresh", "{}").andExpect(status().isForbidden());
    }

    @Test
    void viewersReadPlansAndOtherOrganizationsSeeNothing() throws Exception {
        String id = planId(api.postJsonAs(dispatcher, "/api/v1/plans", json("{'serviceDate':'%s'}", tomorrow))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.name").value("Plan " + tomorrow))
                .andExpect(jsonPath("$.summary.weightProfile").value("BALANCED")));

        Operator viewer = api.newMember(owner, "VIEWER");
        api.getAs(viewer, "/api/v1/plans?date=" + tomorrow).andExpect(jsonPath("$", hasSize(1)));
        api.postJsonAs(viewer, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isForbidden());
        // Nothing to print before it is optimized
        api.getAs(viewer, "/api/v1/plans/" + id + "/route-sheets.pdf")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_STATE"));

        Operator other = api.newOperator("Abarrotes del Sur");
        api.getAs(other, "/api/v1/plans/" + id).andExpect(status().isNotFound());
        api.postJsonAs(other, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isNotFound());
        api.getAs(other, "/api/v1/plans?date=" + tomorrow).andExpect(jsonPath("$", hasSize(0)));
        api.getAs(other, "/api/v1/plans/" + id + "/route-sheets.pdf").andExpect(status().isNotFound());
    }

    @Test
    void aPlanIsNotPublishedWithAnOrderMovedToAnotherDay() throws Exception {
        String id = planId(api.postJsonAs(dispatcher, "/api/v1/plans", json(
                        "{'serviceDate':'%s','timeLimitSeconds':5}", tomorrow))
                .andExpect(status().isCreated()));
        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isAccepted());
        awaitDraft(id);

        String orders = api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow).andReturn().getResponse()
                .getContentAsString();
        String orderId = JsonPath.read(orders, "$.items[0].id");
        api.postJsonAs(dispatcher, "/api/v1/orders/" + orderId + "/reschedule", json(
                        "{'serviceDate':'%s','reason':'La tienda cierra'}", tomorrow.plusDays(1)))
                .andExpect(status().isOk());

        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/publish", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_STATE"));
        // Nothing changed: the scenario is still a draft and no order became planned
        api.getAs(dispatcher, "/api/v1/plans/" + id).andExpect(jsonPath("$.summary.status").value("DRAFT"));
        api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow)
                .andExpect(jsonPath("$.items[*].status", everyItem(is("PENDING"))));
    }

    @Test
    void aDraftIsAdjustedByHandAndOptimizingAgainKeepsWhatWasFixed() throws Exception {
        String secondTruck = id(api.postJsonAs(owner, "/api/v1/vehicles", json(
                        "{'name':'Camión 2','plate':'NL-456-B','type':'TRUCK_3_5T','capacity':[3500000,300],"
                                + "'depotId':'%s'}", depotId))
                .andExpect(status().isCreated()));
        api.postJsonAs(owner, "/api/v1/drivers", json("{'fullName':'Ana López'," + ApiClient.DRIVER_PAPERS
                        + "'defaultVehicleId':'%s','maxWorkMinutes':540,'shifts':%s}", secondTruck, ALL_WEEK))
                .andExpect(status().isCreated());
        String id = planId(api.postJsonAs(dispatcher, "/api/v1/plans", json(
                "{'serviceDate':'%s','timeLimitSeconds':5}", tomorrow)));
        String plan = "/api/v1/plans/" + id;

        // Nothing to adjust before there is a plan
        api.postJsonAs(dispatcher, plan + "/routes/" + secondTruck + "/lock", json("{'locked':true}"))
                .andExpect(status().isConflict());
        api.postJsonAs(dispatcher, plan + "/solve", "{}").andExpect(status().isAccepted());
        awaitDraft(id);

        // A stop of the busiest truck goes first on the other one
        String detail = api.getAs(dispatcher, plan).andReturn().getResponse().getContentAsString();
        List<String> vehicles = JsonPath.read(detail, "$.solution.routes[*].vehicleId");
        List<Integer> sizes = JsonPath.read(detail, "$.solution.routes[*].stops.length()");
        int busiest = sizes.get(0) >= sizes.get(1) ? 0 : 1;
        String from = vehicles.get(busiest);
        String to = vehicles.get(1 - busiest);
        String visitId = JsonPath.read(detail, "$.solution.routes[%d].stops[0].visitId".formatted(busiest));

        api.getAs(dispatcher, plan + "/stops/" + visitId + "/placements").andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicleId").value(from))
                .andExpect(jsonPath("$.position").value(0))
                .andExpect(jsonPath("$.vehicles", hasSize(2)))
                .andExpect(jsonPath("$.vehicles[?(@.vehicleId=='%s')].positions[*]".formatted(from),
                        hasSize(sizes.get(busiest))))
                .andExpect(jsonPath("$.vehicles[?(@.vehicleId=='%s')].positions[*]".formatted(to),
                        hasSize(sizes.get(1 - busiest) + 1)))
                .andExpect(jsonPath("$.vehicles[*].positions[?(@.current==true)]", hasSize(1)))
                .andExpect(jsonPath("$.leftOut.position").value(-1))
                .andExpect(jsonPath("$.leftOut.mediumScore", lessThan(0)));

        api.postJsonAs(dispatcher, plan + "/stops/" + visitId + "/move",
                        json("{'vehicleId':'%s','position':0}", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.solution.routes[?(@.vehicleId=='%s')].stops[0].visitId".formatted(to),
                        contains(visitId)))
                .andExpect(jsonPath("$.solution.routes[?(@.vehicleId=='%s')].stops[0].pinned".formatted(to),
                        contains(true)));

        // The other truck's route is fixed whole; optimizing again leaves it and the pinned stop alone
        String locked = api.postJsonAs(dispatcher, plan + "/routes/" + to + "/lock", json("{'locked':true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.solution.routes[?(@.vehicleId=='%s')].locked".formatted(to), contains(true)))
                .andReturn().getResponse().getContentAsString();
        List<String> fixedOrder = JsonPath.read(locked,
                "$.solution.routes[?(@.vehicleId=='%s')].stops[*].visitId".formatted(to));
        api.postJsonAs(dispatcher, plan + "/solve", "{}").andExpect(status().isAccepted());
        awaitDraft(id);
        String solved = api.getAs(dispatcher, plan).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(solved,
                "$.solution.routes[?(@.vehicleId=='%s')].stops[*].visitId".formatted(to)))
                .containsExactlyElementsOf(fixedOrder);
        assertThat(JsonPath.<List<Boolean>>read(solved,
                "$.solution.routes[?(@.vehicleId=='%s')].locked".formatted(to))).containsExactly(true);

        // Freed again, and the stop can leave the plan by hand
        api.postJsonAs(dispatcher, plan + "/routes/" + to + "/lock", json("{'locked':false}"))
                .andExpect(jsonPath("$.solution.routes[?(@.vehicleId=='%s')].locked".formatted(to), contains(false)));
        api.postJsonAs(dispatcher, plan + "/stops/" + visitId + "/pin", json("{'pinned':false}"))
                .andExpect(jsonPath("$.solution.routes[*].stops[?(@.pinned==true)]", hasSize(0)));
        api.postJsonAs(dispatcher, plan + "/stops/" + visitId + "/move", json("{'vehicleId':null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.solution.unassignedVisitIds", contains(visitId)))
                .andExpect(jsonPath("$.summary.kpis.unassignedOrders", greaterThan(0)));
        api.postJsonAs(dispatcher, plan + "/stops/" + visitId + "/pin", json("{'pinned':true}"))
                .andExpect(status().isUnprocessableEntity());

        // Back on the busiest truck at its best place, then published: a published plan is not adjusted
        api.postJsonAs(dispatcher, plan + "/stops/" + visitId + "/move", json("{'vehicleId':'%s','pin':false}", from))
                .andExpect(jsonPath("$.solution.unassignedVisitIds", hasSize(0)));
        api.postJsonAs(dispatcher, plan + "/publish", "{}").andExpect(status().isOk());
        api.postJsonAs(dispatcher, plan + "/stops/" + visitId + "/move", json("{'vehicleId':'%s'}", to))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_STATE"));
        api.getAs(dispatcher, plan + "/stops/unknown/placements").andExpect(status().isConflict());
    }

    @Test
    void zonesKeepTrucksOutAndPreferencesTravelWithTheStop() throws Exception {
        // Drawn with crossing edges: refused before anything is saved
        api.postJsonAs(owner, "/api/v1/zones", json("{'name':'Moño','blockedTypes':['TRUCK_3_5T'],'area':["
                        + "{'latitude':25.68,'longitude':-100.33},{'latitude':25.70,'longitude':-100.30},"
                        + "{'latitude':25.68,'longitude':-100.30},{'latitude':25.70,'longitude':-100.33}]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_FLEET"));
        api.postJsonAs(dispatcher, "/api/v1/zones", json("{'name':'Centro','blockedTypes':['TRUCK_3_5T'],'area':["
                        + "{'latitude':25.68,'longitude':-100.33},{'latitude':25.68,'longitude':-100.30},"
                        + "{'latitude':25.70,'longitude':-100.30}]}"))
                .andExpect(status().isForbidden());

        // Around Tienda 0 only, closed all day to the only truck going out
        String zoneId = id(api.postJsonAs(owner, "/api/v1/zones", json("{'name':'Centro',"
                        + "'blockedTypes':['TRUCK_3_5T'],'area':[{'latitude':25.68,'longitude':-100.33},"
                        + "{'latitude':25.68,'longitude':-100.30},{'latitude':25.70,'longitude':-100.30},"
                        + "{'latitude':25.70,'longitude':-100.33}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.area", hasSize(4))));
        api.getAs(dispatcher, "/api/v1/zones").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Centro"))
                .andExpect(jsonPath("$[0].restrictedFrom").doesNotExist());

        String driverId = JsonPath.read(api.getAs(owner, "/api/v1/drivers").andReturn().getResponse()
                .getContentAsString(), "$[0].id");
        api.postJsonAs(dispatcher, "/api/v1/customers", json(
                        "{'customer':{'code':'T-9','name':'Tienda 9'},'location':{'addressLine':'Av. Lázaro Cárdenas 9',"
                                + "'city':'Monterrey','latitude':25.6400,'longitude':-100.2900,"
                                + "'preferredDriverId':'%s','preferredWindow':{'opens':'09:00','closes':'11:00'}}}",
                        driverId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.locations[0].preferredDriverId").value(driverId))
                .andExpect(jsonPath("$.locations[0].preferredWindow.opens", org.hamcrest.Matchers.startsWith("09:00")));
        order("P-9", "T-9");

        String body = api.postJsonAs(dispatcher, "/api/v1/plans", json(
                        "{'serviceDate':'%s','name':'Con zonas','weightProfile':'EVEN_WORKDAYS','timeLimitSeconds':5}",
                        tomorrow))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.weightProfile").value("EVEN_WORKDAYS"))
                .andExpect(jsonPath("$.problem.shifts[0].vehicleType").value("TRUCK_3_5T"))
                .andReturn().getResponse().getContentAsString();
        List<String> zoned = JsonPath.read(body, "$.problem.visits[?(@.zones.length() > 0)].customerCode");
        assertThat(zoned).containsExactly("T-0");
        List<String> preferred = JsonPath.read(body, "$.problem.visits[?(@.preferredDriverId == '"
                + driverId + "')].customerCode");
        assertThat(preferred).containsExactly("T-9");
        String id = JsonPath.read(body, "$.summary.id");

        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isAccepted());
        awaitDraft(id);
        api.getAs(dispatcher, "/api/v1/plans/" + id + "/explanation").andExpect(status().isOk())
                .andExpect(jsonPath("$.violations", hasSize(0)))
                .andExpect(jsonPath("$.unassigned[*].reason", hasItem("NO_VEHICLE_ALLOWED_IN_ZONE")))
                .andExpect(jsonPath("$.unassigned[*].customerName", contains("Tienda 0", "Tienda 0")));

        api.deleteAs(owner, "/api/v1/zones/" + zoneId).andExpect(status().isNoContent());
        api.getAs(dispatcher, "/api/v1/zones").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void depotsPlanTheirOwnOrdersAndAPlanForAllDepotsReplacesThem() throws Exception {
        // A second depot whose truck ends its day back at Apodaca
        String santaCatarina = id(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS Santa Catarina','latitude':25.6733,'longitude':-100.4580,"
                                + "'loadingOpens':'05:00','loadingCloses':'09:00'}"))
                .andExpect(status().isCreated()));
        String truck = id(api.postJsonAs(owner, "/api/v1/vehicles", json(
                        "{'name':'Camión 2','plate':'NL-456-B','type':'TRUCK_3_5T','capacity':[3500000,300],"
                                + "'skills':['LIFTGATE'],'depotId':'%s','returnDepotId':'%s'}", santaCatarina,
                        depotId))
                .andExpect(status().isCreated()));
        api.postJsonAs(owner, "/api/v1/drivers", json("{'fullName':'Ana López'," + ApiClient.DRIVER_PAPERS
                        + "'defaultVehicleId':'%s','maxWorkMinutes':540,'shifts':%s}", truck, ALL_WEEK))
                .andExpect(status().isCreated());

        String apodacaPlan = solvedPlan(json("{'serviceDate':'%s','name':'Apodaca','depotId':'%s',"
                + "'timeLimitSeconds':5}", tomorrow, depotId));
        String santaCatarinaPlan = solvedPlan(json("{'serviceDate':'%s','name':'Santa Catarina','depotId':'%s',"
                + "'timeLimitSeconds':5}", tomorrow, santaCatarina));
        api.getAs(dispatcher, "/api/v1/plans/" + santaCatarinaPlan)
                .andExpect(jsonPath("$.problem.shifts[0].depotId").value(santaCatarina))
                .andExpect(jsonPath("$.problem.shifts[0].returnDepotId").value(depotId))
                .andExpect(jsonPath("$.problem.depots", hasSize(2)));
        // Its line leaves Santa Catarina and ends at Apodaca
        api.getAs(dispatcher, "/api/v1/plans/" + santaCatarinaPlan + "/geometry")
                .andExpect(jsonPath("$[0].points[0].latitude").value(25.6733))
                .andExpect(jsonPath("$[0].points[-1:].latitude", contains(25.7781)));
        api.postJsonAs(dispatcher, "/api/v1/plans/" + apodacaPlan + "/publish", "{}").andExpect(status().isOk());

        // Both depots planned the same orders: the second one to publish must leave them out
        api.postJsonAs(dispatcher, "/api/v1/plans/" + santaCatarinaPlan + "/publish", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDERS_ON_ANOTHER_PLAN"));
        api.postJsonAs(dispatcher, "/api/v1/plans", json("{'serviceDate':'%s','name':'Santa Catarina 2',"
                        + "'depotId':'%s'}", tomorrow, santaCatarina))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary.orders").value(0));

        // A plan for all depots takes the whole day back: the Apodaca plan is withdrawn
        String allPlan = solvedPlan(json("{'serviceDate':'%s','name':'Todos','timeLimitSeconds':5}", tomorrow));
        api.getAs(dispatcher, "/api/v1/plans/" + allPlan)
                .andExpect(jsonPath("$.summary.orders").value(6))
                .andExpect(jsonPath("$.summary.vehicles").value(2));
        api.postJsonAs(dispatcher, "/api/v1/plans/" + allPlan + "/publish", "{}").andExpect(status().isOk());
        api.getAs(dispatcher, "/api/v1/plans/" + apodacaPlan).andExpect(jsonPath("$.summary.status").value("DRAFT"));
        api.getAs(dispatcher, "/api/v1/orders?date=" + tomorrow)
                .andExpect(jsonPath("$.items[*].status", everyItem(is("PLANNED"))));

        // ...and a depot's plan does not go over it
        api.postJsonAs(dispatcher, "/api/v1/plans/" + apodacaPlan + "/publish", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_FOR_ALL_DEPOTS"));
        api.getAs(dispatcher, "/api/v1/plans/" + allPlan).andExpect(jsonPath("$.summary.status").value("PUBLISHED"));
    }

    private String solvedPlan(String request) throws Exception {
        String id = planId(api.postJsonAs(dispatcher, "/api/v1/plans", request).andExpect(status().isCreated()));
        api.postJsonAs(dispatcher, "/api/v1/plans/" + id + "/solve", "{}").andExpect(status().isAccepted());
        awaitDraft(id);
        return id;
    }

    private void awaitDraft(String id) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            String body = api.getAs(dispatcher, "/api/v1/plans/" + id).andReturn().getResponse()
                    .getContentAsString();
            if ("DRAFT".equals(JsonPath.read(body, "$.summary.status"))) {
                return;
            }
            Thread.sleep(250);
        }
        fail("The optimization did not finish in time");
    }

    private static void expectPdf(ResultActions download, String fileName) throws Exception {
        download.andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString(fileName)))
                .andExpect(result -> assertThat(new String(result.getResponse().getContentAsByteArray(), 0, 5,
                        StandardCharsets.US_ASCII)).isEqualTo("%PDF-"));
    }

    private void order(String ref, String customerCode) throws Exception {
        api.postJsonAs(dispatcher, "/api/v1/orders", json(
                        "{'externalRef':'%s','customerCode':'%s','serviceDate':'%s','demand':[25000,12]}", ref,
                        customerCode, tomorrow))
                .andExpect(status().isCreated());
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private static String planId(ResultActions result) throws Exception {
        String id = JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.summary.id");
        assertThat(id).isNotNull();
        return id;
    }
}
