package com.irvinsegura.routeplanner.dispatch.domain.port;

import com.irvinsegura.routeplanner.dispatch.domain.model.DriverMessage;
import com.irvinsegura.routeplanner.dispatch.domain.model.ThreadStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The bound organization's chat between the office and each driver, by day.
 */
public interface DriverMessageRepository {

    /**
     * @return false if a message with that id exists already
     */
    boolean insertDriverMessage(DriverMessage message);

    /** A driver's conversation of a day, oldest first. */
    List<DriverMessage> driverMessagesOf(UUID driverId, LocalDate date);

    /** Every driver's conversation of those days that has messages. */
    List<DriverConversation> driverConversationsBetween(LocalDate from, LocalDate to);

    record DriverConversation(UUID driverId, LocalDate serviceDate, ThreadStatus status) {
    }
}
