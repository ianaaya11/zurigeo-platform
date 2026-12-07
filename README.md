# ZuriGeo Enforcement Platform (Java)

Satellite-driven enforcement for two kinds of environmental crime in Ghana, on **one platform**:

- **MINING**: illegal small-scale gold mining (*galamsey*). Satellite change detection finds disturbed
  ground; the platform checks it against the mining-licence cadastre.
- **FISHING**: IUU fishing. Radar finds vessels at sea; vessels with **no AIS match** inside the
  Inshore Exclusive Zone, a marine protected area or a closed season become leads for the Navy and
  the Fisheries Commission.

Both domains share one pipeline:

**detect → screen against legal boundaries → alert → enforcement case → append-only audit trail**

The system produces *leads*, not verdicts. Alerts describe **suspected** activity and the evidence
("no AIS match"), never "illegal". People decide, and every decision is audited.

## Architecture

```mermaid
flowchart LR
    subgraph Python["Python (existing)"]
        EE["Earth Engine<br/>change detection"]
        GFW["Global Fishing Watch<br/>ingester"]
    end
    subgraph Kafka
        D[(zurigeo.detections.v1)]
        DLT[(…detections.v1.DLT)]
        A[(zurigeo.alerts.v1)]
        C[(zurigeo.cases.v1)]
        VD[(zurigeo.vessel-detections.v1)]
        AIS[(zurigeo.ais-positions.v1)]
    end
    subgraph Java
        ENF["enforcement-service<br/>Spring Boot + PostGIS"]
        NOT["notification-service"]
        VT["vessel-tracking-service<br/>Kafka Streams (planned)"]
    end
    PG[(PostgreSQL + PostGIS)]

    EE --> D
    GFW --> VD
    VD --> VT
    AIS --> VT
    VT --> D
    D --> ENF
    ENF -- poison records --> DLT
    ENF <--> PG
    ENF -- after commit --> A & C
    A & C --> NOT
    NOT --> Slack["log / Slack / Teams"]
```

| Module | What it does |
|---|---|
| [`event-contracts`](event-contracts) | Versioned Kafka event records shared by every service (`DetectionEvent`, `AlertEvent`, `CaseEvent`, topic names). Plain Java, no framework. |
| [`enforcement-service`](enforcement-service) | Zones (PostGIS), screening rules, alert deduplication and escalation, case workflow, audit, JWT security, REST API. |
| [`notification-service`](notification-service) | Routes HIGH alerts to the duty team and case assignments to the officer. Pluggable channels (log, Slack/Teams webhook). |
| `vessel-tracking-service` | *Planned.* Kafka Streams windowed join of radar detections with AIS and the licensed-vessel register. |

Satellite processing stays in Python, where the Earth Engine and GFW tooling lives. Java owns the
transactional, rule-heavy and multi-user parts.

## Quick start

Requires Docker, JDK 21 (or let Gradle download one) and `jq` for the demo.

```bash
./gradlew build -x test            # build the service jars
docker compose up --build -d       # PostGIS, Kafka (KRaft), both services
./scripts/demo.sh                  # end-to-end walkthrough (about 30 s)
```

The demo creates zones, submits mining detections over REST and a dark vessel over Kafka, escalates
a hotspot, runs a case from REPORTED to CLOSED (including a rejected officer action), and prints the
audit trail and the notifications that were sent:

```
== Dark vessel inside the IEZ, published to Kafka (as the Python/GFW ingester would)
  alert #3 [HIGH] DARK_VESSEL_IEZ
  Vessel detected by radar (~42 m) with no AIS match inside the Inshore Exclusive Zone (GH-IEZ) on 2026-12-07

== Case workflow
  analyst opened case #1 (alert is now ACKNOWLEDGED)
  officer tries to update an unassigned case -> HTTP 403
  ...
== Notifications sent (notification-service log channel)
  to=duty-team | [HIGH] FISHING alert #3 raised (dark vessel iez) | ...
  to=ama | Case #1 assigned to you | Assigned by adwoa.
```

API docs: http://localhost:8080/swagger-ui.html. Zone boundaries in the demo are simplified boxes,
not the legal boundaries.

## Screening rules

| Domain | Situation | Result |
|---|---|---|
| both | classifier confidence < 0.5 | recorded, no alert |
| MINING | inside a licence **in force during the imagery window** | `LICENSED` |
| MINING | inside a licence that was expired, suspended or revoked then | `EXPIRED_LICENCE`, MEDIUM |
| MINING | no licence; HIGH if ≥ 0.05 km² | `UNLICENSED_MINING`, HIGH / MEDIUM |
| FISHING | no AIS match, inside the Inshore Exclusive Zone | `DARK_VESSEL_IEZ`, HIGH |
| FISHING | no AIS match, inside a marine protected area | `DARK_VESSEL_MPA`, HIGH |
| FISHING | vessel present during a closed season | `CLOSED_SEASON_ACTIVITY`, HIGH |
| FISHING | no AIS match, elsewhere in the EEZ | `DARK_VESSEL_EEZ`, MEDIUM |
| FISHING | broadcasting AIS but not on the licensed-vessel register | `UNLICENSED_VESSEL`, HIGH |
| FISHING | outside every zone | `OUTSIDE_JURISDICTION` |

