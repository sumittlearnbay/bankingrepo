package com.banking.platform.security.oauth2;

import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;

public final class M2MTokenRelaySupport {

    private M2MTokenRelaySupport() {}

    public static ClientHttpRequestInterceptor restClientM2MInterceptor(
            OAuth2AuthorizedClientManager manager, String registrationId) {
        return (request, body, execution) -> {
            OAuth2AuthorizeRequest authReq = OAuth2AuthorizeRequest.withClientRegistrationId(registrationId)
                    .principal("m2m-service")
                    .build();
            OAuth2AuthorizedClient client = manager.authorize(authReq);
            if (client != null && client.getAccessToken() != null) {
                request.getHeaders().setBearerAuth(client.getAccessToken().getTokenValue());
            }
            return execution.execute(request, body);
        };
    }

    public static ExchangeFilterFunction webClientM2MFilter(
            OAuth2AuthorizedClientManager manager, String registrationId) {
        return (request, next) -> {
            OAuth2AuthorizeRequest authReq = OAuth2AuthorizeRequest.withClientRegistrationId(registrationId)
                    .principal("m2m-service")
                    .build();
            OAuth2AuthorizedClient client = manager.authorize(authReq);
            if (client != null && client.getAccessToken() != null) {
                ClientRequest mutated = ClientRequest.from(request)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + client.getAccessToken().getTokenValue())
                        .build();
                return next.exchange(mutated);
            }
            return next.exchange(request);
        };
    }
}
