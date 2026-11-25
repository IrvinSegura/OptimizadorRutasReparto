package com.irvinsegura.routeplanner.fleet;

import static com.irvinsegura.routeplanner.support.ApiClient.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.irvinsegura.routeplanner.TestcontainersConfiguration;
import com.irvinsegura.routeplanner.fleet.FleetQueries.AvailableVehicle;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.support.ApiClient;
import com.irvinsegura.routeplanner.support.ApiClient.Operator;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Depots, vehicles and drivers through the API, and the day's availability that planning reads.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class FleetIntegrationTest {

    // Every day of the week, so the proposal from shifts does not depend on when the test runs
    private static final String ALL_WEEK = "{'MONDAY':{'starts':'07:00','ends':'16:00'},"
            + "'TUESDAY':{'starts':'07:00','ends':'16:00'},'WEDNESDAY':{'starts':'07:00','ends':'16:00'},"
            + "'THURSDAY':{'starts':'07:00','ends':'16:00'},'FRIDAY':{'starts':'07:00','ends':'16:00'},"
            + "'SATURDAY':{'starts':'07:00','ends':'14:00'},'SUNDAY':{'starts':'08:00','ends':'12:00'}}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FleetQueries fleetQueries;

    private ApiClient api;
    private Operator owner;
    private LocalDate tomorrow;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiClient(mockMvc);
        owner = api.newOperator("Distribuidora Norte");
        tomorrow = LocalDate.now(ZoneId.of("America/Mexico_City")).plusDays(1);
    }

    @Test
    void theShiftsProposeTheDayAndADispatcherAdjustsIt() throws Exception {
        String depotId = createDepot(owner);
        String truckId = createVehicle(owner, depotId, "Camión 1", "NL-123-A");
        String vanId = createVehicle(owner, depotId, "Camioneta 2", "NL-456-B");
        String driverId = id(api.postJsonAs(owner, "/api/v1/drivers", json(
                        "{'fullName':'Juan Pérez','phone':'+52 81 1234 5678','licenseNumber':'NL-0001',"
                                + "'licenseExpiresOn':'2030-12-31','defaultVehicleId':'%s','maxWorkMinutes':540,"
                                + "'shifts':%s}", vanId, ALL_WEEK))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shifts.MONDAY.starts", org.hamcrest.Matchers.startsWith("07:00"))));

        // Nobody saved the day: the driver takes their usual vehicle and the truck stays home
        api.getAs(owner, "/api/v1/availability/" + tomorrow).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(false))
                .andExpect(jsonPath("$.assignments", hasSize(1)))
                .andExpect(jsonPath("$.assignments[0].vehicleId").value(vanId))
                .andExpect(jsonPath("$.assignments[0].driverName").value("Juan Pérez"));

        // The van goes to the workshop: the dispatcher sends the truck instead
        Operator dispatcher = api.newMember(owner, "DISPATCHER");
        api.putJsonAs(dispatcher, "/api/v1/availability/" + tomorrow, json(
                        "{'assignments':[{'vehicleId':'%s','driverId':'%s','starts':'06:30','ends':'15:00',"
                                + "'notes':'La camioneta está en taller'}]}", truckId, driverId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(true))
                .andExpect(jsonPath("$.assignments[0].vehicleName").value("Camión 1"));

        List<AvailableVehicle> available = TenantContext.callAs(owner.organizationId(),
                () -> fleetQueries.availabilityFor(tomorrow, null));
        assertThat(available).singleElement().satisfies(vehicle -> {
            assertThat(vehicle.vehicleName()).isEqualTo("Camión 1");
            assertThat(vehicle.driverName()).isEqualTo("Juan Pérez");
            assertThat(vehicle.capacity()).containsExactly(3_500_000L, 300L);
            assertThat(vehicle.depot().name()).isEqualTo("CEDIS Apodaca");
            assertThat(vehicle.maxWorkMinutes()).isEqualTo(540);
        });
    }

    @Test
    void vehiclesAreCheckedAgainstTheOrganizationsRules() throws Exception {
        String depotId = createDepot(owner);
        createVehicle(owner, depotId, "Camión 1", "NL-123-A");

        api.postJsonAs(owner, "/api/v1/vehicles", vehicle(depotId, "Otro", "nl-123-a", "[3500000,300]"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_PLATE"));
        // The organization measures in weight and boxes: two values
        api.postJsonAs(owner, "/api/v1/vehicles", vehicle(depotId, "Moto", "NL-9", "[50000]"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_FLEET"));
        // A driver is registered with a phone to reach them and the license that lets them drive
        api.postJsonAs(owner, "/api/v1/drivers", json("{'fullName':'Sin datos','maxWorkMinutes':540,'shifts':{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // A depot with vehicles stays
        api.deleteAs(owner, "/api/v1/depots/" + depotId).andExpect(status().isUnprocessableContent());
    }

    @Test
    void aVehicleWithoutItsFuelTakesTheUsualOneOfItsTypeAndAnotherFuelNeedsItsConsumption() throws Exception {
        String depotId = createDepot(owner);
        // A 3.5 t truck burns 16 L of diesel per 100 km: 16 × 2,680 g / 100 = 429 g of CO2 per km
        api.postJsonAs(owner, "/api/v1/vehicles", vehicle(depotId, "Camión", "NL-1", "[3500000,300]"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fuelType").value("DIESEL"))
                .andExpect(jsonPath("$.fuelPer100Km").value(16.0))
                .andExpect(jsonPath("$.co2GramsPerKm").value(429));
        // An electric one has no usual consumption to fall back on
        api.postJsonAs(owner, "/api/v1/vehicles", json("{'name':'Eléctrica','plate':'NL-2','type':'VAN',"
                        + "'capacity':[800000,80],'skills':[],'depotId':'%s','fuelType':'ELECTRIC'}", depotId))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_FLEET"));
        String electric = id(api.postJsonAs(owner, "/api/v1/vehicles", json("{'name':'Eléctrica','plate':'NL-2',"
                        + "'type':'VAN','capacity':[800000,80],'skills':[],'depotId':'%s','fuelType':'ELECTRIC',"
                        + "'fuelPer100Km':25}", depotId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.co2GramsPerKm").value(110)));
        api.getAs(owner, "/api/v1/vehicles")
                .andExpect(jsonPath("$[?(@.id == '%s')].fuelPer100Km".formatted(electric)).value(25.0));
        api.postJsonAs(owner, "/api/v1/vehicles", json("{'name':'Tanque','plate':'NL-3','type':'TRUCK_10T',"
                        + "'capacity':[1,1],'skills':[],'depotId':'%s','fuelPer100Km':250}", depotId))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aVehicleMayEndItsDayAtAnotherDepotWhichThenStaysInUse() throws Exception {
        String apodaca = createDepot(owner);
        String santaCatarina = id(api.postJsonAs(owner, "/api/v1/depots", json(
                        "{'name':'CEDIS Santa Catarina','latitude':25.6733,'longitude':-100.4580,"
                                + "'loadingOpens':'05:00','loadingCloses':'09:00'}"))
                .andExpect(status().isCreated()));
        String sleepsAway = vehicle(apodaca, "Camión 1", "NL-1", "[3500000,300]");
        api.postJsonAs(owner, "/api/v1/vehicles",
                        sleepsAway.replace("}", json(",'returnDepotId':'%s'}", santaCatarina)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.depotId").value(apodaca))
                .andExpect(jsonPath("$.returnDepotId").value(santaCatarina));
        // Coming back where it loaded is no second depot
        String home = vehicle(apodaca, "Camión 2", "NL-2", "[3500000,300]");
        api.postJsonAs(owner, "/api/v1/vehicles", home.replace("}", json(",'returnDepotId':'%s'}", apodaca)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.returnDepotId").doesNotExist());
        String lost = vehicle(apodaca, "Camión 3", "NL-3", "[3500000,300]");
        api.postJsonAs(owner, "/api/v1/vehicles", lost.replace("}", json(",'returnDepotId':'%s'}", UUID.randomUUID())))
                .andExpect(status().isNotFound());

        // A depot a truck ends its day at is still in use
        api.deleteAs(owner, "/api/v1/depots/" + santaCatarina)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_FLEET"));
    }

    @Test
    void archivedVehiclesComeBackOnceTheirDepotAndPlateAreFree() throws Exception {
        String depotId = createDepot(owner);
        String truckId = createVehicle(owner, depotId, "Camión 1", "NL-123-A");
        api.deleteAs(owner, "/api/v1/vehicles/" + truckId).andExpect(status().isNoContent());
        api.deleteAs(owner, "/api/v1/depots/" + depotId).andExpect(status().isNoContent());
        api.getAs(owner, "/api/v1/fleet/archived").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.catalog=='VEHICLE')].blocker").value("DEPOT_ARCHIVED"))
                .andExpect(jsonPath("$[?(@.catalog=='VEHICLE')].detail").value("NL-123-A"));

        // The vehicle waits for its depot
        api.postJsonAs(owner, "/api/v1/vehicles/" + truckId + "/restore", "{}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_FLEET"));
        api.postJsonAs(owner, "/api/v1/depots/" + depotId + "/restore", "{}").andExpect(status().isNoContent());
        // ...and for its plate, while another vehicle has it
        String otherId = createVehicle(owner, depotId, "Camión nuevo", "NL-123-A");
        api.postJsonAs(owner, "/api/v1/vehicles/" + truckId + "/restore", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_PLATE"));
        api.deleteAs(owner, "/api/v1/vehicles/" + otherId).andExpect(status().isNoContent());
        Operator dispatcher = api.newMember(owner, "DISPATCHER");
        api.postJsonAs(dispatcher, "/api/v1/vehicles/" + truckId + "/restore", "{}")
                .andExpect(status().isForbidden());
        api.postJsonAs(owner, "/api/v1/vehicles/" + truckId + "/restore", "{}").andExpect(status().isNoContent());
        api.getAs(owner, "/api/v1/vehicles").andExpect(jsonPath("$[*].name").value(
                org.hamcrest.Matchers.contains("Camión 1")));
        api.postJsonAs(owner, "/api/v1/vehicles/" + truckId + "/restore", "{}").andExpect(status().isNotFound());
        api.getAs(api.newOperator("Otra"), "/api/v1/fleet/archived").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void dispatchersReadTheFleetButOnlyAdminsChangeIt() throws Exception {
        String depotId = createDepot(owner);
        Operator dispatcher = api.newMember(owner, "DISPATCHER");

        api.getAs(dispatcher, "/api/v1/depots").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        api.postJsonAs(dispatcher, "/api/v1/vehicles", vehicle(depotId, "Camión", "AB-1", "[1000,10]"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anotherOrganizationNeitherSeesNorChangesTheFleet() throws Exception {
        String depotId = createDepot(owner);
        String vehicleId = createVehicle(owner, depotId, "Camión 1", "NL-123-A");
        Operator other = api.newOperator("Abarrotes del Sur");

        api.getAs(other, "/api/v1/vehicles").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        api.putJsonAs(other, "/api/v1/vehicles/" + vehicleId, vehicle(depotId, "Robado", "XX-1", "[1000,10]"))
                .andExpect(status().isNotFound());
        api.putJsonAs(other, "/api/v1/availability/" + tomorrow, json(
                        "{'assignments':[{'vehicleId':'%s','starts':'06:30','ends':'15:00'}]}", vehicleId))
                .andExpect(status().isNotFound());
    }

    private String createDepot(Operator operator) throws Exception {
        return id(api.postJsonAs(operator, "/api/v1/depots", json(
                        "{'name':'CEDIS Apodaca','address':'Carretera Miguel Alemán km 20','latitude':25.7781,"
                                + "'longitude':-100.1880,'loadingOpens':'05:00','loadingCloses':'09:00'}"))
                .andExpect(status().isCreated()));
    }

    private String createVehicle(Operator operator, String depotId, String name, String plate) throws Exception {
        return id(api.postJsonAs(operator, "/api/v1/vehicles", vehicle(depotId, name, plate, "[3500000,300]"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE")));
    }

    private static String vehicle(String depotId, String name, String plate, String capacity) {
        return json("{'name':'%s','plate':'%s','type':'TRUCK_3_5T','capacity':%s,'skills':['LIFTGATE'],"
                + "'depotId':'%s'}", name, plate, capacity, depotId);
    }

    private static String id(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
