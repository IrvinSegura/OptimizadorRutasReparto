package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.notifications.application.NotificationViews.CustomerRequestView;
import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.model.DispatchAlert;
import com.irvinsegura.routeplanner.notifications.domain.port.AlertRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.shared.domain.DateRange;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What customers asked or reported from their tracking pages over several days, for the office's inbox. The
 * organization must be bound.
 */
@Service
public class CustomerRequestInboxService {

    /** How many days the inbox lists at once. */
    public static final int MAX_INBOX_DAYS = 31;

    private final CustomerFeedbackRepository feedback;
    private final AlertRepository alerts;

    CustomerRequestInboxService(CustomerFeedbackRepository feedback, AlertRepository alerts) {
        this.feedback = feedback;
        this.alerts = alerts;
    }

    /** The requests about the deliveries of those days, newest first. */
    @Transactional(readOnly = true)
    public List<CustomerRequestView> between(LocalDate from, LocalDate to) {
        DateRange range = DateRange.of(from, to, MAX_INBOX_DAYS);
        List<CustomerRequest> requests = feedback.requestsBetween(range.from(), range.to());
        Map<String, DispatchAlert> raised = alerts.byKeys(requests.stream().map(CustomerRequestInboxService::keyOf)
                .toList());
        return requests.stream().map(request -> CustomerRequestView.of(request, raised.get(keyOf(request)))).toList();
    }

    private static String keyOf(CustomerRequest request) {
        return DispatchAlert.REQUEST_KEY + request.id();
    }
}
