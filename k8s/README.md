# Kubernetes manifests

Kustomize, no templating engine: one environment-neutral base and two overlays.

```
k8s/
├── base/                 the three services and the console, production defaults
└── overlays/
    ├── local/            Docker Desktop / kind / minikube: in-cluster PostGIS + Kafka, dev secrets
    └── aws/              EKS in af-south-1 with MSK, RDS and Secrets Manager
```

Render without applying: `kubectl kustomize k8s/overlays/<env>`.

## What the base gives every service

| Concern | How |
|---|---|
| Least privilege | Non-root (uid 10001; the console's nginx runs as 101), read-only root filesystem, all capabilities dropped, seccomp `RuntimeDefault`, no service-account token mounted. The namespace enforces the `restricted` Pod Security Standard. |
| Health | `startupProbe` (Flyway and JPA boot), `readinessProbe` (stop traffic when the DB is unreachable), `livenessProbe` (restart when stuck). vessel-tracking's liveness includes the **Kafka Streams state**, so a dead streams engine restarts the pod instead of idling. |
| Zero-downtime deploys | `maxUnavailable: 0` rolling updates, a `preStop` pause so the load balancer drops the pod first, graceful shutdown, PodDisruptionBudgets for node drains. |
| Resources | Memory requests and limits on every container; no CPU limit (CPU throttling hurts JVM latency). Heap sized from the container limit via `JAVA_TOOL_OPTIONS`. |
| Network | Default-deny ingress; only the API and the console are reachable from outside the namespace, plus metrics scraping from a namespace labelled `monitoring=enabled`. |
| Config | One generated ConfigMap (a content-hash suffix makes changes roll the pods); credentials only in Secrets. |

**vessel-tracking-service is a StatefulSet** with a persistent volume for its RocksDB state. A restarted
pod reopens its local state and resumes in seconds, instead of rebuilding it from the changelog topics.
Its heap gets 50% of the memory limit (not 75%), because RocksDB allocates outside the heap.

**notification-service has no autoscaler:** Kafka assigns at most one consumer per partition, so
replicas beyond the partition count would sit idle. Scale partitions and replicas together.

## Local (Docker Desktop)

```bash
./gradlew build -x test && docker compose build      # Docker Desktop's cluster shares these images
kubectl apply -k k8s/overlays/local
kubectl -n zurigeo get pods -w                        # wait for all pods to be Running
kubectl -n zurigeo port-forward svc/enforcement-service 8080:8080 &
kubectl -n zurigeo port-forward svc/console 3000:8080 &        # console at http://localhost:3000
KAFKA_EXEC="kubectl -n zurigeo exec -i kafka-0 --" \
NOTIFY_LOGS="kubectl -n zurigeo logs deploy/notification-service" ./scripts/demo.sh
kubectl delete -k k8s/overlays/local                  # tear down (deletes the namespace and volumes)
```

The local overlay relaxes Pod Security to `baseline`, because the PostGIS image starts as root.

## AWS (EKS)

Target: EKS in **af-south-1** (Cape Town, the closest region to Ghana), Amazon MSK (TLS), RDS for
PostgreSQL with PostGIS (TLS), secrets in AWS Secrets Manager.

**Cluster prerequisites:** AWS Load Balancer Controller, External Secrets Operator, metrics-server, the
EBS CSI driver with a `gp3` StorageClass.

**AWS resources:** ECR repositories `zurigeo/<service>` and `zurigeo/console`; an MSK cluster (3 brokers); an RDS PostgreSQL
instance with the `postgis` extension available (Flyway runs `CREATE EXTENSION`); an ACM certificate;
these Secrets Manager entries:

| Secret | Keys | Used by |
|---|---|---|
| `zurigeo/prod/rds` | `username`, `password` (the RDS-managed secret works as is) | enforcement |
| `zurigeo/prod/jwt` | `secret` (HMAC key shared with the token issuer, ≥ 32 bytes) | enforcement |
| `zurigeo/prod/notify` | `webhook-url` (optional) | notification |

and an IAM role `zurigeo-secrets-reader` (IRSA) allowed `secretsmanager:GetSecretValue` on
`zurigeo/prod/*`. No AWS keys are stored in the cluster.

**Fill in the placeholders,** then apply:

```bash
kubectl kustomize k8s/overlays/aws | grep -oE '<[A-Z_0-9]+>' | sort -u   # what is left to fill in
kubectl apply -k k8s/overlays/aws
```

What the overlay adds over the base: ECR image names; MSK and RDS endpoints with TLS; Kafka topic
replication factor 3; an HPA for the API (2–6 replicas on CPU); replicas spread across availability
zones and nodes; a Kafka Streams standby replica (fail-over without replaying state); `gp3` state
volumes; an internet-facing ALB on HTTPS (TLS 1.3 policy) routing `/api` to the API (health-checked on
its readiness endpoint) and everything else to the console; and the network policies of both narrowed
to the VPC CIDR the ALB connects from.

**Known gaps for a real production rollout:** MSK IAM authentication (needs `aws-msk-iam-auth`), RDS
`sslmode=verify-full` with the CA bundle baked into the image, Prometheus/Grafana and log shipping, and
a GitOps pipeline (Argo CD or Flux) instead of `kubectl apply`.

## Validation

Both overlays were validated with a server-side dry run against a live cluster (Kubernetes 1.24), apart
from the External Secrets custom resources, which need the operator's CRDs installed.

The local overlay was deployed to Docker Desktop (Kubernetes 1.24): all pods came up Ready without
restarts and the full demo passed. Deleting `vessel-tracking-service-0` brought it back on the same
volume with its RocksDB state intact, and it went on correlating new detections. Inside the pod the root
filesystem is read-only and the process runs as uid 10001.
