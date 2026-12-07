package com.zurigeo.enforcement;

import static com.zurigeo.enforcement.support.Fixtures.box;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Supplier;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Domains;
import com.zurigeo.events.Topics;
import com.zurigeo.events.VesselInfo;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * End to end against real PostGIS and Kafka: zones in, detections over Kafka and REST, alerts,
 * dead-lettering, the case workflow with role checks, and the database-enforced audit log.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "zurigeo.security.jwt.secret=integration-test-secret-0123456789abcdef",
        "zurigeo.security.jwt.dev-tokens-enabled=true",
        "zurigeo.kafka.partitions=1"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EnforcementFlowIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("imresamu/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.1");

    private static final LocalDate DAY = LocalDate.of(2026, 11, 20);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort int port;
    @Autowired KafkaTemplate<String, Object> kafkaTemplate;
    @Autowired JdbcTemplate jdbc;

    private RestClient http;
    private String admin;
    private String analyst;
    private String officer;

    @BeforeAll
    void setUp() {
        http = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (req, res) -> { })   // assert on status ourselves
                .build();
        admin = token("adwoa", "admin");
        analyst = token("kofi", "analyst");
        officer = token("ama", "officer");

        // Simplified boxes, not the real boundaries.
        createZone("GH-EEZ", "Ghana EEZ", "EEZ", null, box(-3.5, 1.0, 1.2, 5.6));
        createZone("GH-IEZ", "Inshore Exclusive Zone", "INSHORE_EXCLUSIVE_ZONE", null, box(-1.0, 4.9, -0.5, 5.3));
        createZone("PL-2021-007", "Tarkwa small-scale", "MINING_LICENCE", "Nsuaem Gold Ltd", box(-2.0, 5.3, -1.9, 5.4));
    }

    @Test
    void unauthenticatedAndUnderPrivilegedCallersAreRejected() {
        assertThat(http.get().uri("/api/alerts").retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(401);
        assertThat(post(officer, "/api/zones", Map.of()).getStatusCode().value()).isEqualTo(403);
        assertThat(http.get().uri("/actuator/health").retrieve().toBodilessEntity().getStatusCode().is2xxSuccessful())
                .isTrue();
    }

    @Test
    void coverageReportsZonesAndWhetherTheyWereInForce() {
        JsonNode cov = get(analyst, "/api/zones/coverage?domain=FISHING&lat=5.0&lon=-0.8&from=2026-11-20");
        List<String> codes = new ArrayList<>();
        cov.get("zones").forEach(z -> codes.add(z.get("code").asString()));
        assertThat(codes).containsExactlyInAnyOrder("GH-EEZ", "GH-IEZ");
    }

    @Test
    void darkVesselOverKafkaRaisesOneAlertAndPublishesItAfterCommit() throws Exception {
        try (KafkaConsumer<String, String> alertsOut = consumer(Topics.ALERTS)) {
            String id = "sar-" + UUID.randomUUID();
            DetectionEvent event = vessel(id, 5.02, -0.81, new VesselInfo(null, false, 42.0, null, "GFW_SAR"));
            kafkaTemplate.send(Topics.DETECTIONS, id, event).get();

            JsonNode alert = await(() -> {
                JsonNode page = get(analyst, "/api/alerts?domain=FISHING&status=OPEN");
                for (JsonNode a : page.get("content")) {
                    if ("DARK_VESSEL_IEZ".equals(a.get("type").asString())) {
                        return a;
                    }
                }
                return null;
            });
            assertThat(alert.get("severity").asString()).isEqualTo("HIGH");
            assertThat(alert.get("message").asString()).contains("no AIS match").doesNotContainIgnoringCase("illegal");

            JsonNode published = JSON.readTree(awaitRecord(alertsOut, r -> r.value().contains("DARK_VESSEL_IEZ")).value());
            assertThat(published.get("eventType").asString()).isEqualTo("RAISED");
            assertThat(published.get("alertId").asLong()).isEqualTo(alert.get("id").asLong());

            // Re-delivery of the same detection is a no-op: still one occurrence.
            kafkaTemplate.send(Topics.DETECTIONS, id, event).get();
            Thread.sleep(1500);
            assertThat(get(analyst, "/api/alerts/" + alert.get("id").asLong()).get("occurrences").asInt()).isEqualTo(1);
        }
    }

    @Test
    void poisonMessagesGoToTheDeadLetterTopic() {
        try (KafkaConsumer<String, String> dlt = consumer(Topics.DETECTIONS_DLT);
             KafkaProducer<String, String> raw = rawProducer()) {
            raw.send(new ProducerRecord<>(Topics.DETECTIONS, "bad-json", "{not json"));
            String invalidId = "invalid-" + UUID.randomUUID();
            kafkaTemplate.send(Topics.DETECTIONS, invalidId, new DetectionEvent(invalidId, "s", "FORESTRY",
                    Instant.now(), DAY, DAY, 5.0, -1.0, 0.1, null, null, "BARE_SOIL", 0.9, null));

            // Both may arrive in one poll batch, so collect keys rather than stopping at the first match.
            java.util.Set<String> keys = new java.util.HashSet<>();
            awaitRecord(dlt, r -> {
                keys.add(r.key());
                return keys.containsAll(List.of("bad-json", invalidId));
            });
        }
    }

    @Test
    void miningDetectionsAreJudgedAgainstLicences() {
        JsonNode licensed = body(post(analyst, "/api/detections", mining("m-in-" + UUID.randomUUID(), 5.35, -1.95)));
        assertThat(licensed.get("outcome").asString()).isEqualTo("LICENSED");
        assertThat(licensed.get("zoneCode").asString()).isEqualTo("PL-2021-007");

        JsonNode outside = body(post(analyst, "/api/detections", mining("m-out-" + UUID.randomUUID(), 6.10, -2.10)));
        assertThat(outside.get("outcome").asString()).isEqualTo("FLAGGED");
        assertThat(outside.get("alertId").isNull()).isFalse();
    }

    @Test
    void repeatedActivityInOneCellEscalates() {
        long alertId = 0;
        for (int i = 0; i < 3; i++) {
            // Small patches (MEDIUM) in the same ~1 km cell.
            JsonNode d = body(post(analyst, "/api/detections",
                    mining("m-rep-" + UUID.randomUUID(), 6.501 + i * 0.001, -2.501, 0.01)));
            alertId = d.get("alertId").asLong();
        }
        JsonNode alert = get(analyst, "/api/alerts/" + alertId);
        assertThat(alert.get("occurrences").asInt()).isEqualTo(3);
        assertThat(alert.get("severity").asString()).isEqualTo("HIGH");
        List<String> actions = new ArrayList<>();
        getArray(analyst, "/api/alerts/" + alertId + "/actions").forEach(a -> actions.add(a.get("action").asString()));
        assertThat(actions).containsExactly("RAISED", "ESCALATED");
    }

    @Test
    void caseWorkflowEnforcesRolesOwnershipAndTransitions() {
        long alertId = body(post(analyst, "/api/detections", mining("m-case-" + UUID.randomUUID(), 7.10, -1.10)))
                .get("alertId").asLong();

        assertThat(post(officer, "/api/cases", Map.of("alertId", alertId)).getStatusCode().value()).isEqualTo(403);
        ResponseEntity<String> opened = post(analyst, "/api/cases", Map.of("alertId", alertId, "notes", "check site"));
        assertThat(opened.getStatusCode().value()).isEqualTo(201);
        long caseId = body(opened).get("id").asLong();
        assertThat(get(analyst, "/api/alerts/" + alertId).get("status").asString()).isEqualTo("ACKNOWLEDGED");
        assertThat(post(analyst, "/api/cases", Map.of("alertId", alertId)).getStatusCode().value()).isEqualTo(409);

        String status = "/api/cases/" + caseId + "/status";
        assertThat(post(officer, status, Map.of("status", "VERIFIED")).getStatusCode().value()).isEqualTo(403);
        assertThat(post(analyst, "/api/cases/" + caseId + "/assign", Map.of("assignee", "ama"))
                .getStatusCode().value()).isEqualTo(403);
        assertThat(post(admin, "/api/cases/" + caseId + "/assign", Map.of("assignee", "ama"))
                .getStatusCode().value()).isEqualTo(200);

        assertThat(post(officer, status, Map.of("status", "VERIFIED", "note", "site visited")).getStatusCode().value())
                .isEqualTo(200);
        assertThat(post(officer, status, Map.of("status", "CLOSED")).getStatusCode().value()).isEqualTo(409);
        assertThat(post(officer, status, Map.of("status", "ACTIONED")).getStatusCode().value()).isEqualTo(200);
        assertThat(post(officer, status, Map.of("status", "CLOSED")).getStatusCode().value()).isEqualTo(200);

        assertThat(get(analyst, "/api/alerts/" + alertId).get("status").asString()).isEqualTo("RESOLVED");
        assertThat(get(officer, "/api/cases?mine=true").get("content").size()).isGreaterThanOrEqualTo(1);

        List<String> history = new ArrayList<>();
        getArray(analyst, "/api/cases/" + caseId + "/history").forEach(h -> history.add(
                h.get("eventType").asString() + (h.get("toStatus").isNull() ? "" : ":" + h.get("toStatus").asString())));
        assertThat(history).containsExactly("OPENED:REPORTED", "ASSIGNED", "STATUS_CHANGED:VERIFIED",
                "STATUS_CHANGED:ACTIONED", "STATUS_CHANGED:CLOSED");
    }

    @Test
    void theLiveFeedPushesNewAlertsToAnOpenDashboardConnection() throws Exception {
        java.util.concurrent.BlockingQueue<String> lines = new java.util.concurrent.LinkedBlockingQueue<>();
        java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
        var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/api/alerts/stream"))
                .header("Authorization", "Bearer " + officer).header("Accept", "text/event-stream").build();
        var response = client.sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofLines())
                .get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(response.statusCode()).isEqualTo(200);
        Thread reader = Thread.ofVirtual().start(() -> response.body().forEach(lines::add));
        try {
            assertThat(lines.poll(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo("event:ready");
            // The feed's consumer joins Kafka in the background and starts at "latest": keep raising new
            // alerts (each in its own cell) until one comes through.
            String alertLine = null;
            for (int i = 0; i < 20 && alertLine == null; i++) {
                post(analyst, "/api/detections", mining("m-live-" + UUID.randomUUID(), 8.0 + i * 0.05, -2.8));
                long until = System.currentTimeMillis() + 2_000;
                String line;
                while (alertLine == null && (line = lines.poll(until - System.currentTimeMillis(),
                        java.util.concurrent.TimeUnit.MILLISECONDS)) != null) {
                    if (line.equals("event:alert")) {
                        alertLine = lines.poll(2, java.util.concurrent.TimeUnit.SECONDS);
                    }
                }
            }
            assertThat(alertLine).startsWith("data:").contains("\"domain\":\"MINING\"");
        } finally {
            reader.interrupt();
            client.close();
        }
    }

    @Test
    void auditLogsCannotBeRewrittenEvenWithRawSql() {
        body(post(analyst, "/api/detections", mining("m-audit-" + UUID.randomUUID(), 7.50, -1.50)));
        assertThatThrownBy(() -> jdbc.update("UPDATE alert_actions SET actor = 'someone-else'"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM alert_actions"))
                .hasMessageContaining("append-only");
    }

    @Test
    void eventsSurviveABrokerOutageThroughTheOutbox() throws Exception {
        var docker = kafka.getDockerClient();
        docker.pauseContainerCmd(kafka.getContainerId()).exec();
        String alertKey;
        try {
            // The database path still works with Kafka down: the alert commits, its event waits in the outbox.
            long alertId = body(post(analyst, "/api/detections", mining("m-outage-" + UUID.randomUUID(), 7.90, -1.90)))
                    .get("alertId").asLong();
            alertKey = get(analyst, "/api/alerts/" + alertId).get("alertKey").asString();
            Thread.sleep(2000);
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM outbox WHERE message_key = ? AND published_at IS NULL", Long.class, alertKey))
                    .isEqualTo(1);
        } finally {
            docker.unpauseContainerCmd(kafka.getContainerId()).exec();
        }
        // Broker back: the relay delivers it.
        await(() -> jdbc.queryForObject(
                "SELECT count(*) FROM outbox WHERE message_key = ? AND published_at IS NOT NULL", Long.class, alertKey)
                == 1 ? true : null);
    }

    @Test
    void aRejectedRequestLeavesNothingInTheOutbox() {
        long alertId = body(post(analyst, "/api/detections", mining("m-rollback-" + UUID.randomUUID(), 7.30, -1.30)))
                .get("alertId").asLong();
        assertThat(post(analyst, "/api/cases", Map.of("alertId", alertId)).getStatusCode().value()).isEqualTo(201);
        long before = jdbc.queryForObject("SELECT count(*) FROM outbox", Long.class);
        assertThat(post(analyst, "/api/cases", Map.of("alertId", alertId)).getStatusCode().value()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox", Long.class)).isEqualTo(before);
    }

    // ---- helpers --------------------------------------------------------------------------------

    private String token(String user, String role) {
        JsonNode res = body(http.post().uri("/dev/token").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("username", user, "role", role)).retrieve().toEntity(String.class));
        return res.get("token").asString();
    }

    private void createZone(String code, String name, String type, String holder, Map<String, Object> geometry) {
        Map<String, Object> req = new java.util.HashMap<>(Map.of("code", code, "name", name, "type", type,
                "status", "ACTIVE", "validFrom", "2020-01-01", "geometry", geometry));
        if (holder != null) {
            req.put("holder", holder);
        }
        ResponseEntity<String> res = post(admin, "/api/zones", req);
        assertThat(res.getStatusCode().value()).as(res.getBody()).isEqualTo(201);
    }

    private ResponseEntity<String> post(String token, String path, Object body) {
        return http.post().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toEntity(String.class);
    }

    private JsonNode get(String token, String path) {
        ResponseEntity<String> res = http.method(HttpMethod.GET).uri(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).retrieve().toEntity(String.class);
        assertThat(res.getStatusCode().is2xxSuccessful()).as(path + " -> " + res.getBody()).isTrue();
        return body(res);
    }

    private JsonNode getArray(String token, String path) {
        return get(token, path);
    }

    private static JsonNode body(ResponseEntity<String> res) {
        assertThat(res.getStatusCode().is2xxSuccessful()).as(res.getStatusCode() + " " + res.getBody()).isTrue();
        return JSON.readTree(res.getBody());
    }

    private static DetectionEvent vessel(String id, double lat, double lon, VesselInfo v) {
        return new DetectionEvent(id, "gfw-it", Domains.FISHING, Instant.now(), DAY, DAY, lat, lon, 0, null, null,
                "SAR_VESSEL", 0.9, v);
    }

    private static DetectionEvent mining(String id, double lat, double lon) {
        return mining(id, lat, lon, 0.2);
    }

    private static DetectionEvent mining(String id, double lat, double lon, double areaKm2) {
        return new DetectionEvent(id, "ee-it", Domains.MINING, Instant.now(), DAY.minusDays(14), DAY, lat, lon,
                areaKm2, "Western", "Tarkwa-Nsuaem", "BARE_SOIL", 0.9, null);
    }

    private static <T> T await(Supplier<T> probe) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (System.nanoTime() < deadline) {
            T value = probe.get();
            if (value != null) {
                return value;
            }
            Thread.sleep(250);
        }
        throw new AssertionError("condition not met within 30s");
    }

    private static ConsumerRecord<String, String> awaitRecord(KafkaConsumer<String, String> consumer,
                                                              java.util.function.Predicate<ConsumerRecord<String, String>> match) {
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        while (System.nanoTime() < deadline) {
            for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                if (match.test(r)) {
                    return r;
                }
            }
        }
        throw new AssertionError("no matching record on " + consumer.subscription() + " within 45s");
    }

    private static KafkaConsumer<String, String> consumer(String topic) {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        KafkaConsumer<String, String> c = new KafkaConsumer<>(p);
        c.subscribe(List.of(topic));
        return c;
    }

    private static KafkaProducer<String, String> rawProducer() {
        Properties p = new Properties();
        p.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        p.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        p.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        return new KafkaProducer<>(p);
    }
}
