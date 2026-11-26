package com.irvinsegura.routeplanner.integrations.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.irvinsegura.routeplanner.integrations.domain.model.ApiKey.Scope;
import com.irvinsegura.routeplanner.integrations.domain.model.IntegrationErrors.InvalidIntegrationException;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks.EventType;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WebhooksTest {

    private static final Instant NOW = Instant.parse("2026-11-13T18:00:00Z");

    @Test
    void theSignatureIsTheHmacOfTheTimestampAndTheBody() {
        // Checked with: printf '1700000000.{"a":1}' | openssl dgst -sha256 -hmac whsec_test
        String signed = Webhooks.signature("whsec_test", Instant.ofEpochSecond(1_700_000_000), "{\"a\":1}");
        assertThat(signed)
                .isEqualTo("t=1700000000,v1=38877139021993b830af32feea6e18a8da83eb2f6e49ee50bd9e4cf4ca4d3789");
        // Another secret, time or body gives another signature
        assertThat(Webhooks.signature("whsec_other", Instant.ofEpochSecond(1_700_000_000), "{\"a\":1}"))
                .isNotEqualTo(signed);
        assertThat(Webhooks.signature("whsec_test", Instant.ofEpochSecond(1_700_000_001), "{\"a\":1}"))
                .isNotEqualTo(signed);
        assertThat(Webhooks.signature("whsec_test", Instant.ofEpochSecond(1_700_000_000), "{\"a\":2}"))
                .isNotEqualTo(signed);
    }

    @Test
    void retriesWaitLongerEachTimeForAboutADay() {
        assertThat(Webhooks.retryAfter(1, NOW)).contains(NOW.plus(Duration.ofMinutes(1)));
        assertThat(Webhooks.retryAfter(6, NOW)).contains(NOW.plus(Duration.ofHours(12)));
        assertThat(Webhooks.retryAfter(7, NOW)).isEmpty();
        Duration total = Webhooks.RETRY_WAITS.stream().reduce(Duration.ZERO, Duration::plus);
        assertThat(total).isBetween(Duration.ofHours(20), Duration.ofHours(24));
    }

    @Test
    void urlsMustBeHttpsWithAHostAndNoCredentials() {
        assertThat(Webhooks.checkedUrl(" https://pos.example.com/hooks?x=1 ", false))
                .hasToString("https://pos.example.com/hooks?x=1");
        assertThat(Webhooks.checkedUrl("http://localhost:9000/hook", true)).hasHost("localhost");
        for (String bad : List.of("http://pos.example.com/hook", "ftp://pos.example.com", "/hooks",
                "https://user:pass@pos.example.com/", "https://pos.example.com/#x", "https:///nohost", "", "no url")) {
            assertThatThrownBy(() -> Webhooks.checkedUrl(bad, false))
                    .as(bad).isInstanceOf(InvalidIntegrationException.class);
        }
    }

    @Test
    void privateAndLocalAddressesAreNeverReached() throws Exception {
        for (String address : List.of("127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.10", "169.254.169.254",
                "100.64.0.1", "0.0.0.0", "::1", "fd00::1", "fe80::1", "0.1.2.3", "198.18.0.1", "240.0.0.1",
                "255.255.255.255", "192.0.0.8", "64:ff9b::a9fe:a9fe", "2002:a9fe:a9fe::1", "2001:0:4136:e378::1",
                "::a9fe:a9fe", "::ffff:169.254.169.254")) {
            assertThat(Webhooks.isPrivate(InetAddress.getByName(address))).as(address).isTrue();
        }
        for (String address : List.of("8.8.8.8", "200.1.2.3", "100.128.0.1", "2001:4860:4860::8888")) {
            assertThat(Webhooks.isPrivate(InetAddress.getByName(address))).as(address).isFalse();
        }
    }

    @Test
    void endpointsListenToAtLeastOneEventButNeverThePing() {
        UUID by = UUID.randomUUID();
        assertThatThrownBy(() -> Webhooks.Endpoint.create(java.net.URI.create("https://a.b"), null, List.of(), "s",
                by, NOW)).isInstanceOf(InvalidIntegrationException.class);
        assertThatThrownBy(() -> Webhooks.Endpoint.create(java.net.URI.create("https://a.b"), null,
                List.of(EventType.PING), "s", by, NOW)).isInstanceOf(InvalidIntegrationException.class);
        assertThatThrownBy(() -> EventType.of("ping")).isInstanceOf(InvalidIntegrationException.class);
        assertThat(EventType.of("order.delivered")).isEqualTo(EventType.ORDER_DELIVERED);
    }

    @Test
    void aKeyIsShownOnceAndOnlyItsHashAndPrefixAreKept() {
        ApiKey.Issued issued = ApiKey.issue(" Punto de venta ", List.of(Scope.ORDERS_WRITE), UUID.randomUUID(), NOW);
        assertThat(issued.secret()).startsWith("rpk_").hasSize(4 + 43);
        assertThat(issued.key().name()).isEqualTo("Punto de venta");
        assertThat(issued.key().prefix()).isEqualTo(issued.secret().substring(0, 10));
        assertThat(issued.key().keyHash()).isEqualTo(SecretTokens.hash(issued.secret()));
        assertThat(issued.key().scopeValues()).containsExactly("orders:write");
        assertThat(ApiKey.looksLikeKey(issued.secret())).isTrue();
        assertThat(ApiKey.looksLikeKey("Bearer abc")).isFalse();
        assertThatThrownBy(() -> ApiKey.issue("x", List.of(), UUID.randomUUID(), NOW))
                .isInstanceOf(InvalidIntegrationException.class);
        assertThatThrownBy(() -> Scope.of("orders:delete")).isInstanceOf(InvalidIntegrationException.class);
    }
}
