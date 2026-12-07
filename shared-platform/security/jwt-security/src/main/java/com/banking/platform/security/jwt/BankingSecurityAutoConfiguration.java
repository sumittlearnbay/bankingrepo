package com.banking.platform.security.jwt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.SecurityFilterChain;

import java.util.ArrayList;
import java.util.List;

@AutoConfiguration
@EnableConfigurationProperties(BankingJwtProperties.class)
@EnableMethodSecurity
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class BankingSecurityAutoConfiguration {

    private static final Logger AUDIT = LoggerFactory.getLogger("SECURITY_AUDIT");

    @Bean
    @ConditionalOnMissingBean
    public JwtRevocationRegistry jwtRevocationRegistry() {
        return new JwtRevocationRegistry();
    }

    @Bean
    @ConditionalOnMissingBean
    public BankingJwtAuthenticationConverter bankingJwtAuthenticationConverter() {
        return new BankingJwtAuthenticationConverter();
    }

    public static OAuth2TokenValidator<Jwt> buildValidator(
            BankingJwtProperties props, JwtRevocationRegistry revocationRegistry) {
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        if (props.issuerUri() != null && !props.issuerUri().isBlank()) {
            validators.add(JwtValidators.createDefaultWithIssuer(props.issuerUri()));
        } else {
            validators.add(JwtValidators.createDefault());
        }
        if (props.expectedAudience() != null && !props.expectedAudience().isBlank()) {
            validators.add(new JwtClaimValidator<List<String>>("aud",
                    aud -> aud != null && aud.contains(props.expectedAudience())));
        }
        validators.add(jwt -> {
            if (revocationRegistry.isRevoked(jwt.getId())) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("revoked_token", "JWT jti has been revoked", null));
            }
            return OAuth2TokenValidatorResult.success();
        });
        return new DelegatingOAuth2TokenValidator<>(validators);
    }

    @Bean
    @ConditionalOnMissingBean
    public SecurityFilterChain bankingSecurityFilterChain(
            HttpSecurity http,
            BankingJwtProperties props,
            BankingJwtAuthenticationConverter authConverter) throws Exception {
        String[] permitAll = props.publicPaths().toArray(String[]::new);
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(permitAll).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authConverter)))
                .exceptionHandling(ex -> ex.accessDeniedHandler((req, res, accessEx) -> {
                    AUDIT.warn("ACCESS_DENIED path={} user={}", req.getRequestURI(), req.getRemoteUser());
                    res.sendError(403, "Forbidden");
                }))
                .build();
    }
}
