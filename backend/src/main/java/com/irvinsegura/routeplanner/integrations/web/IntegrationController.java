package com.irvinsegura.routeplanner.integrations.web;

import com.irvinsegura.routeplanner.integrations.application.ApiKeyService;
import com.irvinsegura.routeplanner.integrations.application.ApiKeyService.ApiKeyView;
import com.irvinsegura.routeplanner.integrations.application.ApiKeyService.IssuedKey;
import com.irvinsegura.routeplanner.integrations.application.WebhookService;
import com.irvinsegura.routeplanner.integrations.application.WebhookService.CreatedWebhook;
import com.irvinsegura.routeplanner.integrations.application.WebhookService.DeliveryView;
import com.irvinsegura.routeplanner.integrations.application.WebhookService.WebhookView;
import com.irvinsegura.routeplanner.shared.domain.PageResult;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API keys and webhooks, for the organization's owners and admins. Secrets appear only in the answer that makes
 * them.
 */
@RestController
@Validated
@Tag(name = "Integrations")
@SecurityRequirement(name = "bearerAuth")
class IntegrationController {

    private final ApiKeyService apiKeys;
    private final WebhookService webhooks;

    IntegrationController(ApiKeyService apiKeys, WebhookService webhooks) {
        this.apiKeys = apiKeys;
        this.webhooks = webhooks;
    }

    @GetMapping("/api/v1/integrations/api-keys")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "The organization's API keys, active first; only their first characters")
    List<ApiKeyView> apiKeys() {
        return apiKeys.list();
    }

    @PostMapping("/api/v1/integrations/api-keys")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Make an API key; the whole key is in this answer only",
            description = "Scopes: orders:read, orders:write, routes:read. Send the key in the X-Api-Key header")
    IssuedKey createApiKey(@Valid @RequestBody ApiKeyRequest request, @AuthenticationPrincipal Jwt jwt) {
        return apiKeys.create(request.name(), request.scopes(), UUID.fromString(jwt.getSubject()));
    }

    @DeleteMapping("/api/v1/integrations/api-keys/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Revoke an API key: it stops working at once and stays listed")
    void revokeApiKey(@PathVariable UUID id) {
        apiKeys.revoke(id);
    }

    @GetMapping("/api/v1/integrations/webhooks")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "The organization's webhooks with the last thing sent to each")
    List<WebhookView> webhooks() {
        return webhooks.list();
    }

    @PostMapping("/api/v1/integrations/webhooks")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a webhook; its signing secret is in this answer only",
            description = "Events: order.delivered, order.failed, route.started, route.completed, "
                    + "stop.running_late. Each post carries X-Webhook-Id, X-Webhook-Event and X-Webhook-Signature "
                    + "(t=<unix seconds>,v1=<hex HMAC-SHA256 of \"<t>.<body>\" with the secret>)")
    CreatedWebhook createWebhook(@Valid @RequestBody WebhookRequest request, @AuthenticationPrincipal Jwt jwt) {
        return webhooks.create(request.url(), request.description(), request.events(),
                UUID.fromString(jwt.getSubject()));
    }

    @PutMapping("/api/v1/integrations/webhooks/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Change a webhook; switching it off fails what it had pending")
    WebhookView updateWebhook(@PathVariable UUID id, @Valid @RequestBody WebhookRequest request) {
        return webhooks.update(id, request.url(), request.description(), request.events(),
                request.active() == null || request.active());
    }

    @DeleteMapping("/api/v1/integrations/webhooks/{id}")
    @PreAuthorize(AccessRules.ADMINISTER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove a webhook and its history")
    void deleteWebhook(@PathVariable UUID id) {
        webhooks.delete(id);
    }

    @PostMapping("/api/v1/integrations/webhooks/{id}/secret")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "A new signing secret, used from now on; it is in this answer only")
    SecretView rotateSecret(@PathVariable UUID id) {
        return new SecretView(webhooks.rotateSecret(id));
    }

    @PostMapping("/api/v1/integrations/webhooks/{id}/test")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Send a ping now and see what the endpoint answered")
    DeliveryView test(@PathVariable UUID id) {
        return webhooks.test(id);
    }

    @GetMapping("/api/v1/integrations/webhooks/{id}/deliveries")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "What was sent to a webhook, newest first, kept for 30 days")
    PageResult<DeliveryView> deliveries(@PathVariable UUID id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return webhooks.deliveries(id, page, size);
    }

    @PostMapping("/api/v1/integrations/webhooks/deliveries/{deliveryId}/retry")
    @PreAuthorize(AccessRules.ADMINISTER)
    @Operation(summary = "Send a delivery once more, now")
    DeliveryView retry(@PathVariable UUID deliveryId) {
        return webhooks.retry(deliveryId);
    }

    record ApiKeyRequest(@NotBlank @Size(max = 60) String name, @NotEmpty @Size(max = 10) List<String> scopes) {
    }

    /** @param active null keeps it on */
    record WebhookRequest(@NotNull @Size(max = 500) String url, @Size(max = 120) String description,
            @NotEmpty @Size(max = 10) List<String> events, Boolean active) {
    }

    record SecretView(String secret) {
    }
}
