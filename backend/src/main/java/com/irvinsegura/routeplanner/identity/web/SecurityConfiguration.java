package com.irvinsegura.routeplanner.identity.web;

import com.irvinsegura.routeplanner.identity.DriverClaims;
import com.irvinsegura.routeplanner.identity.OperatorClaims;
import com.irvinsegura.routeplanner.identity.application.DriverDeviceService;
import com.irvinsegura.routeplanner.shared.security.ApiClients;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Stateless API. Panel users send a bearer access token issued for one organization. Everything not listed here
 * requires one. Drivers sign in on their phone and reach only /api/v1/driver/**. Other systems of a business send an
 * API key and reach only the order and route endpoints their scopes name. The customers' tracking page and Meta's
 * webhook are public: the token or channel key in their path is the credential.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SecurityScheme(name = "apiKey", type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.HEADER, paramName = "X-Api-Key")
class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, Environment environment, ApiClients apiClients,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
        AuthenticationEntryPoint entryPoint = problemDetailsEntryPoint(exceptionResolver);
        AccessDeniedHandler accessDeniedHandler = problemDetailsAccessDeniedHandler(exceptionResolver);
        http
                // No server sessions: access tokens travel in the Authorization header, and the refresh cookie is
                // only accepted with a custom header that a cross-site request cannot add (see AuthController)
                .csrf(AbstractHttpConfigurer::disable)
                // Rules come from the corsConfigurationSource bean: only the panel's origins
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        // The API serves JSON and event streams only; nothing should be framed or run scripts
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(auth -> auth
                        // An event stream ends with an async dispatch of a request already authorized when it
                        // started; the bearer token is not read again there, so it would look anonymous
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login",
                                "/api/v1/auth/refresh", "/api/v1/auth/logout", "/api/v1/auth/driver/activation",
                                "/api/v1/auth/driver/login", "/api/v1/auth/password-reset",
                                "/api/v1/auth/password-reset/preview", "/api/v1/auth/password-reset/confirmation")
                        .permitAll()
                        // Whoever holds an invitation link; the token in the body is the credential
                        .requestMatchers(HttpMethod.POST, "/api/v1/invitations/preview",
                                "/api/v1/invitations/acceptance").permitAll()
                        // The customer's tracking link and WhatsApp's status reports; see the notifications module
                        .requestMatchers("/api/v1/public/**", "/api/v1/webhooks/whatsapp/**").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // Only served in the dev profile, see springdoc settings
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/error").permitAll()
                        // The metrics collector scrapes them on the management port, which never leaves the private
                        // network; the public port refuses them
                        .requestMatchers(onManagementPort(environment, "/actuator/prometheus")).permitAll()
                        // Platform metrics are for whoever runs it, never for organizations
                        .requestMatchers("/actuator/**").denyAll()
                        // The driver app has its own endpoints and drivers reach nothing else, even endpoints that
                        // only ask for a signed-in caller
                        .requestMatchers("/api/v1/driver/**").hasRole(DriverClaims.ROLE)
                        .anyRequest().access(AuthorizationManagers.allOf(
                                AuthenticatedAuthorizationManager.authenticated(),
                                AuthorizationManagers.not(AuthorityAuthorizationManager.hasRole(DriverClaims.ROLE)),
                                apiKeysOnlyWhereAllowed())))
                // A key is read before the bearer token; a request with both is refused
                .addFilterBefore(new ApiKeyAuthenticationFilter(apiClients, entryPoint),
                        BearerTokenAuthenticationFilter.class)
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }

    @Bean
    FilterRegistrationBean<OperatorTenantFilter> operatorTenantFilter(DriverDeviceService devices,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        FilterRegistrationBean<OperatorTenantFilter> registration =
                new FilterRegistrationBean<>(new OperatorTenantFilter(devices, exceptionResolver));
        // After the security chain has authenticated the token
        registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER + 3);
        return registration;
    }

    // API keys reach the order and route endpoints, where method security checks their scopes; every other endpoint
    // is for people, even one that only asks for a signed-in caller
    private static AuthorizationManager<RequestAuthorizationContext> apiKeysOnlyWhereAllowed() {
        PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
        RequestMatcher allowed = new OrRequestMatcher(
                paths.matcher("/api/v1/orders"),
                paths.matcher("/api/v1/orders/**"),
                paths.matcher(HttpMethod.GET, "/api/v1/routes"),
                paths.matcher(HttpMethod.GET, "/api/v1/routes/*"));
        return (authentication, context) -> new AuthorizationDecision(
                !(authentication.get() instanceof ApiClientAuthentication) || allowed.matches(context.getRequest()));
    }

    // Spring Boot publishes local.management.port for the management server. In prod it is a separate port (8081), so
    // the public port refuses the metrics. Without one (dev) the management port is the server's own and the metrics
    // are open on it, which the local Prometheus scrapes
    private static RequestMatcher onManagementPort(Environment environment, String path) {
        return request -> {
            Integer port = environment.getProperty("local.management.port", Integer.class);
            return port != null && port == request.getLocalPort() && path.equals(request.getRequestURI());
        };
    }

    private static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(OperatorClaims.ROLES);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    // The bearer handlers set the status and WWW-Authenticate header (RFC 6750); the exception resolver then writes
    // the same Problem Details body as any other error
    private static AuthenticationEntryPoint problemDetailsEntryPoint(HandlerExceptionResolver exceptionResolver) {
        BearerTokenAuthenticationEntryPoint bearer = new BearerTokenAuthenticationEntryPoint();
        return (request, response, ex) -> {
            bearer.commence(request, response, ex);
            exceptionResolver.resolveException(request, response, null, ex);
        };
    }

    private static AccessDeniedHandler problemDetailsAccessDeniedHandler(HandlerExceptionResolver exceptionResolver) {
        BearerTokenAccessDeniedHandler bearer = new BearerTokenAccessDeniedHandler();
        return (request, response, ex) -> {
            bearer.handle(request, response, ex);
            exceptionResolver.resolveException(request, response, null, ex);
        };
    }
}
