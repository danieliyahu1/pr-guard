# pr-guard

GitHub App that reviews pull requests for small teams: a deterministic
**quality gate** (CRAP + duplication on changed lines) and an advisory
**business-logic review**. Installed on a repository through the GitHub App —
no workflow files, no secrets, no YAML in the user's repository. Runs on the
OCI VM.

## Architecture

```
GitHub (pull_request webhook)
   -> webhook service (verify HMAC signature, enqueue, newest push for a PR
      supersedes older runs)
   -> serial worker (PRGD-9: clone PR, run quality gate + business review)
   -> GitHub API (check run + PR comment) via App installation token
```

One arm64 image on the k3s VM, deployed from `deploy/` by Argo CD. The
FastAPI webhook API serves `:8080`; Prometheus metrics and probes live on the
internal `:9090` port.

## Project layout

```
pr_guard/
├── app.py            FastAPI app: /webhook (HMAC verification, enqueue), /healthz
├── events.py         signature check + pull_request event parsing
├── queue.py          serial queue; newer push for same repo+PR cancels older
├── metrics.py        Prometheus text metrics (no external client)
├── metrics_server.py internal :9090 server for /metrics and /healthz
├── config.py         environment settings
└── __main__.py       entrypoint (webhook API + metrics server)
scripts/
├── quality_gate.py   deterministic gate moved from keren-job (CRAP 10 / duplication 0.8)
├── update-manifest.mjs  CI image pin
└── validate-deploy.mjs  delivery-contract check for deploy/
business-review.yaml  advisory business-review prompt and model
deploy/               namespace, Deployment, Services, ConfigMap, ExternalSecret,
                      VMServiceScrape, Grafana dashboard
argocd/application.yaml  Argo CD Application manifest to register in oci-k3s-starter
Dockerfile            arm64 image: JDK 21 + Maven + Python service
tests/                unit + component tests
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

The worker handler in `pr_guard/app.py` is a logging placeholder until PRGD-9
wires in clone/gate/review/posting.

## Run locally

```bash
python -m venv .venv
. .venv/bin/activate        # Windows: .venv\Scripts\activate
pip install -e ".[dev]"
pytest
GITHUB_WEBHOOK_SECRET=dev-secret python -m pr_guard
```

The webhook listens on `http://localhost:8080/webhook`; metrics and health are
on `http://localhost:9090/metrics` and `/healthz`.

## Configuration

| Variable | Meaning |
|---|---|
| `GITHUB_WEBHOOK_SECRET` | HMAC secret configured on the GitHub App webhook |
| `GITHUB_APP_ID` | GitHub App id |
| `GITHUB_APP_PRIVATE_KEY` | App private key PEM, server-side only |
| `OPENCODE_API_KEY` | Credential for the business-review agent |
| `PORT` | Public HTTP port (default `8080`) |
| `METRICS_PORT` | Internal metrics/probe port (default `9090`) |
| `DATA_DIR` | Writable scratch directory for job workspaces (default `/data`) |
| `LOG_LEVEL` | Log level (default `info`) |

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

- `/metrics` on internal port `9090` exposes `pr_guard_webhook_requests_total`,
  `pr_guard_jobs_enqueued_total`, `pr_guard_jobs_superseded_total`,
  `pr_guard_jobs_processed_total`, `pr_guard_queue_depth`, and
  `pr_guard_build_info`.
- `VMServiceScrape pr-guard` scrapes it every 20 s as `job="pr-guard"`.
- Grafana dashboard `pr-guard / Overview` (ConfigMap in `observability`).
