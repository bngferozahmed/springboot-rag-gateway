package com.example.gateway;

import java.util.Locale;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import reactor.core.publisher.Flux;

/**
 * Only signed-in, allow-listed Google users reach the chat app. Everything not listed is denied
 * before routing, so unknown paths never even reach the router.
 */
@Configuration
@EnableWebFluxSecurity
@EnableConfigurationProperties(AuthProperties.class)
class SecurityConfig {

    static final String CHAT_AUTHORITY = "ROLE_CHAT";
    static final String GOOGLE_JWKS = "https://www.googleapis.com/oauth2/v3/certs";

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http,
            ReactiveJwtAuthenticationConverter converter) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable) // stateless bearer API, no cookies
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .authorizeExchange(auth -> auth
                        .pathMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .pathMatchers("/chat", "/chat/**").hasAuthority(CHAT_AUTHORITY)
                        .anyExchange().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
                .build();
    }

    /** Signature check against Google's published keys, then our own claim checks. */
    @Bean
    ReactiveJwtDecoder jwtDecoder(AuthProperties props) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(GOOGLE_JWKS).build();
        GoogleJwtValidators.configure(decoder, props.googleClientIds());
        return decoder;
    }

    /** A valid token only proves who someone is; the allow-list decides whether they may chat. */
    @Bean
    ReactiveJwtAuthenticationConverter jwtAuthenticationConverter(AuthProperties props) {
        Converter<Jwt, Flux<GrantedAuthority>> authorities = jwt -> {
            String email = jwt.getClaimAsString("email");
            boolean allowed = email != null && props.allowedEmails().contains(email.toLowerCase(Locale.ROOT));
            return allowed ? Flux.just(new SimpleGrantedAuthority(CHAT_AUTHORITY)) : Flux.empty();
        };
        ReactiveJwtAuthenticationConverter converter = new ReactiveJwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        converter.setPrincipalClaimName("email");
        return converter;
    }
}
