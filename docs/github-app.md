# Registering the PR Guard GitHub App

PRGD-8 covers the GitHub App identity, its webhook receiver, and minting
installation access tokens server-side.

## App settings

Use `github-app-manifest.json` (GitHub **Settings → Developer settings → GitHub
Apps → New GitHub App**, or the manifest flow) with these values:

| Setting | Value |
|---|---|
| Permissions | `contents: read`, `pull_requests: write`, `checks: write` |
| Events | `pull_request` (opened, synchronize, reopened) |
| Webhook URL | `https://<webhook-host>/webhook` |
| Webhook secret | random 32+ byte string, stored server-side only |

The manifest is the source of truth for the App permissions/events; update it
and the GitHub App together if they change.

## Server-side secrets

The App private key and webhook secret never live in Git. Create these entries
in OCI Vault (instance `k3s-01`); `deploy/externalsecret.yaml` maps them into the
`pr-guard-secrets` Kubernetes Secret:

| Vault entry | Env / secret key | Meaning |
|---|---|---|
| `k3s-01-pr-guard-webhook-secret` | `GITHUB_WEBHOOK_SECRET` | HMAC secret for `X-Hub-Signature-256` |
| `k3s-01-pr-guard-app-private-key` | `GITHUB_APP_PRIVATE_KEY` | PEM private key of the GitHub App |
| `k3s-01-pr-guard-opencode-api-key` | `OPENCODE_API_KEY` | Business-review model key |

`GITHUB_APP_ID` is non-secret and can be added to `deploy/configmap.yaml` (or
supplied via env).

## Webhook receiver

`POST /webhook` verifies the HMAC SHA-256 signature of the raw body against
`GITHUB_WEBHOOK_SECRET`, ignores anything except `pull_request` actions
`opened`, `synchronize`, and `reopened`, and enqueues by `repo#PR`. A newer push
cancels the older queued/running run for the same PR.

## Installation tokens

`InstallationTokenService.tokenFor(installationId)` builds a short-lived RS256
JWT (`iss` = `GITHUB_APP_ID`, `iat` = now − 60s, `exp` = now + 480s) signed with
the App private key and calls `POST /app/installations/{id}/access_tokens`.
Accepted key formats: PKCS#8 (`BEGIN PRIVATE KEY`) and GitHub's PKCS#1
(`BEGIN RSA PRIVATE KEY`).
