package com.brightforth.wallet.clients;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * Builds clients for calls to other Brightforth services from an {@code @HttpExchange} interface. Timeouts are always
 * set, and nothing is retried automatically.
 */
public final class HttpClients {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

    private HttpClients() {}

    /** For {@code /internal} endpoints. Every request carries the shared service key. */
    public static <T> T internal(Class<T> type, String baseUrl, String internalKey, Duration readTimeout) {
        return create(type, builder(baseUrl, readTimeout).defaultHeader("X-Internal-Api-Key", internalKey));
    }

    /** For calls made on behalf of a signed-in person, who passes their own token. Never carries the service key. */
    public static <T> T asUser(Class<T> type, String baseUrl, Duration readTimeout) {
        return create(type, builder(baseUrl, readTimeout));
    }

    private static RestClient.Builder builder(String baseUrl, Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(CONNECT_TIMEOUT).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl.replaceAll("/+$", "")).requestFactory(factory);
    }

    private static <T> T create(Class<T> type, RestClient.Builder builder) {
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(builder.build())).build().createClient(type);
    }
}
