package com.banking.platform.security.jwt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        classes = JwtSecurityTest.TestApp.class,
        properties = {
                "banking.security.jwt.issuer-uri=https://keycloak.local/realms/enterprise-banking",
                "banking.security.jwt.expected-audience=banking-api"
        }
)
@AutoConfigureMockMvc
class JwtSecurityTest {

    private static final KeyPair RSA_KEY_PAIR = generateRsa();

    private static KeyPair generateRsa() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {
        @Bean
        NimbusJwtDecoder jwtDecoder(BankingJwtProperties props, JwtRevocationRegistry revocationRegistry) {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) RSA_KEY_PAIR.getPublic()).build();
            decoder.setJwtValidator(BankingSecurityAutoConfiguration.buildValidator(props, revocationRegistry));
            return decoder;
        }

        @RestController
        static class SampleSecuredController {
            @GetMapping("/api/secure/customer")
            @PreAuthorize("hasRole('CUSTOMER')")
            String customerOnly() { return "CUSTOMER_OK"; }

            @GetMapping("/api/secure/admin")
            @PreAuthorize("hasRole('ADMIN')")
            String adminOnly() { return "ADMIN_OK"; }
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtRevocationRegistry revocationRegistry;

    private String signToken(String jti, List<String> roles, Instant exp) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("https://keycloak.local/realms/enterprise-banking")
                .audience("banking-api")
                .subject("alice.customer")
                .claim("preferred_username", "alice.customer")
                .claim("realm_access", Map.of("roles", roles))
                .jwtID(jti)
                .expirationTime(Date.from(exp))
                .issueTime(Date.from(Instant.now()))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(RSA_KEY_PAIR.getPrivate()));
        return jwt.serialize();
    }

    @Test
    void enforcesRs256JwtValidationRbacAndRevocation() throws Exception {
        // 1. Unauthenticated -> 401
        mockMvc.perform(get("/api/secure/customer")).andExpect(status().isUnauthorized());

        // 2. Valid CUSTOMER token -> 200 on customer, 403 on admin
        String jti = UUID.randomUUID().toString();
        String customerToken = signToken(jti, List.of("CUSTOMER"), Instant.now().plusSeconds(300));
        mockMvc.perform(get("/api/secure/customer").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(content().string("CUSTOMER_OK"));

        mockMvc.perform(get("/api/secure/admin").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // 3. Revoke token JTI -> 401
        revocationRegistry.revoke(jti, Instant.now().plusSeconds(300));
        mockMvc.perform(get("/api/secure/customer").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isUnauthorized());

        // 4. Expired token -> 401
        String expiredToken = signToken(UUID.randomUUID().toString(), List.of("CUSTOMER"), Instant.now().minusSeconds(60));
        mockMvc.perform(get("/api/secure/customer").header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());
    }
}
