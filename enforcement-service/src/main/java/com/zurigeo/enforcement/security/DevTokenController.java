package com.zurigeo.enforcement.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import javax.crypto.SecretKey;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/**
 * Local/demo only: mints short-lived tokens so the API can be exercised without the identity
 * provider. The bean does not exist unless zurigeo.security.jwt.dev-tokens-enabled=true.
 */
@RestController
@ConditionalOnProperty(name = "zurigeo.security.jwt.dev-tokens-enabled", havingValue = "true")
public class DevTokenController {

    public record TokenRequest(@NotBlank String username, @NotBlank String role) {}

    private final NimbusJwtEncoder encoder;

    public DevTokenController(SecretKey jwtSigningKey) {
        this.encoder = NimbusJwtEncoder.withSecretKey(jwtSigningKey).algorithm(MacAlgorithm.HS256).build();
    }

    @PostMapping("/dev/token")
    public Map<String, String> token(@Valid @RequestBody TokenRequest req) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("zurigeo-dev")
                .subject(req.username())
                .claim("name", req.username())
                .claim("role", Role.parse(req.role()).name().toLowerCase())
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofHours(8)))
                .build();
        String token = encoder.encode(
                JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return Map.of("token", token, "role", Role.parse(req.role()).name());
    }
}
