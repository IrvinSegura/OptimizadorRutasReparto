package com.irvinsegura.routeplanner.integrations.infrastructure.http;

import com.irvinsegura.routeplanner.integrations.domain.model.WebhookSettings;
import com.irvinsegura.routeplanner.integrations.domain.model.Webhooks;
import com.irvinsegura.routeplanner.integrations.domain.port.WebhookSender;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;

/**
 * Posts webhooks with the JDK's HTTP client. Redirects are not followed (a receiver could bounce the post into a
 * private network) and the answer's body is thrown away. Unless the platform allows it, an endpoint whose host
 * resolves to this machine or a private network is never called.
 */
public class HttpWebhookSender implements WebhookSender {

    private final HttpClient client;
    private final Duration timeout;
    private final WebhookSettings settings;

    public HttpWebhookSender(Duration timeout, WebhookSettings settings) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.timeout = timeout;
        this.settings = settings;
    }

    @Override
    public int post(URI url, Map<String, String> headers, String body) {
        if (!settings.allowPrivateNetworks()) {
            refusePrivate(url);
        }
        HttpRequest.Builder request = HttpRequest.newBuilder(url)
                .timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        headers.forEach(request::header);
        try {
            return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (HttpTimeoutException e) {
            throw new SendFailedException("No answer in " + timeout.toSeconds() + " s", true);
        } catch (IOException e) {
            throw new SendFailedException("Could not connect: " + e.getClass().getSimpleName(), true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SendFailedException("Interrupted", true);
        }
    }

    private static void refusePrivate(URI url) {
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(url.getHost());
        } catch (UnknownHostException e) {
            throw new SendFailedException("Unknown host " + url.getHost(), true);
        }
        for (InetAddress address : addresses) {
            if (Webhooks.isPrivate(address)) {
                throw new SendFailedException("The host is in a private network, which webhooks never reach",
                        false);
            }
        }
    }
}
