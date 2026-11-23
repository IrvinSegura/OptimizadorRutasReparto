package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.notifications.application.NotificationViews.ReplyView;
import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.model.DispatchAlert;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeChannel;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.AlreadyRepliedException;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.CustomerRequestNotFoundException;
import com.irvinsegura.routeplanner.notifications.domain.port.AlertRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The office answers what a customer asked or reported from the tracking page: the answer reaches the customer by
 * WhatsApp or email, shows on their page, and the alert counts as seen. The organization must be bound.
 */
@Service
public class RequestReplyService {

    private final CustomerFeedbackRepository feedback;
    private final AlertRepository alerts;
    private final CustomerNoticeService notices;
    private final Clock clock;

    RequestReplyService(CustomerFeedbackRepository feedback, AlertRepository alerts, CustomerNoticeService notices,
            Clock clock) {
        this.feedback = feedback;
        this.alerts = alerts;
        this.notices = notices;
        this.clock = clock;
    }

    @Transactional
    public ReplyView reply(UUID requestId, UUID operatorId, String text) {
        CustomerRequest request = feedback.findRequest(requestId).orElseThrow(CustomerRequestNotFoundException::new);
        CustomerRequest replied = request.repliedWith(text, operatorId, clock.instant());
        // Two operators answering at once: the first one wins
        if (!feedback.saveReply(replied)) {
            throw new AlreadyRepliedException();
        }
        alerts.acknowledgeByKey(DispatchAlert.REQUEST_KEY + requestId, operatorId, replied.repliedAt());
        return new ReplyView(requestId, replied.reply(), replied.repliedAt(),
                notices.queueReply(replied).stream().map(NoticeChannel::name).toList());
    }
}
