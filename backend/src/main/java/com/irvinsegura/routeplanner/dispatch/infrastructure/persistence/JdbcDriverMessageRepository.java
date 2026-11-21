package com.irvinsegura.routeplanner.dispatch.infrastructure.persistence;

import static com.irvinsegura.routeplanner.dispatch.infrastructure.persistence.JdbcValues.instant;

import com.irvinsegura.routeplanner.dispatch.domain.model.DriverMessage;
import com.irvinsegura.routeplanner.dispatch.domain.model.MessageAuthor;
import com.irvinsegura.routeplanner.dispatch.domain.model.ThreadStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverMessageRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The office's chat with each driver in {@code driver_messages}.
 */
@Repository
class JdbcDriverMessageRepository implements DriverMessageRepository {

    private final JdbcClient jdbc;

    JdbcDriverMessageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertDriverMessage(DriverMessage message) {
        return jdbc.sql("""
                        INSERT INTO driver_messages (id, organization_id, driver_id, service_date, author, author_id,
                            body, created_at)
                        VALUES (:id, :organizationId, :driverId, :serviceDate, :author, :authorId, :body, :createdAt)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .param("id", message.id())
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("driverId", message.driverId())
                .param("serviceDate", message.serviceDate())
                .param("author", message.author().name())
                .param("authorId", message.authorId())
                .param("body", message.body())
                .param("createdAt", Timestamp.from(message.createdAt()))
                .update() == 1;
    }

    @Override
    public List<DriverMessage> driverMessagesOf(UUID driverId, LocalDate date) {
        return jdbc.sql("""
                        SELECT id, driver_id, service_date, author, author_id, body, created_at FROM driver_messages
                        WHERE driver_id = :driverId AND service_date = :date ORDER BY created_at, id
                        """)
                .param("driverId", driverId)
                .param("date", date)
                .query((rs, row) -> new DriverMessage(rs.getObject("id", UUID.class),
                        rs.getObject("driver_id", UUID.class), rs.getObject("service_date", LocalDate.class),
                        MessageAuthor.valueOf(rs.getString("author")), rs.getObject("author_id", UUID.class),
                        rs.getString("body"), instant(rs, "created_at")))
                .list();
    }

    @Override
    public List<DriverConversation> driverConversationsBetween(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT driver_id, service_date, count(*) AS messages,
                            (array_agg(author ORDER BY created_at DESC, id DESC))[1] AS last_author,
                            (array_agg(body ORDER BY created_at DESC, id DESC))[1] AS last_body,
                            max(created_at) AS last_at
                        FROM driver_messages WHERE service_date BETWEEN :from AND :to
                        GROUP BY driver_id, service_date
                        """)
                .param("from", from)
                .param("to", to)
                .query((rs, row) -> new DriverConversation(rs.getObject("driver_id", UUID.class),
                        rs.getObject("service_date", LocalDate.class), new ThreadStatus(rs.getInt("messages"),
                                MessageAuthor.valueOf(rs.getString("last_author")), rs.getString("last_body"),
                                instant(rs, "last_at"))))
                .list();
    }
}
