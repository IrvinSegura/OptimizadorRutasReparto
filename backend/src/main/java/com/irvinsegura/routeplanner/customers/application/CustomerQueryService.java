package com.irvinsegura.routeplanner.customers.application;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.customers.LocationRef;
import com.irvinsegura.routeplanner.customers.domain.model.Customer;
import com.irvinsegura.routeplanner.customers.domain.model.CustomerLocation;
import com.irvinsegura.routeplanner.customers.domain.model.GeocodeStatus;
import com.irvinsegura.routeplanner.customers.domain.port.CustomerRepository;
import com.irvinsegura.routeplanner.customers.domain.port.LocationRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CustomerQueryService implements CustomerQueries {

    private final CustomerRepository customers;
    private final LocationRepository locations;

    CustomerQueryService(CustomerRepository customers, LocationRepository locations) {
        this.customers = customers;
        this.locations = locations;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, LocationDetails> locations(Collection<UUID> locationIds) {
        return details(locations.findByIds(locationIds));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, LocationDetails> activeLocations(Collection<UUID> locationIds) {
        return details(locations.active(locationIds));
    }

    private Map<UUID, LocationDetails> details(List<CustomerLocation> found) {
        Map<UUID, Customer> owners = customersById(found.stream().map(CustomerLocation::customerId).distinct().toList());
        Map<UUID, LocationDetails> details = new LinkedHashMap<>();
        for (CustomerLocation location : found) {
            Customer customer = owners.get(location.customerId());
            if (customer == null) {
                continue;
            }
            details.put(location.id(), new LocationDetails(location.id(), customer.id(), customer.code(),
                    customer.name(), location.label(), location.address().formatted(), location.point(),
                    location.geocodeStatus() == GeocodeStatus.CONFIRMED, location.serviceSeconds(),
                    location.requiredSkills(), location.windows().days(), location.accessNotes(), customer.phone(),
                    customer.email(), location.preferences().preferredDriverId(),
                    location.preferences().preferredWindow(), customer.language()));
        }
        return details;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, LocationRef> mainLocationsByCode(Collection<String> customerCodes) {
        Map<String, Customer> byCode = customers.findByCodes(customerCodes);
        Map<UUID, CustomerLocation> main = locations.mainLocations(byCode.values().stream().map(Customer::id).toList());
        Map<String, LocationRef> refs = new HashMap<>();
        byCode.forEach((code, customer) -> {
            CustomerLocation location = main.get(customer.id());
            if (location != null) {
                refs.put(code, new LocationRef(customer.id(), location.id(), code, customer.name()));
            }
        });
        return refs;
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.List<UUID> idsMatching(String text, int limit) {
        return customers.idsMatching(text, limit);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocationRef> activeLocation(UUID customerId, UUID locationId) {
        return customers.findById(customerId)
                .flatMap(customer -> locations.findById(locationId)
                        .filter(location -> location.customerId().equals(customerId))
                        .map(location -> new LocationRef(customerId, locationId, customer.code(), customer.name())));
    }

    // Archived customers too: an order planned last month still shows whose it was
    private Map<UUID, Customer> customersById(List<UUID> ids) {
        Map<UUID, Customer> found = new HashMap<>();
        customers.findByIdsIncludingArchived(ids).forEach(customer -> found.put(customer.id(), customer));
        return found;
    }
}
