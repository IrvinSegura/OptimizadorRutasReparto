package com.irvinsegura.routeplanner.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class NulCharacterFilterTest {

    private final NulCharacterFilter filter = new NulCharacterFilter();

    @Test
    void findsNulRawOrEscapedInJson() {
        assertThat(NulCharacterFilter.hasNul(bytes("{\"name\":\"a\u0000b\"}"))).isTrue();
        assertThat(NulCharacterFilter.hasNul(bytes("{\"name\":\"a\\u0000b\"}"))).isTrue();
        // An escaped backslash followed by u0000 is six plain characters
        assertThat(NulCharacterFilter.hasNul(bytes("{\"name\":\"a\\\\u0000b\"}"))).isFalse();
        assertThat(NulCharacterFilter.hasNul(bytes("{\"name\":\"Abarrotes Lupita\"}"))).isFalse();
    }

    @Test
    void findsNulEncodedInThePathOrQuery() {
        assertThat(NulCharacterFilter.hasEncodedNul("/api/v1/customers?q=a%00")).isTrue();
        assertThat(NulCharacterFilter.hasEncodedNul("q=a%00")).isTrue();
        assertThat(NulCharacterFilter.hasEncodedNul("q=100")).isFalse();
        assertThat(NulCharacterFilter.hasEncodedNul(null)).isFalse();
    }

    @Test
    void answersBadRequestInsteadOfPassingItOn() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/customers");
        request.setContentType("application/json");
        request.setContent(bytes("{\"name\":\"a\\u0000\"}"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Boolean> passed = new AtomicReference<>(false);

        filter.doFilter(request, response, chain(passed, null));

        assertThat(passed.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("\"code\":\"INVALID_CHARACTER\"");
    }

    @Test
    void aCleanBodyReachesTheApplicationWhole() throws Exception {
        String body = "{\"name\":\"Abarrotes Lupita\"}";
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/customers");
        request.setContentType("application/json");
        request.setContent(bytes(body));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Boolean> passed = new AtomicReference<>(false);
        AtomicReference<String> read = new AtomicReference<>();

        filter.doFilter(request, response, chain(passed, read));

        assertThat(passed.get()).isTrue();
        assertThat(read.get()).isEqualTo(body);
    }

    private static FilterChain chain(AtomicReference<Boolean> passed, AtomicReference<String> read) {
        return (request, response) -> {
            passed.set(true);
            if (read != null) {
                read.set(new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            }
        };
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
