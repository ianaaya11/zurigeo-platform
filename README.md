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
        REG[(zurigeo.licensed-vessels.v1)]
    end
    subgraph Java
        ENF["enforcement-service<br/>Spring Boot + PostGIS"]
        NOT["notification-service"]
        VT["vessel-tracking-service<br/>Kafka Streams"]
    end
    PG[(PostgreSQL + PostGIS)]

    EE --> D
    GFW --> VD
    VD --> VT
    AIS --> VT
    REG --> VT
    VT --> D
    D --> ENF
    ENF -- poison records --> DLT
    ENF <--> PG
    ENF -- after commit --> A & C
    A & C --> NOT
    NOT --> Slack["log / Slack / Teams"]
    A & C -- live feed (SSE) --> UI["console<br/>React"]
    UI -- REST --> ENF
```

| Module | What it does |
|---|---|
| [`event-contracts`](event-contracts) | Versioned Kafka event records shared by every service (`DetectionEvent`, `AlertEvent`, `CaseEvent`, topic names). Plain Java, no framework. |
| [`enforcement-service`](enforcement-service) | Zones (PostGIS), screening rules, alert deduplication and escalation, case workflow, audit, JWT security, REST API. |
| [`notification-service`](notification-service) | Routes HIGH alerts to the duty team and case assignments to the officer. Pluggable channels (log, Slack/Teams webhook). |
| [`ui`](ui) | Enforcement console (React + TypeScript): alert queue, map of alerts, detections and zones, evidence and audit trail, case board. Live updates over server-sent events. |
| [`vessel-tracking-service`](vessel-tracking-service) | Kafka Streams: space-time join of satellite detections with AIS, then a licence lookup against the licensed-vessel register; canoes alongside trawlers per image; coastal radar tracks told apart from AIS vessels; from AIS and radar tracks, loitering with track shape and at-sea encounters. Emits FISHING detections to enforcement. |

Satellite processing stays in Python, where the Earth Engine and GFW tooling lives. Java owns the
transactional, rule-heavy and multi-user parts.

## Quick start

Requires Docker, JDK 21 (or let Gradle download one) and `jq` for the demo.

```bash
./gradlew build -x test            # build the service jars
docker compose up --build -d       # PostGIS, Kafka (KRaft), the three services, the console
./scripts/demo.sh                  # end-to-end walkthrough (about 30 s)
```

Then open the console at http://localhost:3000 and sign in as one of the demo users.

The demo creates zones, submits mining detections over REST, publishes radar detections, AIS reports
and a licence register over Kafka, escalates a hotspot, runs a case from REPORTED to CLOSED (including
a rejected officer action), and prints the audit trail and the notifications that were sent:

```
== Vessels: radar + AIS + licence register -> vessel-tracking-service (Kafka Streams) -> enforcement
  sar-dark-…:  AIS matched=false mmsi=null      licensed=null  -> FLAGGED
  sar-unlic-…: AIS matched=true  mmsi=627000002 licensed=false -> FLAGGED
  sar-lic-…:   AIS matched=true  mmsi=627000001 licensed=true  -> NOT_FLAGGED
  alert #3 [HIGH] DARK_VESSEL_IEZ
    Vessel detected by radar (~42 m) with no AIS match inside the Inshore Exclusive Zone (GH-IEZ) on 2026-12-07
  alert #4 [HIGH] UNLICENSED_VESSEL
    Vessel detected by radar (~38 m) MMSI 627000002 broadcasting AIS but not on the licensed-vessel register
  alert #3 [MEDIUM] LOITERING_RESTRICTED
    Vessel MMSI 636000777 (declared cargo) spent 2.0 h at fishing speed, average 1.5 kn inside the IEZ

== Case workflow
  analyst opened case #1 (alert is now ACKNOWLEDGED)
  officer tries to update an unassigned case -> HTTP 403
  ...
== Notifications sent (notification-service log channel)
  to=duty-team | [HIGH] FISHING alert #3 raised (dark vessel iez) | ...
  to=ama | Case #1 assigned to you | Assigned by adwoa.
