# springboot-rag-gateway

The public edge for the [springboot-rag](https://github.com/bngferozahmed/springboot-rag) chat app:
a reactive Spring Cloud Gateway (Spring Boot 4.2, Spring Cloud 2026.0, Java 25).

## What it does today
- Requires a signed-in Google user: `Authorization: Bearer <Google ID token>` on `/chat` and `/chat/**`
  (see Authentication below). Health stays open; every other path is denied.
- Forwards `/chat` and `/chat/**` to the app (`app.upstream`, default `http://localhost:8080`), replacing the
  client's headers with the private `X-API-Key` the app expects and dropping the user's token.
- Caps request bodies at 16 KB; connect timeout 3 s, response timeout 300 s.
- Streams server-sent events through without buffering (covered by a test).
- Listens on port 8081 (`GATEWAY_PORT`); the app keeps 8080.

## Authentication
1. The mobile app signs the user in with Google and sends the **ID token** as a bearer token.
2. The gateway checks the signature against Google's published keys, then: not expired, issuer is Google
   (`https://accounts.google.com` or `accounts.google.com`), audience is one of `AUTH_GOOGLE_CLIENT_IDS`, and
   `email_verified` is true. Failure is **401**.
3. A valid token only proves identity. The email must also be in `AUTH_ALLOWED_EMAILS` (case-insensitive),
   otherwise **403**.
4. Approved requests go to the app with `X-API-Key: $AUTH_APP_API_KEY`. Phones never see that key.

Everything left empty fails closed (no client ID: all tokens rejected; no allow-list: nobody allowed; no app key:
**503**), while `/actuator/health` keeps working so a missing setting is visible and not a crash loop.
Tested with real signed tokens: expired, wrong audience, wrong issuer, unverified email, wrong signing key,
garbage, not on the allow-list, a forged client `X-API-Key`, and streaming.

## Configuration
| Env var | Default | Meaning |
|---|---|---|
| `GATEWAY_PORT` | `8081` (`8443` with profile `tls`) | Port the gateway listens on |
| `APP_UPSTREAM` | `http://localhost:8080` | Where the chat app listens |
| `AUTH_GOOGLE_CLIENT_IDS` | empty | Comma-separated OAuth client IDs tokens must be issued for (the web client ID) |
| `AUTH_ALLOWED_EMAILS` | empty | Comma-separated emails allowed to chat |
| `AUTH_APP_API_KEY` | empty | Private key the chat app expects in `X-API-Key` (secret: keep it out of the repo) |

Secrets belong in an env file on the host (`docker run --env-file`), never in this repo.

## HTTPS (profile `tls`)
Set `SPRING_PROFILES_ACTIVE=tls` to serve HTTPS (default port 8443, `GATEWAY_PORT`). It reads PEM files from
`/certs/fullchain.pem` and `/certs/privkey.pem` (override with `TLS_CERT` / `TLS_KEY`, e.g. `file:/path/x.pem`).
The SSL bundle reloads the files when they change, so Let's Encrypt renewals need no restart.
Verified locally: HTTPS works, plain HTTP to the TLS port fails, and swapping the certificate files changes the
served certificate without a restart. (This is a manual check, not an automated test.)

## Build and test
```
./mvnw verify
```

## CI/CD
Push to `main` builds the image and pushes `bngferoz/springboot-rag-gateway:latest` and `:<commit-sha>` to
Docker Hub (needs the repository secret `DOCKERHUB_TOKEN`). Pull requests build and test only.

## Not yet done
Rate limiting; an automated test for the `tls` profile.

No secrets belong in this repo.
