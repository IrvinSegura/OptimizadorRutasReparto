package com.irvinsegura.routeplanner.customers.application;

import com.irvinsegura.routeplanner.customers.domain.model.CustomerLocation;
import com.irvinsegura.routeplanner.customers.domain.model.LocationsAwaitingGeocoding;
import com.irvinsegura.routeplanner.customers.domain.port.LocationRepository;
import com.irvinsegura.routeplanner.geo.GeocodingService;
import com.irvinsegura.routeplanner.geo.GeocodingService.AddressQuery;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.util.Optional;
import java.util.UUID;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Geocodes new addresses in the background once they are saved. Each location is read and written in its own short
 * transaction, never holding a connection while the provider answers. A precise result confirms the location; an
 * imprecise one stays in review with the point as a suggestion.
 */
@Component
class LocationGeocodingListener {

    private final LocationRepository locations;
    private final GeocodingService geocoding;
    private final TransactionTemplate transactions;

    LocationGeocodingListener(LocationRepository locations, GeocodingService geocoding,
            PlatformTransactionManager transactionManager) {
        this.locations = locations;
        this.geocoding = geocoding;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Async
    @TransactionalEventListener
    void on(LocationsAwaitingGeocoding event) {
        // The organization is bound before each transaction starts, so row-level security sees its rows
        TenantContext.runAs(event.organizationId(), () -> event.locationIds().forEach(this::geocode));
    }

    private void geocode(UUID locationId) {
        Optional<CustomerLocation> pending = transactions.execute(status -> locations.findById(locationId)
                .filter(CustomerLocation::needsGeocoding));
        if (pending == null || pending.isEmpty()) {
            return;
        }
        CustomerLocation location = pending.get();
        geocoding.geocode(new AddressQuery(location.address().line(), location.address().neighborhood(),
                        location.address().postalCode(), location.address().city(), location.address().state()))
                .ifPresent(result -> transactions.executeWithoutResult(status ->
                        // Someone may have placed it by hand meanwhile: theirs wins
                        locations.findById(locationId)
                                .filter(CustomerLocation::needsGeocoding)
                                .ifPresent(current -> locations.update(
                                        current.geocoded(result.point(), result.confidence(), result.precise())))));
    }
}
