// Delivery-contract check for deploy/. Runs in CI before anything is published.
// kubeconform proves the manifests are valid Kubernetes; this proves they are a
// complete delivery unit for this platform: immutable image, probes, resource
// bounds, a private metrics path, a secret contract that names vault entries,
// and a dashboard that is valid JSON in the observability namespace.
//
// usage: node scripts/validate-deploy.mjs

import { readFileSync } from "node:fs";
import { join } from "node:path";

const DEPLOY = "deploy";
const errors = [];

const read = (name) => {
  try {
    return readFileSync(join(DEPLOY, name), "utf8");
  } catch {
    errors.push(`deploy/${name} is missing`);
    return "";
  }
};

const expect = (condition, message) => {
  if (!condition) errors.push(message);
};

const APP_REPO = "ghcr.io/danieliyahu1/pr-guard";
const PINNED = /^ghcr\.io\/danieliyahu1\/pr-guard:sha-[0-9a-f]{40}@sha256:[0-9a-f]{64}$/;

const deployment = read("deployment.yaml");
const service = read("service.yaml");
const metricsService = read("metrics-service.yaml");
const scrape = read("vmservicescrape.yaml");
const externalSecret = read("externalsecret.yaml");
const configMap = read("configmap.yaml");
const dashboard = read("grafana-dashboard.yaml");
const namespace = read("namespace.yaml");

// --- image ----------------------------------------------------------------
const images = [...deployment.matchAll(/^[ \t]*image:[ \t]*(\S+)[ \t]*$/gm)].map((m) => m[1]);
expect(images.length === 1, `deployment must declare exactly 1 image, found ${images.length}`);
for (const image of images) {
  expect(PINNED.test(image), `image must be pinned to sha-<commit>@sha256:<digest>: '${image}'`);
  expect(!/:latest\b/.test(image), `image must not use the moving :latest tag: '${image}'`);
  expect(image.startsWith(`${APP_REPO}:`), `image must come from ${APP_REPO}`);
}

// --- container, probes, resources ----------------------------------------
const containerSection =
  deployment.split(/^ {6}containers:/m)[1]?.split(/^ {6}volumes:/m)[0] ?? "";
const appBlock =
  containerSection.split(/^ {8}- name: app\b/m)[1] ?? "";

expect(appBlock.length > 0, "deployment must define a container named app");
expect(appBlock.includes("startupProbe:"), "app needs a startupProbe");
expect(appBlock.includes("readinessProbe:"), "app needs a readinessProbe");
expect(appBlock.includes("livenessProbe:"), "app needs a livenessProbe");
expect(appBlock.includes("requests:"), "app needs resource requests");
expect(appBlock.includes("limits:"), "app needs resource limits");
expect(appBlock.includes("runAsUser: 10001"), "app must run as numeric UID 10001");
expect(appBlock.includes("runAsGroup: 10001"), "app must run as numeric GID 10001");
expect(appBlock.includes("containerPort: 8080"), "app must listen on 8080");
expect(appBlock.includes("containerPort: 9090"), "app must expose metrics on 9090");
expect(appBlock.includes("readOnlyRootFilesystem: true"), "app must run with a read-only rootfs");
for (const envName of ["GITHUB_WEBHOOK_SECRET", "GITHUB_APP_PRIVATE_KEY", "OPENCODE_API_KEY"]) {
  expect(appBlock.includes(envName), `app must receive ${envName}`);
}
expect(deployment.includes("runAsNonRoot: true"), "pod must run as non-root");
expect(
  /seccompProfile:\s*\n\s*type: RuntimeDefault/.test(deployment),
  "pod must use the RuntimeDefault seccomp profile",
);
expect(!deployment.includes("privileged: true"), "containers must not be privileged");
expect(
  /strategy:\s*\n\s*type: Recreate/.test(deployment),
  "deployment must use the Recreate strategy (one pod at a time on a small node)",
);
expect(
  deployment.includes("automountServiceAccountToken: false"),
  "the pod must not mount a service account token",
);

