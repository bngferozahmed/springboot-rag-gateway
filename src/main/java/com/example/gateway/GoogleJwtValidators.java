package com.example.gateway;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.MappedJwtClaimSetConverter;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;

/**
 * Checks on a Google ID token after its signature was verified against Google's public keys:
 * not expired, issued by Google, issued for OUR client ID, and the email is verified.
 */
final class GoogleJwtValidators {

    /** Google uses both spellings of its issuer. */
    static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private GoogleJwtValidators() {
    }

    /**
     * Applies our claim checks to a decoder whose signature check is already set up. Also keeps {@code iss} as a
     * plain string: Spring would otherwise parse it as a URL, which fails for Google's scheme-less spelling.
     */
    static void configure(NimbusReactiveJwtDecoder decoder, List<String> clientIds) {
        decoder.setClaimSetConverter(MappedJwtClaimSetConverter.withDefaults(Map.of("iss", Object::toString)));
        decoder.setJwtValidator(create(clientIds));
    }

    static OAuth2TokenValidator<Jwt> create(List<String> clientIds) {
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                jwt -> ISSUERS.contains(jwt.getClaimAsString("iss") == null ? "" : jwt.getClaimAsString("iss"))
                        ? OAuth2TokenValidatorResult.success()
                        : failure("wrong issuer"),
                jwt -> {
                    List<String> audience = jwt.getAudience();
                    boolean ok = audience != null && audience.stream().anyMatch(clientIds::contains);
                    return ok ? OAuth2TokenValidatorResult.success() : failure("wrong audience");
                },
                jwt -> Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))
                        ? OAuth2TokenValidatorResult.success()
                        : failure("email not verified"));
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
    }
}
