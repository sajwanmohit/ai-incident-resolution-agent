# AI Incident Resolution Agent

Java 21 + Spring Boot + Spring Kafka incident analysis backend.

## What is included

- Spring Boot application bootstrap
- Kafka producer configuration
- Kafka consumer configuration
- `KafkaTemplate<String, String>` producer
- `@KafkaListener` consumer
- `incident-events` topic with 3 partitions / replication factor 1
- REST endpoint to publish an incident event
- Bean validation on the request model
- Actuator health/info endpoints
- Unit tests for producer and consumer
- MockMvc controller test
- Spring context test
- Local Kafka KRaft Docker Compose setup

## Project structure

```text
src/main/java/com/mohit/aiagent
├── config/KafkaConfig.java
├── controller/IncidentController.java
├── kafka/KafkaIncidentConsumer.java
├── model/IncidentEvent.java
├── service/KafkaProducerService.java
└── AiIncidentResolutionAgentApplication.java
```

## Kafka flow

```text
HTTP POST /api/v1/incidents
        |
        v
IncidentController
        |
        v
KafkaProducerService
        |
        v
KafkaTemplate<String,String>
        |
        v
Kafka topic: incident-events
        |
        v
KafkaIncidentConsumer (@KafkaListener)
```

## Run locally

### 1. Start Central Auth, Redis, Gateway, Kafka, and the analysis backend

```bash
docker compose up -d
```

Start Central Auth on port `8081`, Redis/Valkey on `6379`, and the Gateway on `8080` using their local profiles. Configure this service with the same `AUTH_ISSUER` as Central Auth and `AUTH_JWKS_URI=http://localhost:8081/.well-known/jwks.json`.

### 2. Start the application

```bash
mvn spring-boot:run
```

The backend listens on `8082`. Start the dashboard from `ai-incident-dashboard` with `npm install && npm run dev`. Its local configuration targets the Gateway at `http://localhost:8080`; sign in or create a Central Auth account with Incident Agent access.

### 3. Publish an incident

```bash
curl -X POST http://localhost:8080/api/incident-agent/api/v1/incidents \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"incidentId":"INC-1001","service":"payments","severity":"HIGH","message":"Payment API timeout"}'
```

Use an `INCIDENT_AGENT`-audience access token obtained by Central Auth login. Expected HTTP status: `200 OK`.

The application log should contain a message similar to:

```text
Consumed incident event: incidentId=INC-1001,service=payments,severity=HIGH,message=Payment API timeout
```

## Configuration

Defaults can be overridden with environment variables:

- `KAFKA_BOOTSTRAP_SERVERS` — default `localhost:9092`
- `KAFKA_CONSUMER_GROUP` — default `incident-resolution-group`
- `KAFKA_TOPIC` — default `incident-events`
- `KAFKA_PARTITIONS` — default `3`
- `KAFKA_REPLICATION_FACTOR` — default `1`
- `PORT` — default `8082`; run behind the API Gateway in shared environments
- `AUTH_ISSUER`, `AUTH_JWKS_URI`, `AUTH_ALLOWED_AUDIENCES` — trusted Central Auth issuer, JWKS URL, and Incident Agent audiences
- `INCIDENT_CORS_ALLOWED_ORIGINS` — comma-separated exact frontend origins
- `REDIS_URL` — shared Redis/Valkey URL used to consume Gateway assertion replay tickets
- `SERVICE_ASSERTION_REQUIRED=true` and `GATEWAY_ASSERTION_PUBLIC_KEYS` — require and verify Gateway-signed requests for `/api/**`; keep only public keys in this service

The Incident Agent remains a public-ingress Free Render Web Service. Its `/api/**` calls require a single-use Gateway assertion in addition to the existing user JWT and authorization checks; this is not private-network isolation.
- `OPENAI_API_KEY` — optional bearer token for the OpenAI-compatible endpoint; defaults to `docker-model-runner` (no real OpenAI key is needed)
- `OPENAI_MODEL` — chat model; default `docker.io/ai/qwen3:latest`
- `OPENAI_BASE_URL` — OpenAI-compatible API base URL; default `http://localhost:12434/engines/v1`
- `OPENAI_TEMPERATURE` — sampling temperature; default `0.2`

### Use Docker Model Runner for incident analysis

Docker Model Runner must be running locally with `docker.io/ai/qwen3:latest` available. The application uses Spring AI's OpenAI-compatible integration and sends chat completions to `/engines/v1/chat/completions`. Start the application with:

```bash
mvn spring-boot:run
```

The existing `POST /api/v1/incidents` endpoint publishes the incident to Kafka and synchronously sends it to Qwen3 for analysis. If the LLM call fails or returns invalid analysis JSON, the application logs the failure and uses its local rule-based analyzer for that incident. The endpoint returns HTTP `200` with the analysis result.

