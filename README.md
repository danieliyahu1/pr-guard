# pr-guard

GitHub App that reviews pull requests for small teams: a deterministic
**quality gate** (CRAP + duplication on changed lines) and an advisory
**business-logic review**. Installed on a repository through the GitHub App —
no workflow files, no secrets, no YAML in the user's repository. Runs on the
OCI VM.

The service is **Spring Boot 4 / Java 21 / Maven** (same conventions as
keren-job): Maven wrapper, Spring WebMVC, Actuator + Micrometer Prometheus on a
dedicated internal port, JUnit tests. Python is used only for
`scripts/quality_gate.py`.

## Architecture

```
GitHub (pull_request webhook)
   -> webhook service (verify HMAC signature, enqueue, newest push for a PR
      supersedes older runs)
   -> serial worker (PRGD-9: clone PR, run quality gate + business review)
   -> GitHub API (check run + PR comment) via App installation token
```

One arm64 image on the k3s VM, deployed from `deploy/` by Argo CD. The Spring
Boot webhook API serves `:8080`; Actuator health probes and `/actuator/prometheus`
live on the internal `:9090` management port.

## Project layout

```
src/main/java/com/danieliyahu1/prguard/
├── PrGuardApplication.java
├── config/PrGuardProperties.java      environment / ConfigMap / Secret binding
├── webhook/
│   ├── WebhookController.java         POST /webhook
│   ├── WebhookService.java            verify, filter, enqueue, metrics
│   ├── WebhookSignature.java          X-Hub-Signature-256 HMAC check
│   ├── PullRequestEventParser.java    pull_request (opened/synchronize/reopened)
│   └── PullRequestJob.java
├── queue/SerialJobQueue.java          serial queue, newer push cancels older
└── worker/
    ├── JobHandler.java                job processing contract
    ├── WorkerJobHandler.java          clean workspace, clone PR, run gate, cleanup
    ├── GitCliRepositoryCloner.java    fetch refs/pull/N/head + base branch with token
    ├── ProcessQualityGate.java        runs scripts/quality_gate.py (exit 0/1/3)
    └── JobWorker.java                 single background worker thread
src/main/resources/application.properties
src/test/java/...                      unit + component tests
scripts/
├── quality_gate.py                    deterministic gate moved from keren-job
├── update-manifest.mjs                CI image pin
└── validate-deploy.mjs                delivery-contract check for deploy/
business-review.yaml                   advisory business-review prompt and model
deploy/                                namespace, Deployment, Services, ConfigMap,
                                       ExternalSecret, VMServiceScrape, dashboard
argocd/application.yaml                Argo CD Application manifest for oci-k3s-starter
Dockerfile                             multi-stage Maven build, arm64 runtime
```

## Tickets

The MVP work is tracked in Plane project **PR Guard (PRGD)**:

| Ticket | Scope |
|---|---|
| PRGD-7 | Initial pr-guard repo scaffold (this repo) |
| PRGD-8 | Register GitHub App + webhook receiver |
| PRGD-9 | Worker: clone PR + quality gate + serial queue |
| PRGD-10 | Business review step + comment |
| PRGD-11 | Check runs and result formatting |
| PRGD-12 | Deploy service to OCI VM |

The worker handler (`LoggingJobHandler`) is a placeholder until PRGD-9 wires in
clone/gate/review/posting.

## Run locally

```bash
./mvnw spring-boot:run
# or
./mvnw verify
```

Configuration comes from environment variables:

| Variable | Meaning |
|---|---|
| `GITHUB_WEBHOOK_SECRET` | HMAC secret configured on the GitHub App webhook |
| `GITHUB_APP_ID` | GitHub App id |
| `GITHUB_APP_PRIVATE_KEY` | App private key PEM, server-side only |
| `OPENCODE_API_KEY` | Credential for the business-review agent |
| `PORT` | Public HTTP port (default `8080`) |
| `METRICS_PORT` | Internal Actuator/metrics port (default `9090`) |
| `WORKER_ENABLED` | Start the background serial worker (default `true`) |
| `QUALITY_GATE_SCRIPT` | Path to `scripts/quality_gate.py` (default `/app/scripts/quality_gate.py`) |
| `QUALITY_GATE_PYTHON` | Python with crapper/dryer installed (default `/opt/quality-gate/bin/python`) |
| `WORKSPACE_ROOT` | Per-job clean clone/workspace root (default `/data/workspaces`) |
| `BUSINESS_REVIEW_CONFIG` | Path to `business-review.yaml` (default `/app/business-review.yaml`) |
| `OPENCODE_COMMAND` | OpenCode CLI binary (default `opencode`) |

## Deploy

1. `publish.yaml` runs on every push to `main`: verifies tests and the delivery
   contract, builds and smoke-tests the `linux/arm64` image, publishes it to
   `ghcr.io/danieliyahu1/pr-guard`, pins the commit SHA + digest into
   `deploy/deployment.yaml`, and commits that pin back to `main`.
2. Argo CD watches `deploy/`. Register the application once by copying
   `argocd/application.yaml` to `kubernetes/applications/pr-guard.yaml` in
   `oci-k3s-starter`.
3. Secrets never live in Git. `deploy/externalsecret.yaml` maps three OCI Vault
   entries through the `oci-vault` ClusterSecretStore:
   `k3s-01-pr-guard-webhook-secret`, `k3s-01-pr-guard-app-private-key`,
   `k3s-01-pr-guard-opencode-api-key`.

## Monitoring

- `/actuator/health/liveness`, `/actuator/health/readiness`, and
  `/actuator/prometheus` on internal port `9090`.
- Metrics emitted: `pr_guard_webhook_requests_total`,
  `pr_guard_jobs_enqueued_total`, `pr_guard_jobs_superseded_total`,
  `pr_guard_jobs_processed_total`, `pr_guard_queue_depth`, plus JVM/process
  metrics from Actuator.
- `VMServiceScrape pr-guard` scrapes it every 20 s as `job="pr-guard"`.
- Grafana dashboard `pr-guard / Overview` (ConfigMap in `observability`).
