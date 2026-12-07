#!/usr/bin/env bash
# End-to-end demo against the docker compose stack:
#   zones -> detections (REST + Kafka) -> alerts -> escalation -> case workflow -> audit -> notifications
#
#   ./gradlew build -x test && docker compose up --build -d && ./scripts/demo.sh
#
# Needs: curl, jq, docker compose. Zone boundaries are SIMPLIFIED BOXES for illustration,
# not the legal EEZ / IEZ / concession boundaries.
set -euo pipefail

API=${API:-http://localhost:8080}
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

bold "Dark vessel inside the IEZ, published to Kafka (as the Python/GFW ingester would)"
VESSEL="{\"detectionId\":\"sar-$RUN\",\"sweepId\":\"gfw-$RUN\",\"domain\":\"FISHING\",\"detectedAt\":\"${DAY}T06:12:00Z\",
  \"imageryStart\":\"$DAY\",\"imageryEnd\":\"$DAY\",\"lat\":5.02,\"lon\":-0.81,\"areaKm2\":0,\"kind\":\"SAR_VESSEL\",
  \"confidence\":0.93,\"vessel\":{\"aisMatched\":false,\"lengthM\":42,\"source\":\"GFW_SAR\"}}"
echo "$VESSEL" | tr -d '\n' | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server localhost:9092 --topic zurigeo.detections.v1
for _ in $(seq 1 20); do
  DARK=$(call GET "/api/detections?domain=FISHING&size=50" "$ANALYST" \
    | jq -r --arg id "sar-$RUN" '.content[] | select(.detectionId == $id) | .alertId')
  [ -n "$DARK" ] && break; sleep 1
done
call GET "/api/alerts/$DARK" "$ANALYST" | jq -r '"  alert #\(.id) [\(.severity)] \(.type)\n  \(.message)"'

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
docker compose logs notification-service 2>/dev/null | grep 'notifications' | tail -6 | sed 's/^.*notifications *: /  /'

bold "Done. API docs: $API/swagger-ui.html"
