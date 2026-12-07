package com.zurigeo.enforcement.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param secret            HMAC-SHA256 signing secret shared with the token issuer (min 32 bytes)
 * @param devTokensEnabled  expose POST /dev/token to mint test tokens — never enable in production
 */
@ConfigurationProperties("zurigeo.security.jwt")
public record JwtProperties(String secret, boolean devTokensEnabled) {

    public JwtProperties {
        if (secret == null || secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("zurigeo.security.jwt.secret must be at least 32 bytes");
        }
    }
}