## Tests

Run:

```bash
mvn test
```

The test suite covers producer interaction, controller HTTP behavior, consumer invocation, and Spring context loading.

## Local boot-up

### 1. Start Docker Model Runner (local LLM)

Install and start Docker Model Runner, then ensure the chat model is available. The app defaults to the same model used in this project:

```bash
OPENAI_API_KEY=docker-model-runner
OPENAI_BASE_URL=http://localhost:12434/engines/v1
OPENAI_MODEL=docker.io/ai/qwen3:latest
```

The app will call:

```text
http://localhost:12434/engines/v1/chat/completions
```

## Central Auth and Gateway

All `/api/**` endpoints require a Central Auth RS256 bearer token. Incident endpoints accept only tokens with the configured issuer, one Incident Agent audience, `application=INCIDENT_AGENT`, a canonical UUID `sub`, an expiration, and `INCIDENT_USER` or `INCIDENT_ADMIN`. `/api/admin/**` requires `INCIDENT_ADMIN`. Health/info endpoints are public; other paths are denied by default.

Central Auth already registers `INCIDENT_AGENT`, `INCIDENT_USER`, `INCIDENT_ADMIN`, and their `INCIDENT.USER` / `INCIDENT.ADMIN` permissions in migration `V2__seed_applications_roles_permissions.sql`. Public signup assigns only `INCIDENT_USER`; users cannot submit roles. The backend has no local user/password table and uses the central subject UUID as the authenticated principal.

The dashboard calls Central Auth's signup/login/refresh/logout endpoints through the Gateway and sends its in-memory access token to the backend through `/api/incident-agent/**`. Signup assigns only `INCIDENT_USER`; the browser cannot choose roles. Refresh credentials stay in Central Auth's `HttpOnly` cookie. The Gateway strips the `/api/incident-agent` prefix before forwarding, so `/api/incident-agent/api/v1/incidents` reaches the backend's existing `/api/v1/incidents` endpoint. In production expose only the Gateway publicly and configure the backend's exact issuer/JWKS/audiences and exact CORS origins.

Kafka SASL/SSL credentials remain independent from user JWTs. No browser bearer token, user role, or authentication claim is added to Kafka keys or event payloads; producer, consumer, topic, and event format are unchanged.

### Postman

