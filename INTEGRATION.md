# Incident Agent identity and deployment

## Discovery and end-to-end flow

The backend has no user table, local password store, or prior authenticated principal. Its HTTP surface is `POST /api/v1/incidents` and the administrative `POST /api/admin/llm/stop`; health and info are exposed by Actuator. The dashboard also calls `GET /api/v1/incidents` and `GET /api/v1/incidents/{id}`, which the current backend does not implement. Those history endpoints are unchanged by this authentication integration.

Central Auth already seeds the `INCIDENT_AGENT` application, `INCIDENT_USER` and `INCIDENT_ADMIN` roles, and their `INCIDENT.USER` / `INCIDENT.ADMIN` permissions in migration `V2__seed_applications_roles_permissions.sql`. Its public signup maps only to `INCIDENT_USER`; submitted role values are not accepted. There is no local identity mapping to migrate: the Central Auth UUID `sub` is the backend principal.

1. The dashboard signs up or signs in through the Gateway's `/api/v1/auth/**` route. Central Auth issues an RS256 access token for `INCIDENT_AGENT` and sets its rotating refresh token in an `HttpOnly` cookie.
2. The dashboard holds the short-lived access token in memory and sends it as a bearer token with requests to `/api/incident-agent/**`. The refresh token is not exposed to JavaScript or persisted in browser storage.
3. The Gateway verifies Central Auth's signature, issuer, and token time, then requires `application=INCIDENT_AGENT`, an allowed Incident Agent audience, and the Incident Agent role appropriate to the route.
4. The Gateway strips `/api/incident-agent` and forwards the request to the private backend. The backend independently verifies RS256, issuer, audience, expiry, canonical UUID subject, application claim, and the allowed role set. `/api/admin/**` additionally requires `INCIDENT_ADMIN`.
5. The incident controller sends the existing business event to Kafka and invokes the existing analysis service. Kafka producer/consumer authentication remains broker-specific SASL/SSL; no browser token, role, or identity is added to Kafka messages. The OpenAI-compatible model call remains independently configured.

## Local ports and configuration

| Service | Local address |
| --- | --- |
| Central Auth | `http://localhost:8081` |
| API Gateway | `http://localhost:8080` |
| Incident Agent backend | `http://localhost:8082` |
| Dashboard | `http://localhost:5173` |
| Kafka | `localhost:9092` |

Start Central Auth and its database, Redis/Valkey, the Gateway, Kafka, then the backend and dashboard. Set the backend `AUTH_ISSUER` to the exact Central Auth issuer and `AUTH_JWKS_URI` to a reachable JWKS URL; local Central Auth serves JWKS at `http://localhost:8081/.well-known/jwks.json`. Configure Gateway `INCIDENT_AGENT_BACKEND_URL=http://localhost:8082`. The dashboard's `VITE_API_BASE_URL` must be the Gateway origin plus `/api/incident-agent`, and `VITE_CENTRAL_AUTH_BASE_URL` must be the Gateway origin.

## Postman

Import `postman/incident-agent.postman_collection.json` and select one environment:

- `postman/environments/dev.postman_environment.json` targets the local Gateway at `http://localhost:8080`.
- `postman/environments/prod.postman_environment.json` contains a Gateway URL placeholder; replace it with the deployed HTTPS Gateway origin before use.

Enter an account email and password in the selected environment. Run Central Auth `Signup (Incident user)` once for a new account, then `Login (Incident Agent)` to save its short-lived access token. Login also establishes the Central Auth refresh cookie. Run the incident API requests through the Gateway; the collection includes a no-token rejection check. Do not export or commit populated credentials or tokens. The older root-level LOCAL/RENDER collections predate the Gateway integration; use this `postman/` collection for the current authenticated flow.

## Deployment requirements

- Use `SPRING_PROFILES_ACTIVE=staging` or `prod` and supply `AUTH_ISSUER`, `AUTH_JWKS_URI`, and exact `INCIDENT_CORS_ALLOWED_ORIGINS`. Backend audience defaults to `INCIDENT_AGENT`; configure only audiences actually issued.
- Set Gateway `INCIDENT_AGENT_BACKEND_URL` to its private service address and `INCIDENT_AGENT_AUDIENCES` to the audience(s) issued. Expose only Gateway publicly and verify direct backend ingress is blocked by the hosting network.
- Configure Gateway and Central Auth CORS for the exact HTTPS dashboard origin. For cross-site dashboard/API hosts, use `AUTH_REFRESH_COOKIE_SECURE=true` and `AUTH_REFRESH_COOKIE_SAME_SITE=None`; HTTPS is required. Do not use wildcard CORS.
- Store Kafka credentials and model API credentials in managed secrets. Kafka continues to use its own SASL/SSL configuration, separate from JWT authorization.
- Configure health checks at `/actuator/health` and `/actuator/health/readiness`; keep error responses and logs free of tokens, refresh cookies, and passwords.
- Before release verify signup assigns only `INCIDENT_USER`, valid/invalid login, token expiry and refresh rotation, cross-application audience/role denial, admin-only model-stop access, direct backend denial, and Kafka processing with the unchanged event shape.

The automated backend Kafka producer/consumer tests use mocks and do not replace a live broker acceptance test. No production networking, deployed Central Auth, real broker, or model endpoint was exercised as part of this change.
