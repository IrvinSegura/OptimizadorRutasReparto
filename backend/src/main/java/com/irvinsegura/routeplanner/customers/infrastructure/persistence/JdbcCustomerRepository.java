package com.irvinsegura.routeplanner.customers.infrastructure.persistence;

import com.irvinsegura.routeplanner.customers.domain.model.Customer;
import com.irvinsegura.routeplanner.customers.domain.port.CustomerRepository;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCustomerRepository implements CustomerRepository {

    private static final String COLUMNS = "id, code, name, contact_name, phone, email, language, created_at";

    private final JdbcClient jdbc;

    JdbcCustomerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Customer customer) {
        jdbc.sql("""
                        INSERT INTO customers (id, organization_id, code, name, contact_name, phone, email, language,
                            created_at, updated_at)
                        VALUES (:id, :organizationId, :code, :name, :contactName, :phone, :email, :language,
                            :createdAt, :createdAt)
                        """)
                .param("id", customer.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("code", customer.code())
                .param("name", customer.name())
                .param("contactName", customer.contactName())
                .param("phone", customer.phone())
                .param("email", customer.email())
                .param("language", customer.language())
                .param("createdAt", Timestamp.from(customer.createdAt()))
                .update();
    }

    @Override
    public void update(Customer customer) {
        jdbc.sql("""
                        UPDATE customers SET name = :name, contact_name = :contactName, phone = :phone, email = :email,
                            language = :language, updated_at = now()
                        WHERE id = :id
                        """)
                .param("id", customer.id())
                .param("name", customer.name())
                .param("contactName", customer.contactName())
                .param("phone", customer.phone())
                .param("email", customer.email())
                .param("language", customer.language())
                .update();
    }

    @Override
    public Optional<Customer> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM customers WHERE id = :id AND archived_at IS NULL")
                .param("id", id)
                .query(JdbcCustomerRepository::map)
                .optional();
    }

    @Override
    public List<Customer> findByIdsIncludingArchived(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT " + COLUMNS + " FROM customers WHERE id = ANY(:ids)")
                .param("ids", ids.toArray(UUID[]::new))
                .query(JdbcCustomerRepository::map)
                .list();
    }

    @Override
    public Map<String, Customer> findByCodes(Collection<String> codes) {
        if (codes.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("SELECT " + COLUMNS + " FROM customers WHERE code = ANY(:codes) AND archived_at IS NULL")
                .param("codes", codes.toArray(String[]::new))
                .query(JdbcCustomerRepository::map)
                .list()
                .stream()
                .collect(Collectors.toMap(Customer::code, Function.identity()));
    }

    @Override
    public List<UUID> idsMatching(String text, int limit) {
        String typed = text == null ? "" : text.strip();
        List<String> words = Arrays.stream(typed.split("\\s+"))
                .filter(word -> !word.isEmpty())
                .limit(MAX_SEARCH_WORDS)
                .toList();
        if (words.isEmpty()) {
            return List.of();
        }
        StringBuilder where = new StringBuilder("TRUE");
        Map<String, Object> params = new HashMap<>();
        for (int i = 0; i < words.size(); i++) {
            where.append(" AND (unaccent(name) ILIKE unaccent(:word%d) OR code ILIKE :word%d)".formatted(i, i));
            params.put("word" + i, "%" + escapeLike(words.get(i)) + "%");
        }
        return jdbc.sql("SELECT id FROM customers WHERE " + where + " ORDER BY code ILIKE :prefix DESC, name, id"
                        + " LIMIT :limit")
                .params(params)
                .param("prefix", escapeLike(typed) + "%")
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    @Override
    public PageResult<Customer> search(String text, int page, int size) {
        String typed = text == null ? "" : text.strip();
        // Every word has to be in the code or the name, accents aside: "super cum" finds "Súper Cumbres"
        List<String> words = Arrays.stream(typed.split("\\s+"))
                .filter(word -> !word.isEmpty())
                .limit(MAX_SEARCH_WORDS)
                .toList();
        StringBuilder where = new StringBuilder("archived_at IS NULL");
        Map<String, Object> params = new HashMap<>();
        for (int i = 0; i < words.size(); i++) {
            where.append(" AND (unaccent(name) ILIKE unaccent(:word%d) OR code ILIKE :word%d)".formatted(i, i));
            params.put("word" + i, "%" + escapeLike(words.get(i)) + "%");
        }
        long total = jdbc.sql("SELECT count(*) FROM customers WHERE " + where)
                .params(params)
                .query(Long.class)
                .single();
        // A code that starts with what was typed comes first, then by name
        List<Customer> items = jdbc.sql("SELECT " + COLUMNS + " FROM customers WHERE " + where + """
                         ORDER BY code ILIKE :prefix DESC, name, id
                        LIMIT :limit OFFSET :offset
                        """)
                .params(params)
                .param("prefix", escapeLike(typed) + "%")
                .param("limit", size)
                .param("offset", (long) page * size)
                .query(JdbcCustomerRepository::map)
                .list();
        return new PageResult<>(items, total, page, size);
    }

    @Override
    public void archive(UUID id, Instant at) {
        jdbc.sql("UPDATE customers SET archived_at = :at WHERE id = :id AND archived_at IS NULL")
                .param("id", id)
                .param("at", Timestamp.from(at))
                .update();
    }

    private static final String ARCHIVED = """
            SELECT c.id, c.code, c.name, c.archived_at,
                EXISTS (SELECT 1 FROM customers o WHERE o.code = c.code AND o.archived_at IS NULL) AS code_taken
            FROM customers c WHERE c.archived_at IS NOT NULL
            """;

    @Override
    public List<ArchivedCustomer> archived(int limit) {
        return jdbc.sql(ARCHIVED + "ORDER BY c.archived_at DESC, c.id LIMIT :limit")
                .param("limit", limit)
                .query(JdbcCustomerRepository::archivedCustomer)
                .list();
    }

    @Override
    public Optional<ArchivedCustomer> findArchived(UUID id) {
        return jdbc.sql(ARCHIVED + "AND c.id = :id")
                .param("id", id)
                .query(JdbcCustomerRepository::archivedCustomer)
                .optional();
    }

    @Override
    public void restore(UUID id) {
        jdbc.sql("""
                        UPDATE customers SET archived_at = NULL, updated_at = now()
                        WHERE id = :id AND archived_at IS NOT NULL
                        """)
                .param("id", id)
                .update();
    }

    private static ArchivedCustomer archivedCustomer(ResultSet rs, int row) throws SQLException {
        return new ArchivedCustomer(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getTimestamp("archived_at").toInstant(), rs.getBoolean("code_taken"));
    }

    private static final int MAX_SEARCH_WORDS = 5;

    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static Customer map(ResultSet rs, int row) throws SQLException {
        return new Customer(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getString("contact_name"), rs.getString("phone"), rs.getString("email"), rs.getString("language"),
                rs.getTimestamp("created_at").toInstant());
    }
}
