package com.banking.poc5.reactive.config;

import com.banking.poc5.reactive.service.ReactiveFraudScoringService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableReactiveMethodSecurity;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;

import java.util.Map;

@Configuration
@EnableWebFluxSecurity
@EnableReactiveMethodSecurity
public class ReactiveSecurityAndRouterConfig {

    @Bean
    public SecurityWebFilterChain reactiveSecurityFilterChain(ServerHttpSecurity http) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(ex -> ex
                        .pathMatchers("/actuator/**", "/api/v1/fraud/reactive/health-router").permitAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    public WebClient reactiveFraudWebClient(WebClient.Builder builder) {
        return builder.build();
    }

    /**
     * Functional WebFlux RouterFunction endpoint demonstrating reactive ServerResponse composition.
     */
    @Bean
    public RouterFunction<ServerResponse> reactiveFraudRouter(ReactiveFraudScoringService service) {
        return RouterFunctions.route()
                .GET("/api/v1/fraud/reactive/health-router", request ->
                        ServerResponse.ok()
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(Mono.just(Map.of(
                                        "engine", "WEBFLUX_NETTY",
                                        "activeSubscribers", service.subscriberCount()
                                )), Map.class))
                .build();
    }
}