// --- services -------------------------------------------------------------
expect(service.includes("name: pr-guard"), "public Service must be named pr-guard");
expect(service.includes("type: ClusterIP"), "public Service must stay ClusterIP");
expect(!service.includes("9090"), "public Service must not publish the metrics port");
expect(
  metricsService.includes("app.kubernetes.io/component: metrics"),
  "metrics Service must carry the metrics component label",
);
expect(metricsService.includes("port: 9090"), "metrics Service must expose 9090");

// --- scrape ---------------------------------------------------------------
expect(scrape.includes("kind: VMServiceScrape"), "a VMServiceScrape must exist");
expect(scrape.includes("path: /actuator/prometheus"), "scrape path must be /actuator/prometheus");
expect(scrape.includes("port: metrics"), "scrape must target the metrics port");
expect(scrape.includes("jobLabel: app.kubernetes.io/name"), "scrape must set the job label");
expect(
  scrape.includes("app.kubernetes.io/component: metrics"),
  "scrape must select only the metrics Service",
);

// --- secrets --------------------------------------------------------------
expect(
  externalSecret.includes("kind: ClusterSecretStore") && externalSecret.includes("name: oci-vault"),
  "ExternalSecret must read from the oci-vault ClusterSecretStore",
);
expect(externalSecret.includes("name: pr-guard-secrets"), "ExternalSecret must target pr-guard-secrets");
for (const key of [
  "k3s-01-pr-guard-webhook-secret",
  "k3s-01-pr-guard-app-private-key",
  "k3s-01-pr-guard-opencode-api-key",
]) {
  expect(externalSecret.includes(key), `ExternalSecret must map vault entry ${key}`);
}
expect(!/-----BEGIN/.test(externalSecret), "ExternalSecret must never embed a private key");

// --- config ---------------------------------------------------------------
expect(configMap.includes('PORT: "8080"'), "config must set PORT=8080");
expect(configMap.includes('METRICS_PORT: "9090"'), "config must set METRICS_PORT=9090");
expect(configMap.includes("DATA_DIR: /data"), "config must set DATA_DIR=/data");

// --- namespace and dashboard ---------------------------------------------
expect(namespace.includes("name: pr-guard"), "Namespace manifest must create pr-guard");
expect(
  dashboard.includes("namespace: observability"),
  "dashboard ConfigMap must live in the observability namespace",
);
expect(dashboard.includes('grafana_dashboard: "1"'), "dashboard must carry the grafana_dashboard label");

const dashboardJson = dashboard.split("pr-guard-overview.json: |")[1];
if (!dashboardJson) {
  errors.push("dashboard ConfigMap must contain pr-guard-overview.json");
} else {
  try {
    const parsed = JSON.parse(dashboardJson.replace(/^ {4}/gm, ""));
    expect(typeof parsed.title === "string" && parsed.title.length > 0, "dashboard needs a title");
    expect(Array.isArray(parsed.panels) && parsed.panels.length > 0, "dashboard needs panels");
    const queries = parsed.panels.flatMap((panel) => panel.targets ?? []).map((t) => t.expr ?? "");
    expect(
      queries.some((expr) => expr.includes('job="pr-guard"')),
      'dashboard queries must filter on job="pr-guard"',
    );
    expect(
      queries.some((expr) => expr.includes("pr_guard_webhook_requests_total")),
      "dashboard must chart the webhook request metric",
    );
    expect(
      queries.some((expr) => expr.includes("pr_guard_jobs_processed_total")),
      "dashboard must chart processed jobs",
    );
  } catch (error) {
    errors.push(`dashboard JSON is invalid: ${error.message}`);
  }
}

if (errors.length > 0) {
  console.error("delivery contract violations:");
  for (const error of errors) console.error(`  - ${error}`);
  process.exit(1);
}

console.log("deploy/ satisfies the delivery contract");
