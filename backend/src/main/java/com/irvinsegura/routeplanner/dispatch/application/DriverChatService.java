package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DriverMessagePosted;
import com.irvinsegura.routeplanner.dispatch.domain.model.DriverMessage;
import com.irvinsegura.routeplanner.dispatch.domain.model.MessageAuthor;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.ThreadStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverMessageRepository;
import com.irvinsegura.routeplanner.dispatch.domain.port.DriverMessageRepository.DriverConversation;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.DateRange;
import com.irvinsegura.routeplanner.shared.domain.NotFoundException;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The general conversation between the office and each driver, one per driver and day: what does not belong to an
 * incident ("I'm running late to load", "call the store before going in"). The office reads and writes every
 * driver's; a driver only their own, today's.
 */
@Service
public class DriverChatService {

    /** How many days the inbox lists at once. */
    public static final int MAX_INBOX_DAYS = 31;

    private final DispatchRepository dispatch;
    private final DriverMessageRepository messageRepository;
    private final FleetQueries fleet;
    private final Organizations organizations;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    DriverChatService(DispatchRepository dispatch, DriverMessageRepository messageRepository, FleetQueries fleet,
            Organizations organizations, ApplicationEventPublisher events, Clock clock) {
        this.dispatch = dispatch;
        this.messageRepository = messageRepository;
        this.fleet = fleet;
        this.organizations = organizations;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @param author OFFICE or DRIVER
     */
    public record ChatMessageView(UUID id, String author, String body, Instant createdAt) {

        static ChatMessageView of(DriverMessage message) {
            return new ChatMessageView(message.id(), message.author().name(), message.body(), message.createdAt());
        }
    }

    /**
     * One driver's conversation of a day, oldest message first.
     *
     * @param vehicleName the truck of the driver's route that day; null if they had none
     */
    public record DriverChat(UUID driverId, String driverName, LocalDate serviceDate, String vehicleName,
            List<ChatMessageView> messages) {
    }

    /**
     * One conversation of the office's inbox.
     *
     * @param lastAuthor OFFICE or DRIVER
     * @param pending the driver wrote last: the office owes an answer
     */
    public record DriverChatInboxItem(UUID driverId, String driverName, LocalDate serviceDate, String vehicleName,
            int messages, String lastBody, String lastAuthor, Instant lastAt, boolean pending) {
    }

    // ---- Office

    @Transactional(readOnly = true)
    public DriverChat chat(UUID driverId, LocalDate date) {
        String name = driverName(driverId);
        return new DriverChat(driverId, name, date, vehicleOf(driverId, date),
                messageRepository.driverMessagesOf(driverId, date).stream().map(ChatMessageView::of).toList());
    }

    /**
     * Writes to the driver in today's conversation; the phone is told.
     *
     * @param messageId the client's id for the message, so sending it again does not repeat it
     */
    @Transactional
    public DriverChat postFromOffice(UUID driverId, UUID operatorId, UUID messageId, String body) {
        driverName(driverId);
        LocalDate today = today();
        post(driverId, today, MessageAuthor.OFFICE, operatorId, messageId, body);
        return chat(driverId, today);
    }

    /**
     * The conversations of those days with at least one message, the most recently moved first.
     */
    @Transactional(readOnly = true)
    public List<DriverChatInboxItem> between(LocalDate from, LocalDate to) {
        DateRange range = DateRange.of(from, to, MAX_INBOX_DAYS);
        return messageRepository.driverConversationsBetween(range.from(), range.to()).stream()
                .map(this::inboxItem)
                .sorted(Comparator.comparing(DriverChatInboxItem::lastAt).reversed())
                .toList();
    }

    // ---- Driver

    /** Today's conversation of the driver. */
    @Transactional(readOnly = true)
    public DriverChat today(UUID driverId) {
        return chat(driverId, today());
    }

    @Transactional
    public DriverChat postFromDriver(UUID driverId, UUID messageId, String body) {
        LocalDate today = today();
        post(driverId, today, MessageAuthor.DRIVER, driverId, messageId, body);
        return chat(driverId, today);
    }

    // ----

    private void post(UUID driverId, LocalDate date, MessageAuthor author, UUID authorId, UUID messageId,
            String body) {
        DriverMessage message = new DriverMessage(messageId, driverId, date, author, authorId, body, clock.instant());
        if (messageRepository.insertDriverMessage(message)) {
            events.publishEvent(new DriverMessagePosted(TenantContext.requireOrganizationId(), driverId, date,
                    author == MessageAuthor.OFFICE, message.body()));
        }
    }

    private DriverChatInboxItem inboxItem(DriverConversation conversation) {
        ThreadStatus thread = conversation.status();
        return new DriverChatInboxItem(conversation.driverId(),
                fleet.driver(conversation.driverId()).map(FleetQueries.DriverDetails::fullName).orElse("Chofer"),
                conversation.serviceDate(), vehicleOf(conversation.driverId(), conversation.serviceDate()),
                thread.messages(), thread.lastBody(), thread.lastAuthor().name(), thread.lastAt(),
                thread.lastAuthor() == MessageAuthor.DRIVER);
    }

    private String driverName(UUID driverId) {
        return fleet.driver(driverId).map(FleetQueries.DriverDetails::fullName)
                .orElseThrow(DriverNotFoundException::new);
    }

    private String vehicleOf(UUID driverId, LocalDate date) {
        return dispatch.routesOfDriver(driverId, date).stream().map(Route::vehicleName).findFirst().orElse(null);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(
                organizations.operatingSettings(TenantContext.requireOrganizationId()).timeZone()));
    }

    /** No active driver has that id. */
    public static final class DriverNotFoundException extends NotFoundException {

        public DriverNotFoundException() {
            super("DRIVER_NOT_FOUND", "Driver not found");
        }
    }
}
