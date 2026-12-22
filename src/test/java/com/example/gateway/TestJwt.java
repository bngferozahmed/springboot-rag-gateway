package com.example.gateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;

/** Mints Google-shaped ID tokens signed with a throwaway key, and trusts that key in place of Google's. */
final class TestJwt {

    static final String CLIENT_ID = "test-client.apps.example.com";
    static final RSAKey GOOD_KEY = newKey();
    static final RSAKey OTHER_KEY = newKey();

    private TestJwt() {
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Builder-style token with sensible valid defaults; tweak one thing per test. */
    static final class Token {
        String issuer = "https://accounts.google.com";
        String audience = CLIENT_ID;
        String email = "tester@example.com";
        boolean emailVerified = true;
        long expiresInSeconds = 3600;
        RSAKey signWith = GOOD_KEY;

        Token issuer(String v) { issuer = v; return this; }
        Token audience(String v) { audience = v; return this; }
        Token email(String v) { email = v; return this; }
        Token emailVerified(boolean v) { emailVerified = v; return this; }
        Token expiresInSeconds(long v) { expiresInSeconds = v; return this; }
        Token signWith(RSAKey v) { signWith = v; return this; }

        String build() {
            try {
                Instant now = Instant.now();
                JWTClaimsSet claims = new JWTClaimsSet.Builder()
                        .issuer(issuer).audience(audience).subject("1234567890")
                        .claim("email", email).claim("email_verified", emailVerified)
                        .issueTime(Date.from(now.minusSeconds(5)))
                        .expirationTime(Date.from(now.plusSeconds(expiresInSeconds)))
                        .build();
                SignedJWT jwt = new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signWith.getKeyID()).build(), claims);
                jwt.sign(new RSASSASigner(signWith));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    static Token token() {
        return new Token();
    }

    @TestConfiguration
    static class DecoderConfig {
        /** Same validators as production; only the key source differs (our test key instead of Google's). */
        @Bean
        @Primary
        ReactiveJwtDecoder testJwtDecoder(AuthProperties props) throws JOSEException {
            NimbusReactiveJwtDecoder decoder =
                    NimbusReactiveJwtDecoder.withPublicKey(GOOD_KEY.toRSAPublicKey()).build();
            GoogleJwtValidators.configure(decoder, props.googleClientIds());
            return decoder;
        }
    }
}
