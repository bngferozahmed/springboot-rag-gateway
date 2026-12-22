# springboot-rag-gateway

The public edge for the [springboot-rag](https://github.com/bngferozahmed/springboot-rag) chat app:
a reactive Spring Cloud Gateway (Spring Boot 4.2, Spring Cloud 2026.0, Java 25).

## What it does today
- Forwards only `/chat` and `/chat/**` to the app (`app.upstream`, default `http://localhost:8080`);
  every other path is a 404 at the gateway.
- Caps request bodies at 16 KB; connect timeout 3 s, response timeout 300 s.
- Streams server-sent events through without buffering (covered by a test).
- Listens on port 8081 (`GATEWAY_PORT`); the app keeps 8080.

## Configuration
| Env var | Default | Meaning |
|---|---|---|
| `GATEWAY_PORT` | `8081` | Port the gateway listens on |
| `APP_UPSTREAM` | `http://localhost:8080` | Where the chat app listens |

## Build and test
```
./mvnw verify
```

## CI/CD
Push to `main` builds the image and pushes `bngferoz/springboot-rag-gateway:latest` and `:<commit-sha>` to
Docker Hub (needs the repository secret `DOCKERHUB_TOKEN`). Pull requests build and test only.

## Not yet done
TLS certificate, deployment on the VM, API-key check and rate limiting at the gateway.

No secrets belong in this repo.