- **Judged on imagery dates, not today.** Ground mined while a licence was live is not flagged after
  the licence expires.
- **Hotspots, not floods.** Detections of the same type in the same grid cell (≈1 km for mining,
  ≈5 km for vessels) land on one alert. The 3rd occurrence escalates severity, and new activity on
  a resolved hotspot reopens it.
- **One zone table for every boundary type.** A closed season is a zone whose validity window *is*
  the season, so the yearly dates are data, not code.

## Design decisions

- **The rules are pure.** `Screening` is a function of (detection, covering zones) with no I/O, so
  every rule has a fast unit test. PostGIS answers "which zones cover this point" with a GIST-indexed
  `ST_Covers`.
- **Idempotent ingestion.** `detectionId` is unique, so Kafka redelivery or re-pulling the same
  satellite pass never double-counts toward escalation.
- **Concurrency.** The alert row is locked (`SELECT … FOR UPDATE`) while an occurrence is recorded.
  Two consumers racing to *create* the same hotspot hit the unique key; the loser is retried and
  takes the escalate path. Cases and alerts use optimistic locking (`@Version`) for concurrent edits.
- **Poison messages don't stall a partition.** `ErrorHandlingDeserializer`, exponential-back-off
  retries for transient errors, and a dead-letter topic for malformed records (validation failures
  skip retries).
- **Events are published only after commit** (`@TransactionalEventListener`), so consumers never
  hear about an alert that was rolled back.
- **Audit logs are append-only in the database**, not just in Java: a trigger rejects `UPDATE` and
  `DELETE` on `alert_actions` and `case_history`, so no future code path or ad-hoc SQL can rewrite
  an enforcement decision. An integration test proves it.
- **Security.** Stateless JWT resource server with three roles (officer, analyst, admin). Coarse
  rules live in `SecurityConfig`; ownership rules (an officer may only update cases assigned to
  them) live in the service layer, where the data is. Errors are RFC 9457 `problem+json`.
- **Contracts by topic, not by Java type.** Producers are Python, so no Java type headers; each
  topic carries one versioned record type, and a breaking change ships as a new topic (`.v2`).

## Known trade-offs and next steps

Stated plainly rather than hidden:

1. **Event publishing is at-most-once.** If the broker is unreachable right after a commit, the event
   is logged and lost. The fix is a transactional outbox (table plus relay, or Debezium).
2. **Notification de-duplication is in memory**, per instance. It stops redelivery duplicates within
   a run, not across restarts. A shared store (Redis or a table) fixes that.
3. **Unknown AIS status is not flagged.** A large vessel with `aisMatched = null` inside the IEZ is
   currently treated as not dark. It should become its own "AIS status unknown" lead.
4. **vessel-tracking-service** (Kafka Streams: radar × AIS windowed join, licensed-vessel register as
   a `GlobalKTable`, persistent-target detection across passes, offshore-infrastructure exclusion).
5. Kubernetes manifests for AWS EKS (MSK for Kafka, RDS for Postgres, secrets in Secrets Manager).
   Liveness and readiness probes are already exposed at `/actuator/health/{liveness,readiness}`.

## Testing

```bash
./gradlew build      # 68 tests; integration tests need Docker
```

- **Unit tests:** every screening rule, alert escalation and status transitions, the case state
  machine, event validation, notification routing and de-duplication.
- **Integration tests (Testcontainers, real PostGIS and Kafka):** a detection over Kafka raises an
  alert and publishes the event after commit; redelivery is idempotent; malformed and invalid records
  reach the DLT; mining detections are judged against a real spatial licence; repeat hits escalate;
  the full case workflow including 401, 403 and 409 paths; the audit trigger rejects raw-SQL tampering.

## Tech stack

Java 21 · Spring Boot 4.2 (Web MVC, Data JPA, Security / OAuth2 resource server, Kafka, Actuator) ·
Hibernate Spatial + JTS · PostgreSQL 17 + PostGIS 3.5 · Flyway · Apache Kafka 4 (KRaft) ·
Jackson 3 · JUnit 5 + Testcontainers 2 · Gradle (Kotlin DSL) · Docker.

## Data notes

- Vessel detections are designed around [Global Fishing Watch](https://globalfishingwatch.org) data,
  licensed **CC BY-NC 4.0 (non-commercial)**. Commercial use needs an agreement with GFW or another
  provider. Only the Python ingestion layer depends on the source; the Java services are
  source-independent.
- Satellites sample every few days and miss small craft (under ~15–20 m on radar). "0 alerts" means
  "0 detections in the passes we had", not "no illegal activity".
