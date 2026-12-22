package com.example.gateway;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Who may call the API and what the gateway shows the app.
 *
 * <ul>
 *   <li>{@code auth.google-client-ids} (env {@code AUTH_GOOGLE_CLIENT_IDS}, comma separated): OAuth client IDs
 *       a Google ID token must be issued for (the "audience"). Use the web client ID.</li>
 *   <li>{@code auth.allowed-emails} (env {@code AUTH_ALLOWED_EMAILS}, comma separated): the only accounts that
 *       may chat. Anyone else with a valid Google token gets 403.</li>
 *   <li>{@code auth.app-api-key} (env {@code AUTH_APP_API_KEY}): the private key the chat app expects in
 *       {@code X-API-Key}. Only the gateway knows it; phones never see it.</li>
 * </ul>
 * Anything left empty fails closed: nobody gets through.
 */
@ConfigurationProperties(prefix = "auth")
public record AuthProperties(List<String> googleClientIds, List<String> allowedEmails, String appApiKey) {

    public AuthProperties {
        googleClientIds = clean(googleClientIds);
        allowedEmails = clean(allowedEmails).stream().map(String::toLowerCase).toList();
        appApiKey = appApiKey == null ? "" : appApiKey.trim();
    }

    private static List<String> clean(List<String> in) {
        return in == null ? List.of() : in.stream().map(String::trim).filter(v -> !v.isEmpty()).toList();
    }
}
