package com.irvinsegura.routeplanner.notifications.web;

import com.irvinsegura.routeplanner.notifications.application.NotificationQueryService;
import com.irvinsegura.routeplanner.notifications.application.NotificationSettingsService;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.NoticeView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.RatingView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.SettingsView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.StopNotices;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.WhatsAppView;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTemplate;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationSettings;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * What customers are told, through which channels, and how it went.
 */
@RestController
@Tag(name = "Notifications")
@SecurityRequirement(name = "bearerAuth")
class NotificationController {

    private final NotificationSettingsService settings;
    private final NotificationQueryService queries;

    NotificationController(NotificationSettingsService settings, NotificationQueryService queries) {
        this.settings = settings;
        this.queries = queries;
    }

    @GetMapping("/api/v1/notifications/settings")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Templates of each kind of notice, email settings and the connected WhatsApp number")
    SettingsView settings() {
        return settings.view();
    }

    @PutMapping("/api/v1/notifications/settings")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Change email settings and the templates sent; kinds left out keep what they had")
    SettingsView change(@Valid @RequestBody SettingsRequest request) {
        List<NoticeTemplate> templates = request.templates().stream()
                .map(template -> new NoticeTemplate(template.kind(), template.language(), template.enabled(),
                        template.whatsappTemplate(), template.whatsappLanguage(), template.emailSubject(),
                        template.emailBody()))
                .toList();
        return settings.change(new NotificationSettings(request.emailEnabled(), request.replyTo(),
                request.alertWhatsapp(), request.alertEmail()), templates);
    }

    @PutMapping("/api/v1/notifications/whatsapp")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Connect a WhatsApp Business number, or change it",
            description = "Blank secrets keep the saved ones. The answer has the webhook URL and verify token to "
                    + "paste into Meta's webhook settings; the secrets are never returned")
    WhatsAppView connect(@Valid @RequestBody WhatsAppRequest request) {
        return settings.connectWhatsApp(new WhatsAppChannel.Settings(request.phoneNumberId(),
                request.displayPhoneNumber(), request.accessToken(), request.appSecret(), request.enabled()));
    }

    @DeleteMapping("/api/v1/notifications/whatsapp")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Disconnect the WhatsApp number; its webhook URL stops working")
    void disconnect() {
        settings.disconnectWhatsApp();
    }

    @GetMapping("/api/v1/notifications")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Every notice of a day, oldest first")
    List<NoticeView> day(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return queries.onDay(date);
    }

    @GetMapping("/api/v1/notifications/stops/{stopId}")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "What a customer was told about a stop, and their rating")
    StopNotices stop(@PathVariable UUID stopId) {
        return queries.ofStop(stopId);
    }

    @GetMapping("/api/v1/ratings")
    @PreAuthorize(AccessRules.VIEW)
    @Operation(summary = "Ratings customers gave the deliveries of a day, newest first")
    List<RatingView> ratings(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return queries.ratingsOn(date);
    }

    /**
     * @param alertWhatsapp a dispatcher's number that gets every alert; blank for none. {@code alertEmail} the same
     */
    record SettingsRequest(boolean emailEnabled, @Size(max = 254) String replyTo, @Size(max = 20) String alertWhatsapp,
            @Size(max = 254) String alertEmail,
            @NotNull @Size(max = 30) List<@NotNull @Valid TemplateRequest> templates) {
    }

    /**
     * @param language null for Spanish
     */
    record TemplateRequest(@NotNull NoticeKind kind, @Size(max = 2) String language, boolean enabled, @NotNull @Size(max = 512) String whatsappTemplate,
            @NotNull @Size(max = 16) String whatsappLanguage,
            @NotNull @Size(max = NoticeTemplate.MAX_SUBJECT) String emailSubject,
            @NotNull @Size(max = NoticeTemplate.MAX_BODY) String emailBody) {
    }

    /**
     * @param accessToken blank keeps the saved one
     * @param appSecret blank keeps the saved one
     */
    record WhatsAppRequest(@NotNull @Size(max = 30) String phoneNumberId, @Size(max = 32) String displayPhoneNumber,
            @Size(max = 2048) String accessToken, @Size(max = 256) String appSecret, boolean enabled) {

        @Override
        public String toString() {
            return "WhatsAppRequest[phoneNumberId=" + phoneNumberId + ", enabled=" + enabled + "]";
        }
    }
}
