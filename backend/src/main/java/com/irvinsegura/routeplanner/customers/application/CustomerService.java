package com.irvinsegura.routeplanner.customers.application;

import com.irvinsegura.routeplanner.customers.application.CustomerViews.CustomerSummary;
import com.irvinsegura.routeplanner.customers.application.CustomerViews.CustomerView;
import com.irvinsegura.routeplanner.customers.application.CustomerViews.LocationView;
import com.irvinsegura.routeplanner.customers.application.CustomerViews.ReviewItem;
import com.irvinsegura.routeplanner.customers.domain.model.Address;
import com.irvinsegura.routeplanner.customers.domain.model.Customer;
import com.irvinsegura.routeplanner.customers.domain.model.CustomerLocation;
import com.irvinsegura.routeplanner.customers.domain.model.CustomerNotFoundException;
import com.irvinsegura.routeplanner.customers.domain.model.DeliveryPreferences;
import com.irvinsegura.routeplanner.customers.domain.model.DuplicateCustomerCodeException;
import com.irvinsegura.routeplanner.customers.domain.model.InvalidCustomerException;
import com.irvinsegura.routeplanner.customers.domain.model.LocationNotFoundException;
import com.irvinsegura.routeplanner.customers.domain.model.LocationsAwaitingGeocoding;
import com.irvinsegura.routeplanner.customers.domain.model.WeeklyWindows;
import com.irvinsegura.routeplanner.customers.domain.port.CustomerRepository;
import com.irvinsegura.routeplanner.customers.domain.port.CustomerRepository.ArchivedCustomer;
import com.irvinsegura.routeplanner.customers.domain.port.LocationRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customers and their locations in the bound organization.
 */
@Service
public class CustomerService {

