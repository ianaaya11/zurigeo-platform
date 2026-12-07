package com.zurigeo.enforcement.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The authenticated caller, resolved from the JWT. */
public record CurrentUser(String name, Role role) {

    public static CurrentUser from(Authentication auth) {
        String name = auth.getName();
        if (auth instanceof JwtAuthenticationToken jwt) {
            String display = jwt.getToken().getClaimAsString("name");
            if (display != null && !display.isBlank()) {
                name = display;
            }
        }
        Role role = auth.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> Role.parse(a.substring(5)))
                .max(Enum::compareTo)
                .orElse(Role.OFFICER);
        return new CurrentUser(name, role);
    }

    public boolean atLeast(Role required) {
        return role.compareTo(required) >= 0;
    }
}
