package com.irvinsegura.routeplanner.customers.domain.port;

import com.irvinsegura.routeplanner.customers.domain.model.Customer;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Customers of the bound organization. Archived ones are hidden from every method here.
 */
public interface CustomerRepository {

    void insert(Customer customer);

    void update(Customer customer);

    Optional<Customer> findById(UUID id);

    /** Customers by id, archived ones included. */
    java.util.List<Customer> findByIdsIncludingArchived(Collection<UUID> ids);

    /** Active customers by code. */
    Map<String, Customer> findByCodes(Collection<String> codes);

    /**
     * Customers whose name or code contains the text, by name.
     */
    PageResult<Customer> search(String text, int page, int size);

    /** Like {@link #search} but archived customers too, ids only. */
    java.util.List<UUID> idsMatching(String text, int limit);

    void archive(UUID id, Instant at);

    /**
     * An archived customer.
     *
     * @param codeTaken an active customer has its code now, so it cannot come back as it is
     */
    record ArchivedCustomer(UUID id, String code, String name, Instant archivedAt, boolean codeTaken) {
    }

    /** The latest archived first. */
    java.util.List<ArchivedCustomer> archived(int limit);

    Optional<ArchivedCustomer> findArchived(UUID id);

    void restore(UUID id);
}
