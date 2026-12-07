#!/usr/bin/env bash
# End-to-end demo against the docker compose stack:
#   zones -> mining detections (REST) -> vessels (radar + AIS via Kafka Streams: matching, loitering,
#   track shape, at-sea encounters, canoes alongside trawlers, coastal radar tracks) -> alerts
#   -> escalation -> case workflow -> audit -> notifications
#
#   ./gradlew build -x test && docker compose up --build -d && ./scripts/demo.sh
#
# Kubernetes (k8s/overlays/local) instead of compose:
#   kubectl -n zurigeo port-forward svc/enforcement-service 8080:8080 &
#   KAFKA_EXEC="kubectl -n zurigeo exec -i kafka-0 --" \
#   NOTIFY_LOGS="kubectl -n zurigeo logs deploy/notification-service" ./scripts/demo.sh
#
# Needs: curl, jq, docker compose (or kubectl). Zone boundaries are SIMPLIFIED BOXES for illustration,
# not the legal EEZ / IEZ / concession boundaries.
set -euo pipefail

API=${API:-http://localhost:8080}
KAFKA_EXEC=${KAFKA_EXEC:-docker compose exec -T kafka}           # how to run a command in the Kafka container
NOTIFY_LOGS=${NOTIFY_LOGS:-docker compose logs notification-service}
RUN=$(date +%s)                     # unique detection ids per run, so the demo can be re-run
DAY=$(date -u +%Y-%m-%d)

bold() { printf '\n\033[1m== %s\033[0m\n' "$*"; }
call() {                            # call METHOD PATH TOKEN [JSON]
  curl -sS -X "$1" "$API$2" -H "Authorization: Bearer $3" -H 'Content-Type: application/json' ${4:+-d "$4"}
}
token() {
  curl -sS -X POST "$API/dev/token" -H 'Content-Type: application/json' \
    -d "{\"username\":\"$1\",\"role\":\"$2\"}" | jq -r .token
}
box() {                             # box lon1 lat1 lon2 lat2 -> GeoJSON Polygon
  echo "{\"type\":\"Polygon\",\"coordinates\":[[[$1,$2],[$3,$2],[$3,$4],[$1,$4],[$1,$2]]]}"
}
zone() {                            # zone CODE NAME TYPE GEOMETRY [HOLDER]; 409 on re-run is fine
  local holder=${5:+,\"holder\":\"$5\"}
  local res
  res=$(call POST /api/zones "$ADMIN" "{\"code\":\"$1\",\"name\":\"$2\",\"type\":\"$3\",\"status\":\"ACTIVE\",
        \"validFrom\":\"2020-01-01\",\"geometry\":$4$holder}")
  echo "$res" | jq -r 'if .code then "  created \(.code) (\(.type))" else "  \(.detail // .)" end'
}
mining() {                          # mining ID LAT LON AREA_KM2
  echo "{\"detectionId\":\"$1\",\"sweepId\":\"demo-$RUN\",\"domain\":\"MINING\",\"detectedAt\":\"${DAY}T10:00:00Z\",
         \"imageryStart\":\"$DAY\",\"imageryEnd\":\"$DAY\",\"lat\":$2,\"lon\":$3,\"areaKm2\":$4,
         \"region\":\"Western\",\"district\":\"Tarkwa-Nsuaem\",\"kind\":\"BARE_SOIL\",\"confidence\":0.9}"
}

bold "Waiting for enforcement-service"
until curl -sf "$API/actuator/health/readiness" > /dev/null; do sleep 2; done
echo "  ready"

bold "Tokens (dev only): adwoa=admin, kofi=analyst, ama=officer"
ADMIN=$(token adwoa admin); ANALYST=$(token kofi analyst); OFFICER=$(token ama officer)
echo "  ok"

bold "Zones (admin)"
zone GH-EEZ       "Ghana EEZ (simplified)"              EEZ                    "$(box -3.5 1.0 1.2 5.6)"
zone GH-IEZ       "Inshore Exclusive Zone (simplified)" INSHORE_EXCLUSIVE_ZONE "$(box -1.0 4.9 -0.5 5.3)"
zone PL-2021-007  "Tarkwa small-scale concession"       MINING_LICENCE         "$(box -2.0 5.3 -1.9 5.4)" "Nsuaem Gold Ltd"

bold "Mining detections over REST (analyst)"
call POST /api/detections "$ANALYST" "$(mining "m-in-$RUN" 5.35 -1.95 0.20)" \
  | jq -r '"  inside licence  -> \(.outcome) (\(.zoneCode))"'
call POST /api/detections "$ANALYST" "$(mining "m-out-$RUN" 6.10 -2.10 0.20)" \
  | jq -r '"  no licence      -> \(.outcome), alert #\(.alertId)"'

bold "Repeat activity in one ~1 km cell escalates MEDIUM -> HIGH"
for i in 1 2 3; do
  ALERT=$(call POST /api/detections "$ANALYST" "$(mining "m-rep-$RUN-$i" 6.50$i -2.501 0.01)" | jq -r .alertId)
done
call GET "/api/alerts/$ALERT" "$ANALYST" | jq -r '"  alert #\(.id): \(.occurrences) occurrences, severity \(.severity)"'

bold "Vessels: radar + AIS + licence register -> vessel-tracking-service (Kafka Streams) -> enforcement"
T=$(date -u -v-1H +%Y-%m-%dT%H:%M:%SZ)          # image taken an hour ago
LOITER_START=$(( $(date +%s) / 60 * 60 - 4 * 3600 ))  # loitering track began 4 h ago (whole minute)
LATER=$(date -u -v-45M +%Y-%m-%dT%H:%M:%SZ)     # AIS feed has moved past the match window
produce() {                                     # produce TOPIC < "key|json" lines
  $KAFKA_EXEC /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 \
    --topic "$1" --property parse.key=true --property key.separator='|' > /dev/null
}
radar() {                                       # radar ID LAT LON LENGTH
  echo "$1|{\"detectionId\":\"$1\",\"sweepId\":\"pass-$RUN\",\"detectedAt\":\"$T\",\"lat\":$2,\"lon\":$3,\"lengthM\":$4,\"confidence\":0.93,\"kind\":\"SAR_VESSEL\",\"source\":\"CLIENT_SAR\"}"
}
ping() {                                        # ping MMSI TIME LAT LON SHIPTYPE
  echo "$1|{\"mmsi\":\"$1\",\"timestamp\":\"$2\",\"lat\":$3,\"lon\":$4,\"speedKnots\":3,\"courseDeg\":120,\"shipType\":$5,\"vesselName\":\"VESSEL $1\"}"
}
echo '627000001|{"mmsi":"627000001","vesselName":"Nana Ama","licenceNumber":"FV-2026-11","gear":"TRAWL","validFrom":"2026-01-01"}' \
  | produce zurigeo.licensed-vessels.v1
{
  ping 627000001 "$T" 4.2003 -1.5002 30        # licensed trawler, broadcasting
  ping 627000002 "$T" 4.4003 -1.2002 30        # fishing vessel NOT on the register
  # Another unregistered trawler, with its length from AIS static data (so canoes next to it can't take its identity).
  echo "627000004|{\"mmsi\":\"627000004\",\"timestamp\":\"$T\",\"lat\":4.3503,\"lon\":-1.8002,\"speedKnots\":0.3,\"shipType\":30,\"vesselName\":\"GOLDEN NET\",\"lengthM\":52}"
  echo "627000004|{\"mmsi\":\"627000004\",\"timestamp\":\"$LATER\",\"lat\":4.3503,\"lon\":-1.8002,\"speedKnots\":0.3,\"shipType\":30,\"vesselName\":\"GOLDEN NET\",\"lengthM\":52}"
  ping 627000001 "$LATER" 4.2003 -1.5002 30    # later reports in each cell: the feed has caught up
  ping 627000002 "$LATER" 4.4003 -1.2002 30
  ping 636000009 "$LATER" 5.0503 -0.8102 70    # a cargo ship passing the IEZ cell later (no match)
  # Declared CARGO, but 2.5 h at ~3 kn inside the IEZ, zig-zagging like a trawler: the AIS-only path, no satellite needed.
  # And a fishing vessel alongside a reefer (refrigerated carrier) at drifting speed for 2.5 h in the open EEZ.
  for m in 0 15 30 45 60 75 90 105 120 135 150; do
    when=$(date -u -r $((LOITER_START + m * 60)) +%Y-%m-%dT%H:%M:%SZ)
    lon=$([ $(( m / 15 % 2 )) -eq 0 ] && echo -0.70 || echo -0.69)
    echo "636000777|{\"mmsi\":\"636000777\",\"timestamp\":\"$when\",\"lat\":5.10$((m / 15)),\"lon\":$lon,\"speedKnots\":3,\"courseDeg\":90,\"shipType\":70,\"vesselName\":\"OCEAN TRADER\"}"
    echo "627000003|{\"mmsi\":\"627000003\",\"timestamp\":\"$when\",\"lat\":4.600,\"lon\":-2.00,\"speedKnots\":0.4,\"shipType\":30,\"vesselName\":\"SEA PRIDE\"}"
    echo "636000444|{\"mmsi\":\"636000444\",\"timestamp\":\"$when\",\"lat\":4.602,\"lon\":-2.00,\"speedKnots\":0.4,\"shipType\":70,\"vesselName\":\"POLAR STAR\"}"
  done
} | produce zurigeo.ais-positions.v1
{
  radar "sar-dark-$RUN"  5.02 -0.81 42         # no AIS anywhere near: dark, inside the IEZ
  radar "sar-unlic-$RUN" 4.40 -1.20 38         # matches 627000002
  radar "sar-lic-$RUN"   4.20 -1.50 55         # matches 627000001
  # High-resolution radar sees canoes too (Sentinel-1 would miss most of them):
  radar "sar-trawler-$RUN" 4.35   -1.80   52    # matches 627000004 ...
  radar "sar-canoe1-$RUN"  4.3508 -1.80   11    # ... with three canoes within 200 m: saiko?
  radar "sar-canoe2-$RUN"  4.3495 -1.8006  9
  radar "sar-canoe3-$RUN"  4.3502 -1.7992 10
  radar "sar-canoe-iez-$RUN" 5.15 -0.75    9    # a canoe fishing in the IEZ: no AIS is normal for canoes
} | produce zurigeo.vessel-detections.v1
CANOE="sar-canoe1-$RUN"

# Coastal radar (continuous, sees boats without AIS). Lines: station|track|time|lat|lon|knots|length
radar_track() {
  while IFS='|' read -r st tr when lat lon kn len; do
    echo "$st/$tr|{\"stationId\":\"$st\",\"trackId\":\"$tr\",\"timestamp\":\"$when\",\"lat\":$lat,\"lon\":$lon,\"speedKnots\":$kn,\"lengthM\":$len}"
  done
}
at() { date -u -r "$1" +%Y-%m-%dT%H:%M:%SZ; }
NOW=$(( $(date +%s) / 60 * 60 ))
{
  # An unlicensed trawler on AIS, drifting for 2.5 h ...
  for m in $(seq 0 5 150); do ping 627000005 "$(at $((LOITER_START + m * 60)))" 4.5500 -2.3000 30; done
} | sed 's/"speedKnots":3,/"speedKnots":0.3,/' | produce zurigeo.ais-positions.v1
{
  # ... and a 9 m canoe the radar picks up 2 km out, which comes in and ties up alongside it.
  for m in 0 1 2 3 4; do echo "GH-TAKORADI|T-118-$RUN|$(at $((LOITER_START + m * 60)))|4.$((568 - m * 3))|-2.30|6|9"; done
  for m in $(seq 5 5 150); do echo "GH-TAKORADI|T-118-$RUN|$(at $((LOITER_START + m * 60)))|4.5503|-2.30|0.3|9"; done
  # A 40 m vessel with no AIS, live inside the IEZ (one update a minute here; a station sends one every few seconds).
  for m in 6 5 4 3 2 1; do echo "GH-TEMA|T-7-$RUN|$(at $((NOW - m * 60)))|5.05|-0.95|9|40"; done
} | radar_track | produce zurigeo.radar-tracks.v1
DARK_LIVE_ID="radar:GH-TEMA/T-7-$RUN:$(( (NOW - 2 * 60) * 1000 ))"       # reported once its 5th update decides it
RADAR_MEET_ID="ais-encounter:627000005:radar:GH-TAKORADI/T-118-$RUN:$(( (LOITER_START + 300) * 1000 ))"

outcome() {                                     # outcome ID [SECONDS]: wait until enforcement has screened it
  for _ in $(seq 1 "${2:-30}"); do
    local r
    r=$(call GET "/api/detections?domain=FISHING&size=100" "$ANALYST" \
      | jq -c --arg id "$1" '.content[] | select(.detectionId == $id)')
    [ -n "$r" ] && { echo "$r"; return; }; sleep 1
  done
  echo '{}'
}
for id in "sar-dark-$RUN" "sar-unlic-$RUN" "sar-lic-$RUN"; do
  outcome "$id" | jq -r '"  \(.detectionId): AIS matched=\(.aisMatched) mmsi=\(.mmsi) licensed=\(.vesselLicensed) -> \(.outcome)"'
done
DARK=$(outcome "sar-dark-$RUN" | jq -r .alertId)
UNLIC=$(outcome "sar-unlic-$RUN" | jq -r .alertId)
LOITER_ID="ais-loiter:636000777:$((LOITER_START * 1000))"
outcome "$LOITER_ID" | jq -r '"  \(.detectionId): declared type \(.shipType), \(.loiterMinutes) min at \(.speedKnots) kn, track \(.trackPattern) -> \(.outcome)"'
LOITER=$(outcome "$LOITER_ID" | jq -r .alertId)
MEET_ID="ais-encounter:627000003:636000444:$((LOITER_START * 1000))"
outcome "$MEET_ID" | jq -r '"  \(.detectionId): \(.mmsi) (type \(.shipType)) alongside \(.partnerMmsi) (type \(.partnerShipType)) for \(.loiterMinutes) min -> \(.outcome)"'
MEET=$(outcome "$MEET_ID" | jq -r .alertId)
outcome "$DARK_LIVE_ID" | jq -r '"  \(.detectionId): coastal radar, \(.vesselLengthM) m, AIS matched=\(.aisMatched) -> \(.outcome)"'
DARK_LIVE=$(outcome "$DARK_LIVE_ID" | jq -r .alertId)
outcome "$RADAR_MEET_ID" | jq -r '"  \(.detectionId): \(.mmsi) alongside radar track \(.partnerTrackId) (\(.partnerLengthM) m) for \(.loiterMinutes) min -> \(.outcome)"'
RADAR_MEET=$(outcome "$RADAR_MEET_ID" | jq -r .alertId)
outcome "$CANOE" | jq -r '"  \(.detectionId): \(.vesselLengthM) m next to the trawler, AIS matched=\(.aisMatched) mmsi=\(.mmsi) -> \(.outcome)"'
outcome "sar-canoe-iez-$RUN" | jq -r '"  \(.detectionId): \(.vesselLengthM) m, AIS matched=\(.aisMatched) in the IEZ -> \(.outcome)"'
echo "  (pass clustering waits ~1 min for the rest of the satellite pass...)"
outcome "alongside:sar-trawler-$RUN" 120 | jq -r '"  \(.detectionId): mmsi=\(.mmsi) licensed=\(.vesselLicensed), \(.smallCraftAlongside) small craft alongside -> \(.outcome)"'
SAIKO=$(outcome "alongside:sar-trawler-$RUN" | jq -r .alertId)
call GET "/api/alerts/$DARK" "$ANALYST" | jq -r '"  alert #\(.id) [\(.severity)] \(.type)\n    \(.message)"'
call GET "/api/alerts/$UNLIC" "$ANALYST" | jq -r '"  alert #\(.id) [\(.severity)] \(.type)\n    \(.message)"'
call GET "/api/alerts/$LOITER" "$ANALYST" | jq -r '"  alert #\(.id) [\(.severity)] \(.type)\n    \(.message)"'
call GET "/api/alerts/$MEET" "$ANALYST" | jq -r '"  alert #\(.id) [\(.severity)] \(.type)\n    \(.message)"'
call GET "/api/alerts/$SAIKO" "$ANALYST" | jq -r '"  alert #\(.id) [\(.severity)] \(.type)\n    \(.message)"'
call GET "/api/alerts/$DARK_LIVE" "$ANALYST" | jq -r '"  alert #\(.id) [\(.severity)] \(.type)\n    \(.message)"'
call GET "/api/alerts/$RADAR_MEET" "$ANALYST" | jq -r '"  alert #\(.id) [\(.severity)] \(.type)\n    \(.message)"'

bold "Case workflow"
CASE=$(call POST /api/cases "$ANALYST" "{\"alertId\":$DARK,\"notes\":\"Request Navy patrol check\"}" | jq -r .id)
echo "  analyst opened case #$CASE (alert is now $(call GET "/api/alerts/$DARK" "$ANALYST" | jq -r .status))"
echo "  officer tries to update an unassigned case -> HTTP $(curl -s -o /dev/null -w '%{http_code}' -X POST \
  "$API/api/cases/$CASE/status" -H "Authorization: Bearer $OFFICER" -H 'Content-Type: application/json' \
  -d '{"status":"VERIFIED"}')"
call POST "/api/cases/$CASE/assign" "$ADMIN" '{"assignee":"ama"}' | jq -r '"  admin assigned to \(.assignee)"'
for s in VERIFIED ACTIONED CLOSED; do
  call POST "/api/cases/$CASE/status" "$OFFICER" "{\"status\":\"$s\",\"note\":\"demo step\"}" \
    | jq -r '"  officer -> \(.status)"'
done
echo "  alert is now $(call GET "/api/alerts/$DARK" "$ANALYST" | jq -r .status)"

bold "Audit trail (append-only, enforced by a database trigger)"
call GET "/api/alerts/$DARK/actions" "$ANALYST" \
  | jq -r '.[] | "  alert  \(.action) \(.fromStatus // "-") -> \(.toStatus) by \(.actor)"'
call GET "/api/cases/$CASE/history" "$ANALYST" \
  | jq -r '.[] | "  case   \(.eventType) \(.toStatus // .assignee) by \(.actor)"'

bold "Notifications sent (notification-service log channel)"
sleep 2
$NOTIFY_LOGS 2>/dev/null | grep 'notifications' | tail -12 | sed 's/^.*notifications *: /  /'

bold "Done. API docs: $API/swagger-ui.html"