    private final CustomerRepository customers;
    private final LocationRepository locations;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    CustomerService(CustomerRepository customers, LocationRepository locations, ApplicationEventPublisher events,
            Clock clock) {
        this.customers = customers;
        this.locations = locations;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public CustomerView create(CustomerCommand customerCommand, LocationCommand locationCommand) {
        if (!customers.findByCodes(List.of(customerCommand.code().strip())).isEmpty()) {
            throw new DuplicateCustomerCodeException(customerCommand.code().strip());
        }
        Customer customer = new Customer(Ids.newId(), customerCommand.code(), customerCommand.name(),
                customerCommand.contactName(), customerCommand.phone(), customerCommand.email(),
                customerCommand.language(), clock.instant());
        CustomerLocation location = locationCommand.toNewLocation(Ids.newId(), customer.id());
        customers.insert(customer);
        locations.insert(location);
        geocodeLater(List.of(location));
        return CustomerView.of(customer, List.of(location));
    }

    @Transactional(readOnly = true)
    public CustomerView get(UUID id) {
        Customer customer = customers.findById(id).orElseThrow(CustomerNotFoundException::new);
        return CustomerView.of(customer, locations.findByCustomer(id));
    }

    @Transactional(readOnly = true)
    public PageResult<CustomerSummary> search(String text, int page, int size) {
        PageResult<Customer> found = customers.search(text, page, size);
        Map<UUID, CustomerLocation> main = locations.mainLocations(found.items().stream().map(Customer::id).toList());
        return found.map(customer -> new CustomerSummary(customer.id(), customer.code(), customer.name(),
                customer.phone(), main.containsKey(customer.id()) ? LocationView.of(main.get(customer.id())) : null));
    }

    /**
     * New contact details. The code stays: it is how the ERP and imports find the customer.
     */
    @Transactional
    public CustomerView update(UUID id, CustomerCommand command) {
        Customer customer = customers.findById(id).orElseThrow(CustomerNotFoundException::new);
        if (!customer.code().equals(command.code().strip())) {
            throw new InvalidCustomerException("The customer code cannot change");
        }
        Customer updated = customer.withDetails(command.name(), command.contactName(), command.phone(),
                command.email(), command.language());
        customers.update(updated);
        return CustomerView.of(updated, locations.findByCustomer(id));
    }

    /**
     * Hides the customer from lists and new orders; plans and orders that mention it keep their history.
     */
    @Transactional
    public void archive(UUID id) {
        customers.findById(id).orElseThrow(CustomerNotFoundException::new);
        customers.archive(id, clock.instant());
    }

    /** The most the archive list shows. */
    public static final int MAX_ARCHIVED = 200;

    @Transactional(readOnly = true)
    public List<ArchivedCustomer> archived() {
        return customers.archived(MAX_ARCHIVED);
    }

    /**
     * Brings an archived customer back with its places, unless an active customer has its code now.
     */
    @Transactional
    public void restore(UUID id) {
        ArchivedCustomer archived = customers.findArchived(id).orElseThrow(CustomerNotFoundException::new);
        if (archived.codeTaken()) {
            throw new DuplicateCustomerCodeException(archived.code());
        }
        customers.restore(id);
    }

    @Transactional
    public LocationView addLocation(UUID customerId, LocationCommand command) {
        customers.findById(customerId).orElseThrow(CustomerNotFoundException::new);
        CustomerLocation location = command.toNewLocation(Ids.newId(), customerId);
        locations.insert(location);
        geocodeLater(List.of(location));
        return LocationView.of(location);
    }

    @Transactional
    public LocationView updateLocation(UUID customerId, UUID locationId, LocationCommand command) {
        CustomerLocation location = ownLocation(customerId, locationId);
        CustomerLocation edited = command.applyTo(location);
        locations.update(edited);
        geocodeLater(List.of(edited));
        return LocationView.of(edited);
    }

    @Transactional
    public void archiveLocation(UUID customerId, UUID locationId) {
        ownLocation(customerId, locationId);
        if (locations.findByCustomer(customerId).size() == 1) {
            throw new InvalidCustomerException("A customer keeps at least one location; archive the customer instead");
        }
        locations.archive(locationId, clock.instant());
    }

    @Transactional(readOnly = true)
    public ReviewQueue reviewQueue(int limit) {
        List<CustomerLocation> pending = locations.needingReview(limit);
        Map<UUID, Customer> owners = pending.stream()
                .map(CustomerLocation::customerId)
                .distinct()
                .map(customers::findById)
                .flatMap(java.util.Optional::stream)
                .collect(Collectors.toMap(Customer::id, Function.identity()));
        List<ReviewItem> items = pending.stream()
                .filter(location -> owners.containsKey(location.customerId()))
                .map(location -> new ReviewItem(owners.get(location.customerId()).code(),
                        owners.get(location.customerId()).name(), LocationView.of(location)))
                .toList();
        return new ReviewQueue(locations.countNeedingReview(), items);
    }

    /**
     * A person put the pin where the store really is: the point is confirmed.
     */
    @Transactional
    public LocationView placeOnMap(UUID locationId, double latitude, double longitude) {
        CustomerLocation location = locations.findById(locationId).orElseThrow(LocationNotFoundException::new);
        CustomerLocation placed = location.placedAt(new GeoPoint(latitude, longitude));
        locations.update(placed);
        return LocationView.of(placed);
    }

    /**
     * Only how long a visit takes there, for instance what past visits show; plans made from now on use it.
     */
    @Transactional
    public LocationView setServiceTime(UUID locationId, int minutes) {
        CustomerLocation location = locations.findById(locationId).orElseThrow(LocationNotFoundException::new);
        CustomerLocation changed = location.withServiceSeconds(minutes * 60);
        locations.update(changed);
        return LocationView.of(changed);
    }

    private CustomerLocation ownLocation(UUID customerId, UUID locationId) {
        CustomerLocation location = locations.findById(locationId).orElseThrow(LocationNotFoundException::new);
        if (!location.customerId().equals(customerId)) {
            throw new LocationNotFoundException();
        }
        return location;
    }

    void geocodeLater(List<CustomerLocation> saved) {
        List<UUID> pending = saved.stream().filter(CustomerLocation::needsGeocoding).map(CustomerLocation::id).toList();
        if (!pending.isEmpty()) {
            events.publishEvent(new LocationsAwaitingGeocoding(TenantContext.requireOrganizationId(), pending));
        }
    }

    public record ReviewQueue(int total, List<ReviewItem> items) {
    }

    /**
     * @param language {@code es} or {@code en}; null for Spanish on a new customer, or to keep it on a change
     */
    public record CustomerCommand(String code, String name, String contactName, String phone, String email,
            String language) {

        public CustomerCommand(String code, String name, String contactName, String phone, String email) {
            this(code, name, contactName, phone, email, null);
        }
    }

    /**
     * @param latitude with {@code longitude}, the point; both null to geocode the address
     * @param serviceMinutes null for the default of 10 minutes
     * @param windows the hours on each day; days left out receive at any time
     * @param preferredDriverId the driver the place would rather see, null for anyone
     * @param preferredWindow the hours it would rather receive, null for any time
     */
    public record LocationCommand(
            String label,
            String addressLine,
            String neighborhood,
            String postalCode,
            String city,
            String state,
            Double latitude,
            Double longitude,
            Integer serviceMinutes,
            String accessNotes,
            Set<VehicleSkill> requiredSkills,
            Map<DayOfWeek, List<TimeWindow>> windows,
            UUID preferredDriverId,
            TimeWindow preferredWindow) {

        CustomerLocation toNewLocation(UUID id, UUID customerId) {
            return CustomerLocation.create(id, customerId, label, address(), point(), serviceSeconds(), accessNotes,
                    skills(), weeklyWindows()).withPreferences(preferences());
        }

        CustomerLocation applyTo(CustomerLocation location) {
            return location.edited(label, address(), point(), serviceSeconds(), accessNotes, skills(),
                    weeklyWindows()).withPreferences(preferences());
        }

        private DeliveryPreferences preferences() {
            return new DeliveryPreferences(preferredDriverId, preferredWindow);
        }

        private Address address() {
            return new Address(addressLine, neighborhood, postalCode, city, state);
        }

        private GeoPoint point() {
            if ((latitude == null) != (longitude == null)) {
                throw new InvalidCustomerException("Give both latitude and longitude, or neither");
            }
            return latitude == null ? null : new GeoPoint(latitude, longitude);
        }

        private int serviceSeconds() {
            return serviceMinutes == null ? CustomerLocation.DEFAULT_SERVICE_SECONDS : serviceMinutes * 60;
        }

        private Set<VehicleSkill> skills() {
            return requiredSkills == null ? Set.of() : requiredSkills;
        }

        private WeeklyWindows weeklyWindows() {
            return windows == null ? WeeklyWindows.none() : new WeeklyWindows(windows);
        }
    }
}