```

API docs: http://localhost:8080/swagger-ui.html.

## Enforcement console

![Operations view: alert queue, map, alert detail with evidence and audit trail](docs/console-operations.png)

A React + TypeScript app in [`ui/`](ui), built for an operations room rather than a public map:

- **Operations view.** A dense alert queue (status and severity filters, keyboard navigation) next to
  a dark map. Alerts are coloured by severity. The detections behind them are rings coloured by
  sensor: satellite, AIS or coastal radar. Screened-out detections are faded, so an analyst can see
  what the rules let through. Licence and maritime zones are drawn underneath.
- **Alert detail.** The evidence (vessel identity, size, speed, track shape, encounter partner, canoes
  alongside, matched zone), the decision buttons the user's role allows, and the audit trail, with
  system and human entries told apart.
- **Case board.** One column per status, REPORTED to CLOSED or DISMISSED. Each card opens its
  history and the next steps the user may take: officers only on their own cases, assignment for
  admins only. The server enforces every rule; the UI only hides buttons that would be refused.
- **Live.** `GET /api/alerts/stream` pushes new alerts and case changes as server-sent events. Each
  event refreshes the matching queries, and new alerts are highlighted in the queue. The stream
  reconnects by itself, and the status bar shows its state.

![Case board with case detail and history](docs/console-cases.png)

nginx serves the build and proxies `/api`, so the browser sees one origin: no CORS, plus a strict
Content-Security-Policy that allows only the basemap host. Sign-in uses the development token
endpoint, which exists only in the local profile; a real deployment puts an identity provider in front.

```bash
cd ui && npm install && npm run dev     # http://localhost:5173, proxies /api to localhost:8080
npm test                                # role rules, evidence classification, map features, queue
```

**Kubernetes:** [`k8s/`](k8s) has kustomize manifests: a hardened base (non-root, read-only filesystem,
probes, disruption budgets, default-deny network policy, a StatefulSet for the Kafka Streams state), a
`local` overlay for Docker Desktop, and an `aws` overlay for EKS with MSK, RDS, Secrets Manager (via
External Secrets and IRSA), an HTTPS ALB, autoscaling and zone spreading. See [k8s/README.md](k8s/README.md). Zone boundaries in the demo are simplified boxes,
not the legal boundaries.

## Screening rules

| Domain | Situation | Result |
|---|---|---|
| both | classifier confidence < 0.5 | recorded, no alert |
| MINING | inside a licence **in force during the imagery window** | `LICENSED` |
| MINING | inside a licence that was expired, suspended or revoked then | `EXPIRED_LICENCE`, MEDIUM |
| MINING | no licence; HIGH if ≥ 0.05 km² | `UNLICENSED_MINING`, HIGH / MEDIUM |
| FISHING | no AIS match, inside the Inshore Exclusive Zone | `DARK_VESSEL_IEZ`, HIGH |
| FISHING | canoe-sized target (< 15 m) with no AIS match, in the IEZ or open EEZ | not flagged: canoes carry no AIS, and the IEZ is theirs (still counts in an MPA or closed season) |
| FISHING | small craft alongside a large vessel in the same image | `SAIKO_SUSPECTED`: HIGH if the vessel is a known fishing vessel or has no AIS match, MEDIUM otherwise |
| FISHING | coastal radar: a vessel with no AIS that isn't canoe-sized, live | dark-vessel rules above (`DARK_VESSEL_IEZ` HIGH, ...), re-reported every 30 min while tracked |
| FISHING | coastal radar: a canoe alongside a fishing vessel for 2 h+ | `SAIKO_SUSPECTED`, HIGH, on the same alert as saiko seen in images of that trawler |
| FISHING | coastal radar: a larger vessel with no AIS meeting another for 2 h+ | `ENCOUNTER_AT_SEA`: HIGH with a fishing vessel, MEDIUM otherwise, anywhere in the EEZ |
| FISHING | coastal radar: loitering with no AIS in the IEZ / an MPA | canoe-sized: not flagged in the IEZ; ≥ 20 m or trawl-like track: `LOITERING_RESTRICTED` HIGH |
| FISHING | no AIS match, inside a marine protected area | `DARK_VESSEL_MPA`, HIGH |
| FISHING | vessel present during a closed season | `CLOSED_SEASON_ACTIVITY`, HIGH |
| FISHING | no AIS match, elsewhere in the EEZ | `DARK_VESSEL_EEZ`, MEDIUM |
| FISHING | broadcasting AIS but not on the licensed-vessel register | `UNLICENSED_VESSEL`, HIGH |
| FISHING | vessel ≥ 20 m inside the IEZ or an MPA, AIS status unknown (coverage gap) | `AIS_UNKNOWN_RESTRICTED`, MEDIUM |
| FISHING | AIS track: 2 h+ at fishing speed inside the IEZ or an MPA, **whatever ship type it declares** | `LOITERING_RESTRICTED`: HIGH if a known fishing vessel **or the track zig-zags/circles like one**, MEDIUM otherwise |
| FISHING | two vessels within 500 m of each other at ≤ 2 kn for 2 h+, a fishing vessel among them | `ENCOUNTER_AT_SEA`, HIGH: possible at-sea transshipment |
| FISHING | the same, two non-fishing vessels: inside the IEZ or an MPA / in the open EEZ | `ENCOUNTER_AT_SEA`, MEDIUM / not flagged (bunkering is routine) |
| FISHING | loitering or a meeting inside a `PORT_AREA` zone (anchorages, port approaches) | not flagged: waiting to berth |
| FISHING | outside every zone | `OUTSIDE_JURISDICTION` |

- **Judged on imagery dates, not today.** Ground mined while a licence was live is not flagged after
  the licence expires.
- **Hotspots, not floods.** Detections of the same type in the same grid cell (≈1 km for mining,
  ≈5 km for vessels) land on one alert. The 3rd occurrence escalates severity, and new activity on
  a resolved hotspot reopens it.
- **One zone table for every boundary type.** A closed season is a zone whose validity window *is*
  the season, so the yearly dates are data, not code.

## Vessel correlation (Kafka Streams)

`vessel-tracking-service` decides, for each radar detection, whether an AIS-broadcasting vessel was
there, and whether that vessel is licensed:

- **Spatial join on a keyed stream.** Kafka joins by key, so both streams are re-keyed by a ~11 km
  grid cell. An AIS report near a cell border is also sent to the neighbouring cell (1 to 4 cells, not
  9), so a match across a border is never missed.
- **Plausibility, not just proximity.** An AIS report matches if it is within ±10 min of the image,
  within the distance the vessel could have travelled at its reported speed (plus GPS/radar error),
  and, when both lengths are known, of a similar size (within 2×). Without the size check a canoe
  alongside a trawler takes the trawler's MMSI, which the first deployment of saiko detection showed.
- **Waits for late AIS, then decides.** A detection is held in a state store until the AIS feed's
  event time passes the end of its window, then it is *matched* or *dark*. If the AIS feed stalls for
  30 min it goes out as *AIS status unknown*. Calling it "dark" without AIS data would manufacture leads.
- **Licence status only when known.** On the register: valid on the day or not. A fishing vessel (AIS
  ship type 30) not on the register: unlicensed. Cargo ships and unknown ship types: `null`. Otherwise
  every passing tanker would be an "unlicensed vessel".
- **Sources that already match AIS** (Global Fishing Watch does) skip correlation and go straight to the
  licence lookup. Any other radar or optical source works by publishing `VesselDetectionEvent`s.
- **Loitering from AIS alone.** A second branch keys AIS reports by vessel and tracks each one's stretch
  at fishing speed (≤ 5 kn, no reporting gap over 30 min). Two hours in, it emits one `AIS_LOITERING`
  detection per stretch. The declared ship type is self-reported, and a trawler broadcasting as "cargo"
  is a known IUU tactic, so behaviour counts, not the label. Enforcement decides whether the location
  matters (IEZ, MPA, port area), because it owns the zone boundaries; one alert per vessel, so a repeat
  loiterer escalates. No satellite pass needed: flagged within hours of the activity.
- **Track shape.** The same per-vessel state measures the track in legs of ≥ 200 m (shorter moves are
  GPS jitter): path length, turns of ≥ 60°, and how far it ended up from where it started. It is
  `STATIONARY` (< 1 km covered), `MANOEUVRING` (2+ turns, or back near its start: trawling,
  purse-seining) or `STRAIGHT` (slow transit). A declared cargo ship that manoeuvres like a trawler
  moves from MEDIUM to HIGH.
- **Small craft alongside a large vessel (saiko).** Trawlers passing catch to canoes at sea is invisible
  to AIS, because canoes don't broadcast. With a source that resolves small boats (high-resolution
  radar or optical; Sentinel-1 misses most canoes), a per-pass step groups detections by grid cell:
  large targets (≥ 20 m) in their own cell, small ones (< 15 m) also in each neighbour within 200 m. A
  large target waits ~1 min for the rest of its pass, then its small craft are counted; if there are
  any, a derived `SMALL_CRAFT_ALONGSIDE` detection rejoins the radar stream, so it is AIS-correlated
  and licence-checked like any other and the alert names the trawler. The trawler's own detection is
  not held back.
- **Encounters (possible transshipment).** Two vessels within 500 m, both ≤ 2 kn, for 2 h+. Step one
  keys slow positions by grid cell (plus neighbour cells within 500 m; only slow reports, so the topic
  is small): each cell keeps a window of them, and a report is compared with other vessels' reports
  within ±10 min, only in its *home* cell so each contact comes out once. Step two re-keys contacts by
  vessel pair; one `AIS_ENCOUNTER` detection per continuous stretch, the fishing vessel as primary
  (licence lookup) and the other as partner.
- **No ordering assumptions.** Differently keyed vessels sit on different partitions, so one vessel's
  reports can be processed long before the other's, and a pair across a cell border gets its contacts
  from two cells processed at different times. The pair state keeps the contact minutes themselves and
  recomputes the stretch around each new one. Two bugs taught this, both found only on a real cluster
  (TopologyTestDriver processes synchronously): keeping just each vessel's latest report, and treating
  contacts that arrive "too early" as a previous meeting. Both orders now have tests.
- **Coastal radar tracks.** A shore station follows every target, canoes included, every few seconds.
  A track the station already fused with AIS is just another position report for that MMSI. Any other
  track is compared with AIS (within 150 m, ±3 min) over its **first** five updates: if three sat on the
  same AIS vessel it is that vessel's own echo and is dropped, otherwise it is an independent target
  with a `radar:<station>/<track>` identity. Deciding from the start matters: a canoe that comes out and
  ties up alongside a trawler stays a separate vessel, which is exactly the saiko case. Independent
  targets run through the same loitering, track-shape and encounter rules as AIS vessels, and one that
  isn't canoe-sized is reported live as a vessel with no AIS.
- **Exactly-once** (`exactly_once_v2`): state, output and offsets commit atomically, so a restart can't
  double-emit or lose a detection. The register is a compacted topic read as a `GlobalKTable`.
- **State survives upgrades.** State-store values are JSON records; fields added later are nullable
  and mean "not measured yet". A test loads state in the previous release's format: the first deploy
  of track shape crash-looped on exactly that (Jackson 3 rejects a missing primitive), and defaulting
  to 0 would have placed every vessel at 0°N 0°E.
- Tested with `TopologyTestDriver` (no broker): matching, late AIS, border cells, stalled feed,
  register expiry, cargo ships, malformed input, track shapes, encounters (including reports arriving
  one vessel at a time and across cell borders).

## How fast is a vessel flagged?

The software adds seconds to minutes; the satellite data decides the rest.

| Stage | Typical delay |
|---|---|
| A satellite passes over the vessel | Sentinel-1: every few days to a week+; commercial SAR: tasked within hours |
| Image processed and delivered | GFW radar detections: ~5 days; own/commercial radar: ~1–3 hours |
| AIS correlation | ≤ ~10 min (waits for late AIS); ≤ 30 min if the AIS feed stalls |
| Screening, alert and notification | seconds |
| Coastal radar (where a station covers the area) | live: a vessel with no AIS is flagged within its first updates |

With Global Fishing Watch data this is **investigative intelligence** (days later: patterns, evidence,
patrol planning). With tasked commercial radar it is **hours**, fast enough to send a patrol. An
AIS-visible vessel loitering in a restricted zone, or meeting another vessel at sea, is flagged **as
soon as the 2-hour threshold is reached**, from AIS alone. Dark vessels need a satellite pass, or a coastal
radar station: inshore, where canoes and most saiko happen, that makes it **live**.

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
- **Transactional outbox.** Alert and case events are written to an `outbox` table in the same
  transaction as the change, so consumers never hear about a rolled-back alert, and a Kafka outage
  never loses one. A relay publishes rows in order (waits for the broker's ack; stops the batch at the
  first failure), uses `FOR UPDATE SKIP LOCKED` so several instances can run it, and exposes a
  `zurigeo.outbox.pending` gauge to alert on. Delivery is at-least-once; consumers de-duplicate.
  An integration test pauses the Kafka container, raises an alert, and checks it is delivered on resume.
- **Audit logs are append-only in the database**, not just in Java: a trigger rejects `UPDATE` and
  `DELETE` on `alert_actions` and `case_history`, so no future code path or ad-hoc SQL can rewrite
  an enforcement decision. An integration test proves it.
- **Security.** Stateless JWT resource server with three roles (officer, analyst, admin). Coarse
  rules live in `SecurityConfig`; ownership rules (an officer may only update cases assigned to
  them) live in the service layer, where the data is. Errors are RFC 9457 `problem+json`.
- **The live feed is a broadcast, not a work queue.** Each enforcement-service replica reads the alert
  and case topics with its own consumer group, starting from the latest offset, and relays the events
  to the browsers connected to it. Any replica can serve any browser, with no sticky sessions or
  shared state. A heartbeat every 20 s keeps proxies from closing idle streams, and connections are
  recycled every 30 minutes.
- **Contracts by topic, not by Java type.** Producers are Python, so no Java type headers; each
  topic carries one versioned record type, and a breaking change ships as a new topic (`.v2`).

## Known trade-offs and next steps

Stated plainly rather than hidden:

1. **The outbox relay polls** (every 500 ms). At high volume, change-data-capture (Debezium reading the
   Postgres WAL) would cut latency and database load.
2. **Notification de-duplication is in memory**, per instance. It stops redelivery duplicates within
   a run, not across restarts. A shared store (Redis or a table) fixes that.
3. **The AIS watermark is per stream task.** A partition whose cells get little AIS traffic advances
   slowly, so its detections fall back to "AIS status unknown" after 30 min (the safe direction: no
   false "dark" leads). A feed-wide watermark (heartbeat topic broadcast to every task) would fix it.
4. **Small boats need the right sensor.** In images, saiko detection needs a source that resolves
   canoes and only sees the moment of the image; coastal radar sees it continuously but only within
   station range (tens of nautical miles). A radar track whose first updates coincide with an AIS
   vessel is taken as that vessel's echo, so a canoe launched from alongside a trawler would be missed
   until the station splits the track. When AIS gives no dimensions, a canoe right next to a trawler
   can still take its MMSI in an image: a one-to-one assignment of AIS identities per pass would close
   that. Track-shape thresholds are fixed rules, not a trained classifier.
5. Repeated radar sightings of the same unmatched hull across passes (dark vessels holding position),
   with an offshore-infrastructure exclusion layer first (Jubilee, TEN and Sankofa platforms are
   permanent radar targets).
6. Production hardening listed in [k8s/README.md](k8s/README.md#aws-eks): MSK IAM auth, RDS
   `verify-full` TLS, metrics and log shipping, GitOps deployment.

## Testing

```bash
./gradlew build      # 146 tests; integration tests need Docker
cd ui && npm test    # 20 UI tests (Vitest, Testing Library)
```

- **Unit tests:** every screening rule, alert escalation and status transitions, the case state
  machine, event validation, notification routing and de-duplication, AIS matching and grid cells,
  loitering (declared type vs behaviour, track shape, port areas, repeat offenders), encounters,
  small craft (canoes not flagged on their own, saiko clusters, size-aware AIS matching), coastal
  radar (AIS echoes dropped, live dark targets, canoes meeting trawlers), contacts in any order.
- **Stream tests (TopologyTestDriver, in memory):** the whole Kafka Streams topology including
  repartitioning, state stores, wall-clock punctuation and the GlobalKTable join.
- **Integration tests (Testcontainers, real PostGIS and Kafka):** a detection over Kafka raises an
  alert and publishes the event after commit; redelivery is idempotent; malformed and invalid records
  reach the DLT; mining detections are judged against a real spatial licence; repeat hits escalate;
  the full case workflow including 401, 403 and 409 paths; the audit trigger rejects raw-SQL tampering;
  events survive a Kafka outage via the outbox; a rejected request writes no outbox row; an open
  live-feed connection receives a newly raised alert.

## Tech stack

Java 21 · Spring Boot 4.2 (Web MVC, Data JPA, Security / OAuth2 resource server, Kafka, Actuator) ·
Kafka Streams (Processor API, state stores, exactly-once) ·
Hibernate Spatial + JTS · PostgreSQL 17 + PostGIS 3.5 · Flyway · Apache Kafka 4 (KRaft) ·
Jackson 3 · JUnit 5 + Testcontainers 2 · Gradle (Kotlin DSL) · React 19 + TypeScript, Vite, MapLibre GL,
TanStack Query, Vitest · nginx · Docker · Kubernetes (kustomize) ·
AWS (EKS, MSK, RDS, Secrets Manager, ALB).

## Data notes

- Vessel detections are designed around [Global Fishing Watch](https://globalfishingwatch.org) data,
  licensed **CC BY-NC 4.0 (non-commercial)**. Commercial use needs an agreement with GFW or another
  provider. Only the Python ingestion layer depends on the source; the Java services are
  source-independent.
- Satellites sample every few days and miss small craft (under ~15–20 m on radar). "0 alerts" means
  "0 detections in the passes we had", not "no illegal activity".
