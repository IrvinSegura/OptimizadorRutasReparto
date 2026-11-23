package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.notifications.DeliveryRatings;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.NoticeView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.RatingView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.StopNotices;
import com.irvinsegura.routeplanner.notifications.domain.model.DeliveryRating;
import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.Recipients;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What customers were told and what they answered, for the panel. The organization must be bound.
 */
@Service
public class NotificationQueryService implements DeliveryRatings {

    private final NotificationRepository notices;
    private final CustomerFeedbackRepository feedback;
    private final DispatchQueries dispatch;

    NotificationQueryService(NotificationRepository notices, CustomerFeedbackRepository feedback,
            DispatchQueries dispatch) {
        this.notices = notices;
        this.feedback = feedback;
        this.dispatch = dispatch;
    }

    @Transactional(readOnly = true)
    public StopNotices ofStop(UUID stopId) {
        Map<UUID, String> names = new HashMap<>();
        dispatch.routeOfStop(stopId).ifPresent(route -> route.stops()
                .forEach(stop -> names.put(stop.id(), stop.customerName())));
        return new StopNotices(notices.ofStop(stopId).stream().map(notice -> view(notice, names)).toList(),
                feedback.ratingOf(stopId).map(rating -> view(rating, names)).orElse(null));
    }

    @Transactional(readOnly = true)
    public List<NoticeView> onDay(LocalDate date) {
        Map<UUID, String> names = customerNames(date);
        return notices.onDay(date).stream().map(notice -> view(notice, names)).toList();
    }

    @Transactional(readOnly = true)
    public List<RatingView> ratingsOn(LocalDate date) {
        Map<UUID, String> names = customerNames(date);
        return feedback.ratingsOn(date).stream().map(rating -> view(rating, names)).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Rating> ratingsBetween(LocalDate from, LocalDate to) {
        return feedback.ratingsBetween(from, to).stream()
                .map(rating -> new Rating(rating.stopId(), rating.routeId(), rating.serviceDate(), rating.score()))
                .toList();
    }

    private Map<UUID, String> customerNames(LocalDate date) {
        Map<UUID, String> names = new HashMap<>();
        dispatch.routesOn(date).forEach(route -> route.stops()
                .forEach(stop -> names.put(stop.id(), stop.customerName())));
        return names;
    }

    private static NoticeView view(Notice notice, Map<UUID, String> names) {
        return new NoticeView(notice.id(), notice.stopId(), notice.routeId(), notice.serviceDate(),
                names.get(notice.stopId()), notice.kind(), notice.channel().name(),
                Recipients.masked(notice.channel(), notice.recipient()), notice.status().name(), notice.attempts(),
                notice.lastError(), notice.createdAt(), notice.sentAt(), notice.subject(), notice.body(),
                notice.templateName(), templateValues(notice));
    }

    private static Map<String, String> templateValues(Notice notice) {
        List<String> names = notice.kind().parameters();
        List<String> values = notice.templateParameters();
        Map<String, String> named = new LinkedHashMap<>();
        for (int i = 0; i < values.size(); i++) {
            named.put(i < names.size() ? names.get(i) : String.valueOf(i + 1), values.get(i));
        }
        return named;
    }

    private static RatingView view(DeliveryRating rating, Map<UUID, String> names) {
        return new RatingView(rating.stopId(), rating.routeId(), rating.serviceDate(), names.get(rating.stopId()),
                rating.score(), rating.comment(), rating.createdAt());
    }
}
