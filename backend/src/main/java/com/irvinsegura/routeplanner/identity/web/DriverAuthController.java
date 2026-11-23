package com.irvinsegura.routeplanner.identity.web;

import com.irvinsegura.routeplanner.identity.application.DriverDeviceService;
import com.irvinsegura.routeplanner.identity.application.DriverDeviceService.Activation;
import com.irvinsegura.routeplanner.identity.application.DriverDeviceService.DeviceView;
import com.irvinsegura.routeplanner.identity.application.DriverDeviceService.DriverSession;
import com.irvinsegura.routeplanner.shared.web.AccessRules;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Drivers' phones: the dispatcher hands out an activation link, the phone sets a PIN with it and signs in with the
 * PIN afterwards.
 */
@RestController
@Tag(name = "Driver devices")
class DriverAuthController {

    private final DriverDeviceService devices;

    DriverAuthController(DriverDeviceService devices) {
        this.devices = devices;
    }

    @PostMapping("/api/v1/drivers/{driverId}/devices/activation")
    @PreAuthorize(AccessRules.PLAN)
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "A one-time link for the driver to activate a phone; earlier unused links stop working")
    Activation startActivation(@PathVariable UUID driverId, @AuthenticationPrincipal Jwt jwt) {
        return devices.startActivation(driverId, UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/api/v1/drivers/{driverId}/devices")
    @PreAuthorize(AccessRules.PLAN)
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "The driver's activated phones, newest first")
    List<DeviceView> devices(@PathVariable UUID driverId) {
        return devices.devicesOf(driverId);
    }

    @DeleteMapping("/api/v1/drivers/{driverId}/devices/{deviceId}")
    @PreAuthorize(AccessRules.PLAN)
    @SecurityRequirement(name = "bearerAuth")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Revoke a phone (lost, replaced, or the driver left): it is signed out at once")
    void revoke(@PathVariable UUID driverId, @PathVariable UUID deviceId) {
        devices.revoke(driverId, deviceId);
    }

    @PostMapping("/api/v1/auth/driver/activation")
    @Operation(summary = "Activate a phone with the link's token and choose the PIN")
    DriverSession activate(@Valid @RequestBody ActivationRequest request) {
        return devices.activate(request.token(), request.pin(), request.deviceName());
    }

    @PostMapping("/api/v1/auth/driver/login")
    @Operation(summary = "Sign in on an activated phone with its device secret and the PIN")
    DriverSession login(@Valid @RequestBody LoginRequest request) {
        return devices.signIn(request.organizationId(), request.deviceId(), request.deviceSecret(), request.pin());
    }

    record ActivationRequest(
            @NotBlank @Size(max = 120) String token,
            @NotBlank @Size(max = 8) String pin,
            @Size(max = 200) String deviceName) {

        @Override
        public String toString() {
            return "ActivationRequest[deviceName=%s]".formatted(deviceName);
        }
    }

    record LoginRequest(
            @NotNull UUID organizationId,
            @NotNull UUID deviceId,
            @NotBlank @Size(max = 64) String deviceSecret,
            @NotBlank @Size(max = 8) String pin) {

        @Override
        public String toString() {
            return "LoginRequest[deviceId=%s]".formatted(deviceId);
        }
    }
}
