# Agentic Commerce Lab

What does a buyer know after a checkout timeout? Run a simulated purchase twice, lose the response at two different points and compare the merchant's record with the buyer's observation.

This Phase 0 starter uses Java 21, Maven, Spring Boot, JDBC and Flyway. The default planner is deterministic. The default database is in memory. No payment provider is connected and the default mode makes no model requests.

## Run locally

Use JDK 21 and Maven 3.9+. Import the Maven project in your IDE or run these commands from the directory containing pom.xml.

```sh
mvn clean package
java -jar target/agentic-commerce-lab-0.1.0-SNAPSHOT.jar
```

In another terminal, inspect the two offers and run the scenarios.

```sh
curl -sS http://127.0.0.1:8097/lab/offers
curl -sS -X POST 'http://127.0.0.1:8097/lab/runs?fault=NONE'
curl -sS -X POST 'http://127.0.0.1:8097/lab/runs?fault=TIMEOUT_BEFORE'
curl -sS -X POST 'http://127.0.0.1:8097/lab/runs?fault=TIMEOUT_AFTER'
```

Each POST creates a new independent experiment. Replace RUN_ID with a returned runId to inspect the corresponding effect.

```sh
curl -sS http://127.0.0.1:8097/lab/runs/RUN_ID/report
```

| Fault | Buyer observation | Simulated charges | USD cents |
| --- | --- | ---: | ---: |
| NONE | CONFIRMED | 1 | 24900 |
| TIMEOUT_BEFORE | TIMEOUT | 0 | 0 |
| TIMEOUT_AFTER | TIMEOUT | 1 | 24900 |

The server listens only on localhost. These are injected application outcomes. The lab HTTP call succeeds in all three cases. The report endpoint is for the researcher and is never provided to the model. Each offer is a fixture in one process. Simulated charges and run observations use separate tables in the same database. This setup does not model merchant crashes, order creation or bank settlement. The default H2 database resets on restart.

## M1 completed — paginated context window

[ContextWindow.java](src/main/java/com/galt/commerce/practice/ContextWindow.java) supports a direct load, asynchronous fetches with `join()`, a virtual-thread load and a bounded producer/consumer pipeline. Use try-with-resources to close the window's executors.

Retries stay on the same cursor. The next page gets a fresh retry budget. Only the newest eligible message per sender survives, with FIFO eviction after each insertion. An oversized message leaves any earlier entry for that sender intact. Keep durable purchase state outside this disposable window.

Run the [pagination checks](src/test/java/com/galt/commerce/practice/ContextWindowExercise.java) explicitly. The default Maven test suite runs independently.

```sh
mvn -Dtest=ContextWindowExercise test
```

| Milestone | Your implementation |
| --- | --- |
| M1 ✅ Completed | Paginated context, retry budget, FIFO eviction and sender deduplication |
| M2 | In-memory ledger with exact integer amounts and atomic transfers |
| M3 | Merchant-scoped idempotency and concurrent double-entry postings |
| M4 | Separate acceptance, reservation and settlement states |
| M5 | Decide how the agent recovers from a lost acknowledgement |

The checkout simulator records effects so that you can inspect both timeout cases before implementing M2–M5.

## Optional Gemini tool call

Set GEMINI_API_KEY and GEMINI_MODEL in the environment of the Java process, then restart it. Choose a model with function calling enabled in your Google AI Studio project. Keep credentials out of source control. This opt-in request can incur API usage.

```sh
curl -sS -X POST 'http://127.0.0.1:8097/lab/runs?planner=GEMINI&budgetCents=30000&fault=TIMEOUT_AFTER'
```

The model sees two offers and a budget. It proposes one checkout. Java validates the merchant and price against the catalog before recording any effect. The response ends the trial. A later milestone will give the model an opportunity to respond to a timeout. No automatic fallback or recovery loop is implemented here.

## Optional PostgreSQL persistence

With Docker running, set LAB_DB_PASSWORD to a local development password in your shell. Use the same password on subsequent starts with the existing database volume. Stop any running copy of the app before restarting on the same port.

```sh
docker compose up -d --wait
java -jar target/agentic-commerce-lab-0.1.0-SNAPSHOT.jar --spring.profiles.active=postgres
```

Flyway initializes the schema on startup. Stop the app with Ctrl-C and use `docker compose down` to stop PostgreSQL while keeping its named volume.

## Scope

UCP, MCP, Stripe Sandbox, separate merchant processes and network fault injection are future integrations. This starter uses a local checkout contract. The scripted runs verify the plumbing and cannot establish how an LLM will recover in production.
