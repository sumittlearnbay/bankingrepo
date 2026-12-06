package com.banking.platform.security.jwt;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class JwtRevocationRegistry {
    private final Map<String, Instant> revokedJtis = new ConcurrentHashMap<>();

    public void revoke(String jti, Instant expiresAt) {
        if (jti != null && !jti.isBlank()) {
            revokedJtis.put(jti, expiresAt != null ? expiresAt : Instant.now().plusSeconds(3600));
        }
    }

    public boolean isRevoked(String jti) {
        if (jti == null) return false;
        Instant exp = revokedJtis.get(jti);
        if (exp == null) return false;
        if (exp.isBefore(Instant.now())) {
            revokedJtis.remove(jti);
            return false;
        }
        return true;
    }
}