Import `postman/incident-agent.postman_collection.json` and choose `postman/environments/dev.postman_environment.json` or `postman/environments/prod.postman_environment.json`. The production Gateway URL is a placeholder to replace with the deployed HTTPS origin. The collection signs in through Central Auth, captures an Incident Agent access token, and exercises the Gateway route; see [INTEGRATION.md](INTEGRATION.md#postman) for setup details. The older root-level LOCAL/RENDER collections predate this authenticated Gateway flow.

### 2. Start Kafka

```bash
docker compose up -d
```

### 3. Start the Spring Boot app

```bash
export OPENAI_API_KEY=docker-model-runner
export OPENAI_BASE_URL=http://localhost:12434/engines/v1
export OPENAI_MODEL=docker.io/ai/qwen3:latest
export OPENAI_TEMPERATURE=0.2
export KAFKA_BOOTSTRAP_SERVERS=localhost:9092
export KAFKA_CONSUMER_GROUP=incident-resolution-group
export AUTH_ISSUER=https://auth.example.com
export AUTH_JWKS_URI=http://localhost:8081/.well-known/jwks.json
export AUTH_ALLOWED_AUDIENCES=INCIDENT_AGENT
export PORT=8082

mvn spring-boot:run
```

On Windows:

```powershell
$env:OPENAI_API_KEY="docker-model-runner"
$env:OPENAI_BASE_URL="http://localhost:12434/engines/v1"
$env:OPENAI_MODEL="docker.io/ai/qwen3:latest"
$env:OPENAI_TEMPERATURE="0.2"
$env:KAFKA_BOOTSTRAP_SERVERS="localhost:9092"
$env:KAFKA_CONSUMER_GROUP="incident-resolution-group"
$env:AUTH_ISSUER="https://auth.example.com"
$env:AUTH_JWKS_URI="http://localhost:8081/.well-known/jwks.json"
$env:AUTH_ALLOWED_AUDIENCES="INCIDENT_AGENT"
$env:PORT="8082"

mvn spring-boot:run
```

### 4. Publish an incident

```bash
curl -X POST http://localhost:8080/api/incident-agent/api/v1/incidents \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"incidentId":"INC-1001","service":"payments","severity":"HIGH","message":"Payment API timeout"}'
```

Use an `INCIDENT_AGENT`-audience access token obtained by Central Auth login. Expected HTTP status: `200 OK`.

### 5. Verify the model call

The app logs a message when it invokes the LLM analysis flow. If the local Docker Model Runner is not available, the request will fail because the app is configured to use the local LLM directly.

Important: `localhost` only works for local development. Render cannot reach your laptop's `localhost`.

## Render deployment boot-up

For Render, set the environment variables explicitly in the Render dashboard and do not use `localhost`.

### Required Render environment variables

```text
OPENAI_API_KEY=<your-openai-compatible-key-or-token>
OPENAI_BASE_URL=<public-url-to-your-llm-endpoint>
OPENAI_MODEL=<model-name>
OPENAI_TEMPERATURE=0.2
KAFKA_BOOTSTRAP_SERVERS=<your-render-kafka-host>
KAFKA_CONSUMER_GROUP=incident-resolution-group
KAFKA_TOPIC=incident-events
KAFKA_PARTITIONS=3
KAFKA_REPLICATION_FACTOR=1
AUTH_ISSUER=<exact-central-auth-issuer>
AUTH_JWKS_URI=<reachable-central-auth-jwks-url>
AUTH_ALLOWED_AUDIENCES=INCIDENT_AGENT
INCIDENT_CORS_ALLOWED_ORIGINS=<exact-https-dashboard-origin>
PORT=<platform-port>
```

Examples:

```text
OPENAI_API_KEY=sk-xxxxxxxx
OPENAI_BASE_URL=https://api.openai.com/v1
OPENAI_MODEL=gpt-4o-mini
```

or, if you are exposing a local LLM through Cloudflare Tunnel:

```text
OPENAI_BASE_URL=https://mercury-stock-hoped-cowboy.trycloudflare.com/engines/v1
OPENAI_API_KEY=docker-model-runner
OPENAI_MODEL=docker.io/ai/qwen3:latest
```

Notes:

- Render cannot reach your laptop's `localhost` or `127.0.0.1`.
- If your LLM is local, it must be exposed through a reachable public URL such as a Cloudflare tunnel or a hosted inference endpoint.
- The `PORT` value for Render is usually set to `10000` by the platform, but you can also define it explicitly in the service config.

### Render start command

If you are deploying the Spring Boot app directly, use:

```bash
./mvnw spring-boot:run
```

or, for a packaged jar:

```bash
java -jar target/ai-incident-resolution-agent-0.0.1-SNAPSHOT.jar
```

### Deployment checklist

1. Set the environment variables in the platform secret/environment manager; never bake credentials into images.
2. Ensure the LLM endpoint, Kafka, and Central Auth JWKS endpoint are reachable from the backend.
3. Keep the backend as a Free Render Web Service and configure the Gateway's `INCIDENT_AGENT_BACKEND_URL` to its HTTPS service URL; backend `/api/**` calls require a valid one-time Gateway assertion.
4. Configure exact Gateway/frontend origins and HTTPS refresh-cookie settings.
5. Test signup/login, role/audience isolation, direct `/api/**` denial without a valid assertion, Kafka processing, and the Gateway incident route.

## Configuration

Defaults can be overridden with environment variables:

- `KAFKA_BOOTSTRAP_SERVERS` — default `localhost:9092`
- `KAFKA_CONSUMER_GROUP` — default `incident-resolution-group`
- `KAFKA_TOPIC` — default `incident-events`
- `KAFKA_PARTITIONS` — default `3`
- `KAFKA_REPLICATION_FACTOR` — default `1`
- `PORT` — default `8082`
- `AUTH_ISSUER`, `AUTH_JWKS_URI`, `AUTH_ALLOWED_AUDIENCES` — trusted Central Auth issuer, JWKS URL, and Incident Agent audiences
- `INCIDENT_CORS_ALLOWED_ORIGINS` — comma-separated exact frontend origins
- `OPENAI_API_KEY` — optional bearer token for the OpenAI-compatible endpoint; defaults to `docker-model-runner` (no real OpenAI key is needed)
- `OPENAI_MODEL` — chat model; default `docker.io/ai/qwen3:latest`
- `OPENAI_BASE_URL` — OpenAI-compatible API base URL; default `http://localhost:12434/engines/v1`
- `OPENAI_TEMPERATURE` — sampling temperature; default `0.2`

### Use Docker Model Runner for incident analysis

Docker Model Runner must be running locally with `docker.io/ai/qwen3:latest` available. The application uses Spring AI's OpenAI-compatible integration and sends chat completions to `/engines/v1/chat/completions`. Start the application with:

```bash
mvn spring-boot:run
```

The existing `POST /api/v1/incidents` endpoint publishes the incident to Kafka and synchronously sends it to Qwen3 for analysis. If the LLM call fails or returns invalid analysis JSON, the application logs the failure and uses its local rule-based analyzer for that incident. The endpoint returns HTTP `200` with the analysis result.
