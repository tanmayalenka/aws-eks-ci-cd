# Platform — Java Microservices on EKS with GitOps

Two Spring Boot microservices (`document-service`, `ai-service`) running on Amazon EKS,
backed by S3, RDS PostgreSQL, and Bedrock, delivered through a GitOps pipeline built on
GitLab CI, Amazon ECR, Helm, ArgoCD, and ArgoCD Image Updater.

**Core principle:** CI never touches the cluster. It produces one immutable, scanned
image per commit. The cluster is reconciled exclusively by ArgoCD from Git.

---

## Table of Contents

1. [Architecture](#architecture)
2. [The Golden Path](#the-golden-path)
3. [Repository Layout](#repository-layout)
4. [Prerequisites](#prerequisites)
5. [Quickstart](#quickstart)
6. [Phase Reference](#phase-reference)
7. [Common Tasks](#common-tasks)
8. [Configuration Reference](#configuration-reference)
9. [Troubleshooting](#troubleshooting)
10. [Placeholders to Replace](#placeholders-to-replace)

---

## Architecture

```
┌──────────────────┐         REST          ┌───────────────────┐
│   ai-service     │ ────────────────────▶ │ document-service  │
│   (Spring Boot)  │                       │   (Spring Boot)   │
└────────┬─────────┘                       └─────────┬─────────┘
         │                                           │
         │ Bedrock InvokeModel                       │ S3 Put/Get
         │                                           │ RDS (JDBC)
         ▼                                           ▼
   ┌──────────┐                              ┌───────────────┐
   │ Bedrock  │                              │  S3 + RDS     │
   └──────────┘                              └───────────────┘
         ▲                                           ▲
         └──────────── IRSA / Pod Identity ──────────┘
                      (per-service IAM role)
```

| Service | Ports (app / mgmt) | AWS surface | Persistence |
|---|---|---|---|
| `document-service` | 8080 / 8081 | S3 read/write | RDS PostgreSQL (Flyway) |
| `ai-service` | 8080 / 8081 | Bedrock `InvokeModel` | stateless |

Each service runs in its own namespace with its own IRSA ServiceAccount, its own Helm
chart, and its own GitLab CI child pipeline. There are no static AWS credentials in code,
images, or Git.

---

## The Golden Path

This is the entire delivery workflow. Every change — code, config, or image — follows it.

```
 Developer commits to a feature branch
              │
              ▼
 ┌────────────────────────────────────────────────┐
 │ GitLab CI — merge request pipeline             │
 │   test → helm lint → build → scan              │
 │   (no AWS access; cannot push)                 │
 └────────────────────────────────────────────────┘
              │  reviewed & merged to main
              ▼
 ┌────────────────────────────────────────────────┐
 │ GitLab CI — main pipeline                      │
 │   test → build → scan → push to ECR            │
 │   tag: sha-<commit-short-sha>                  │
 │   (OIDC → temporary AWS creds; no keys)        │
 └────────────────────────────────────────────────┘
              │  image lands in ECR
              ▼
 ┌────────────────────────────────────────────────┐
 │ ArgoCD Image Updater (runs in-cluster)         │
 │   polls ECR ~2m → detects new sha tag          │
 │   commits tag into gitops/envs/dev/*.yaml      │
 └────────────────────────────────────────────────┘
              │  Git commit
              ▼
 ┌────────────────────────────────────────────────┐
 │ ArgoCD (runs in-cluster)                       │
 │   detects commit → renders service Helm chart  │
 │   → applies to EKS → rolling update            │
 └────────────────────────────────────────────────┘
              │
              ▼
         Live on EKS
```

**Invariants this design guarantees:**

- The image tested in CI is byte-identical to the image running in the cluster (SHA tags, immutable ECR).
- A failing security scan produces **no ECR tag**, so Image Updater can never promote it.
- Every cluster change is a Git commit, so `git revert` is a rollback.
- CI holds no cluster credentials; ArgoCD holds no CI secrets.
- A bug in one service's Helm chart cannot break the other service.

---

## Repository Layout

```
platform-repo/
├── README.md
├── .gitlab-ci.yml                        # parent pipeline (validate + triggers)
├── .yamllint
├── .gitlab/ci/
│   ├── templates.yml                     # shared job templates (maven, dind, trivy)
│   ├── document-service.yml              # child pipeline
│   └── ai-service.yml                    # child pipeline
│
├── terraform/                            # Phase 1 — AWS foundation
│   ├── main.tf  variables.tf  outputs.tf
│   ├── network.tf  eks.tf  rds.tf  ecr.tf
│   ├── iam.tf                            # IRSA roles + inline policies
│   └── service-accounts.tf               # namespaces + annotated ServiceAccounts
│
├── services/                             # Phase 2 — application code
│   ├── document-service/
│   │   ├── Dockerfile  .dockerignore  pom.xml
│   │   └── src/main/java/...             # S3 + JPA + Flyway
│   └── ai-service/
│       ├── Dockerfile  .dockerignore  pom.xml
│       └── src/main/java/...             # RestClient + BedrockRuntime
│
├── charts/                               # Phase 3 — one chart per service
│   ├── document-service/
│   │   ├── Chart.yaml  values.yaml
│   │   └── templates/{deployment,service,serviceaccount,configmap,_helpers}.yaml
│   └── ai-service/
│       ├── Chart.yaml  values.yaml
│       └── templates/{deployment,service,serviceaccount,_helpers}.yaml
│
├── gitops/                               # Phase 3 — ArgoCD source of truth
│   ├── applicationset.yaml               # 4 Applications (2 services × 2 envs)
│   └── envs/
│       ├── dev/{document-service,ai-service}.yaml
│       └── prod/{document-service,ai-service}.yaml
│
└── docker-compose.local.yml              # Phase 2 — local Postgres + LocalStack
```

> **Note on the charts:** each service owns its own chart under `charts/<service>/`. The
> two charts are intentionally independent so a change to one service's Deployment,
> ServiceAccount annotations, probes, or env wiring cannot affect the other. They happen
> to look similar today because both services share a runtime contract, but they are
> free to diverge (e.g. a sidecar, a StatefulSet, a different probe path) without
> coordination. Environment-specific values still live separately under `gitops/envs/`
> so the same chart promotes across dev and prod unchanged.

---

## Prerequisites

| Tool | Version | Purpose |
|---|---|---|
| Terraform | ≥ 1.11 | Phase 1 provisioning (required by RDS module v7) |
| AWS CLI | v2 | EKS auth, ECR inspection |
| `kubectl` | ≥ 1.30 | Cluster access |
| Helm | 3.16.x | Chart linting locally; CI pins this |
| Docker + buildx | 27.x | Local builds |
| `argocd` CLI | ≥ 2.12 | Application inspection |
| Java | 21 | Local service development |
| Maven | 3.9 | Local builds |

You also need:

- An EKS cluster ≥ 1.30 (Nitro instances — required for IRSA).
- ArgoCD installed in the cluster (`argocd` namespace).
- ArgoCD Image Updater installed with ECR access (see [Image Updater config](#argocd-image-updater)).
- A GitLab project with **OIDC → AWS IAM federation** configured (see [CI authentication](#ci-authentication-oidc)).

---

## Quickstart

### First-time bring-up (in order)

```bash
# ─────────────────────────────────────────────────────────────
# 1. Provision AWS foundation
# ─────────────────────────────────────────────────────────────
cd terraform/

# Bootstrap in two steps — the Kubernetes provider needs the cluster to exist first.
terraform init
terraform apply -target=module.vpc -target=module.eks -target=module.rds \
                -target=aws_ecr_repository.services \
                -target=module.irsa_document_service \
                -target=module.irsa_ai_service

aws eks update-kubeconfig --name <cluster_name> --region us-east-1
terraform apply           # completes namespaces + IRSA ServiceAccounts

# Verify IRSA wiring
kubectl get sa -n document-service document-service-sa -o yaml | grep role-arn
kubectl get sa -n ai-service ai-service-sa -o yaml | grep role-arn

# ─────────────────────────────────────────────────────────────
# 2. Install ArgoCD + Image Updater
# ─────────────────────────────────────────────────────────────
# (ArgoCD installed per your org's standard; Image Updater per "Image Updater config" below)

# ─────────────────────────────────────────────────────────────
# 3. Register the ApplicationSet
# ─────────────────────────────────────────────────────────────
kubectl apply -f gitops/applicationset.yaml
# Applications will be OutOfSync until the first images land in ECR.

# ─────────────────────────────────────────────────────────────
# 4. Trigger first builds
# ─────────────────────────────────────────────────────────────
git commit --allow-empty -m "chore: initial build" && git push origin main
# Watch GitLab CI → ECR → Image Updater → ArgoCD sync → rollout.
```

### Local development (no AWS required)

```bash
docker compose -f docker-compose.local.yml up --build -d

# Wait for readiness
watch -n1 'curl -s localhost:8081/actuator/health/readiness | jq -r .status'

# Create the LocalStack S3 bucket
aws --endpoint-url=http://localhost:4566 s3 mb s3://documents-local

# Upload
curl -s -F "file=@README.md" -H "X-User: tester" \
  http://localhost:8080/api/v1/documents | tee /tmp/doc.json

# Summarize (Bedrock is stubbed locally; full path verified on EKS)
DOC_ID=$(jq -r .id /tmp/doc.json)
curl -s -X POST http://localhost:8082/api/v1/ai/summarize/$DOC_ID | jq .
```

---

## Phase Reference

### Phase 1 — AWS Foundation (`terraform/`)

Provisions everything the cluster and services depend on.

| Resource | Details |
|---|---|
| VPC | 3 AZs, private subnets for nodes + RDS, single NAT (cost-optimized for dev) |
| EKS | 1.31, managed node group on `m6i.large` (Nitro), OIDC provider enabled |
| RDS | PostgreSQL 16.13, `db.t3.medium`, private subnets, encrypted |
| ECR | Two repositories, `IMMUTABLE` tags, scan-on-push, 30-image lifecycle |
| IRSA | One IAM role per service, trusted only for its own namespace+SA |
| K8s | Namespaces `document-service`, `ai-service`; annotated ServiceAccounts |

**Key files:** `iam.tf` (least-privilege policies), `service-accounts.tf` (IRSA annotations).

### Phase 2 — Application Code (`services/`)

Two Spring Boot 3.4.4 / Java 21 services using AWS SDK v2 (`2.29.52`).

- **`document-service`** — multipart upload to S3, metadata in Postgres via JPA + Flyway. Endpoints under `/api/v1/documents`.
- **`ai-service`** — calls `document-service` over HTTP, sends content to Bedrock Claude 3.5 Sonnet, returns summary. Endpoint `/api/v1/ai/summarize/{id}`.

**Runtime contract (shared by both):**
- App port `8080`, management port `8081`.
- Actuator liveness/readiness on `/actuator/health/{liveness,readiness}`.
- Graceful shutdown, 20s phase timeout.
- Default AWS credentials chain (picks up IRSA automatically — no code change needed).
- Multi-stage Dockerfile → layered jar (`jarmode=layertools`), non-root `app` user, Alpine JRE.

### Phase 3 — GitOps (`charts/` + `gitops/`)

Each service has its own Helm chart under `charts/<service>/`. The chart is
environment-agnostic: anything that differs between dev and prod — image tag, IRSA role
ARN, RDS endpoint, S3 bucket, replica count, resources — comes from
`gitops/envs/{env}/<service>.yaml`. The same chart promotes across environments without
modification.

- **Charts:** `charts/document-service/` and `charts/ai-service/`, each with its own `templates/` and `values.yaml`.
- **ApplicationSet:** list generator producing 4 Applications (`{service}-{env}`), each pointing `source.path` at `charts/{{service}}`.
- **Image Updater:** `update-strategy: newest-build`, `write-back-method: git`, `write-back-target: helm:<valuesFile>`.
- **Rollout tuning:** `maxUnavailable: 0` / `maxSurge: 1`, `preStop` sleep 10s, `terminationGracePeriodSeconds: 30`, `startupProbe` with `failureThreshold: 30` (tolerates slow JVM + Flyway).

### Phase 4 — CI (`.gitlab-ci.yml` + `.gitlab/ci/`)

Parent-child pipeline topology with `rules:changes` so each service builds independently.

- **OIDC → AWS:** no static keys; role assumable only from the protected `main` ref.
- **Ordering:** `build → scan → push`. Trivy scans a local tar; a failing scan means no ECR tag exists.
- **Tags:** `sha-$CI_COMMIT_SHORT_SHA` only. Never `latest` (ECR is IMMUTABLE).
- **Artifacts:** JUnit reports, CycloneDX SBOM per build.

### Phase 5 — Operations (ongoing)

Verification of IRSA from running pods, in-cluster `ai-service → document-service` DNS,
production promotion policy, and rollback drills. See [Common Tasks](#common-tasks).

---

## Common Tasks

### Make a code change

1. Branch, commit, open a merge request.
2. MR pipeline runs `test → helm lint → build → scan`. It cannot push to ECR.
3. Review, merge to `main`.
4. `main` pipeline re-runs, pushes `sha-<short>` to ECR.
5. Image Updater commits the tag to `gitops/envs/dev/<service>.yaml` (~2 min).
6. ArgoCD syncs, rollout completes.

```bash
# Watch the loop
argocd app get document-service-dev
git log --oneline -- gitops/envs/dev/
kubectl -n document-service rollout status deploy/document-service
```

### Promote to production

By design, `main` only updates the **dev** values file. Production is a deliberate step.

```bash
# Take the SHA that passed dev (identical image, no rebuild)
SHA=$(yq '.image.tag' gitops/envs/dev/document-service.yaml)

# Edit the prod file on a branch
git checkout -b promote/document-service-$SHA
yq -i ".image.tag = \"$SHA\"" gitops/envs/prod/document-service.yaml
git commit -am "promote(document-service): $SHA → prod"
git push origin HEAD
# Open MR, get review, merge. ArgoCD applies it on merge.
```

To automate promotion later, add a second Image Updater annotation on the prod Application
with a tighter update strategy, or a dedicated promotion job. The manual PR is the default
because it creates a review gate.

### Roll back

```bash
# Find the commit Image Updater made (or the promotion commit)
git log --oneline -- gitops/envs/prod/document-service.yaml

# Revert it — ArgoCD reconciles the previous state automatically
git revert <commit-sha>
git push origin main
```

No `kubectl rollout undo`, no manual Helm. Git is the state.

### Change one service's chart

Charts are independent, so a chart change touches one service only.

```bash
# Example: add a PodDisruptionBudget to document-service only
vim charts/document-service/templates/pdb.yaml
helm template charts/document-service \
  -f gitops/envs/dev/document-service.yaml | kubectl diff -f -
git commit -am "feat(document-service): add PDB" && git push
# ArgoCD syncs document-service-{dev,prod} on merge; ai-service is untouched.
```

A bad chart change to `document-service` cannot break `ai-service`.

### Add a third microservice

1. Add `services/<name>/` (source + Dockerfile) and `.gitlab/ci/<name>.yml`.
2. Add a parent trigger job in `.gitlab-ci.yml` with `rules:changes` for that path.
3. Add `charts/<name>/` — start by copying `charts/ai-service/` and adjusting `Chart.yaml`, `values.yaml`, and templates.
4. Add `gitops/envs/{dev,prod}/<name>.yaml`.
5. Add an entry to the ApplicationSet `list` generator (service, env, namespace, valuesFile).
6. Add an ECR repository + IRSA role + namespace/ServiceAccount in Terraform.

### Verify IRSA from inside a pod

```bash
kubectl -n document-service exec deploy/document-service -- \
  env | grep -E 'AWS_ROLE_ARN|AWS_WEB_IDENTITY_TOKEN_FILE'

# Should list the bucket — proves S3 access works end to end
kubectl -n document-service exec deploy/document-service -- \
  aws s3 ls s3://<dev-bucket>/documents/ --region us-east-1
```

---

## Configuration Reference

### CI authentication (OIDC)

| Item | Value |
|---|---|
| Token audience (`aud`) | `sts.amazonaws.com` |
| Trust policy `sub` | `project_path:mygroup/platform-repo:ref_type:branch:ref:main` |
| CI variable | `AWS_ROLE_ARN` (protected) |
| Session duration | 1800s |

The `aud` value **must match** both the IAM OIDC provider and the trust policy condition.
A mismatch is the most common cause of `InvalidIdentityToken`.

### Image tagging

| Tag | Pushed | Notes |
|---|---|---|
| `sha-<short>` | Every `main` build | What Image Updater picks up (`newest-build`) |
| `latest` | Never | ECR immutability rejects it |
| `mr-<iid>` | Never pushed | MR pipelines have no AWS access |

### ArgoCD Image Updater

| Setting | Value |
|---|---|
| Registry | ECR, via `ecr-login.sh` credential helper (calls `aws ecr get-authorization-token`) |
| Update strategy | `newest-build` |
| Write-back method | `git` (not `argocd`) |
| Write-back target | `helm:gitops/envs/{env}/{service}.yaml` |
| Poll interval | Default (~2 min) |

`write-back-method: git` is essential — the default `argocd` method patches the Application
imperatively, which conflicts with the ApplicationSet managing that resource from Git.

### Helm values precedence

ArgoCD renders `charts/<service>` with `valueFiles` resolved relative to the chart path:

```
charts/<service>/values.yaml                        # chart defaults
../../gitops/envs/<env>/<service>.yaml              # environment + service overrides (wins)
```

Later files override earlier ones. The `../../` prefix walks from `charts/<service>/` back
to the repo root. Each service's `values.yaml` holds only chart-shape defaults (probe
tuning, strategy, resource shape); anything that identifies an environment or service
identity lives in `gitops/envs/`.

### Ports and probes

| Port | Use |
|---|---|
| 8080 | Application traffic (Service targetPort) |
| 8081 | Management — all probes hit `/actuator/health/*` here |

Probes on a separate port keep liveness/readiness checks off the request path.

---

## Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| Pod can't reach S3/Bedrock (`AccessDenied`) | IRSA annotation missing on the ServiceAccount | `kubectl get sa -n <ns> <sa> -o yaml` — must show `eks.amazonaws.com/role-arn` |
| IRSA still failing after annotation | OIDC provider not associated with cluster, or trust policy `sub` mismatch | Check `aws eks describe-cluster --query cluster.identity.oidc` and the role's trust policy |
| Image Updater never commits | ECR credential helper, Git credentials, or `write-back-method` wrong | Check Image Updater logs; confirm `write-back-method: git`; confirm the pod's IRSA role can `ecr:DescribeImages` |
| Image Updater commits to `argocd` API instead of Git | Missing `write-back-method: git` annotation | Add it to the ApplicationSet template annotations |
| ArgoCD `OutOfSync` — chart render fails | Relative `valueFiles` path is wrong | Paths are relative to `source.path`; confirm `../../gitops/envs/...` |
| Chart applies to the wrong service | ApplicationSet `source.path` points at the wrong chart | Confirm `source.path: 'charts/{{service}}'` and that `charts/<service>/` exists |
| GitLab CI: `InvalidIdentityToken` | `aud` claim mismatch | `aud` must be `sts.amazonaws.com` in both the job and the trust policy |
| GitLab CI: `AccessDenied` on `ecr:PutImage` | Pipeline running on a non-`main` ref | Push job only runs on `$CI_DEFAULT_BRANCH`; confirm branch protection |
| Push rejected: tag exists / mutability | Trying to push a non-unique tag (e.g. `latest`) | Only `sha-<short>` is valid against an IMMUTABLE repo |
| Trivy fails on a base-image CVE | Upstream image has a `HIGH`/`CRITICAL` vuln | Bump `eclipse-temurin:21-jre-alpine`; if unavoidable and triaged, add a `.trivyignore` entry with a comment |
| Pods stuck `Init`/`CrashLoop` during startup | Flyway migration or slow JVM exceeds `startupProbe` budget | Increase `probes.startup.failureThreshold` in that service's chart `values.yaml`; check `kubectl logs` for Flyway errors |
| 502s during rollout | In-flight requests killed before drain | Confirm `preStop` sleep and `terminationGracePeriodSeconds: 30` are present in the rendered Deployment |
| `ai-service` 500 on `/summarize` | Cannot reach `document-service` | Verify `DOCUMENT_SERVICE_URL` and that `document-service.document-service.svc.cluster.local` resolves from the pod |
| One service's chart change is breaking the other | Charts have drifted into sharing templates | Each service must render from its own `charts/<service>/`; check `source.path` in the ApplicationSet |

---

## Placeholders to Replace

The repo ships with placeholder values. Replace these before the first real apply:

| Placeholder | Appears in |
|---|---|
| `123456789012` | Terraform outputs, `gitops/envs/*/*.yaml` (ECR URLs, role ARNs), `.gitlab-ci.yml` (`ECR_REGISTRY`) |
| `mygroup/platform-repo` | `gitops/applicationset.yaml` (`repoURL`), IAM trust policy `sub` |
| `us-east-1` | Terraform variables, CI variables, Image Updater registry config |
| `<dev-bucket>` / `<prod-bucket>` | `gitops/envs/*/*.yaml` (`S3_BUCKET`) |
| `*-postgres.cluster-*.rds.amazonaws.com` | `gitops/envs/*/*.yaml` (`DB_HOST`) |
| `anthropic.claude-3-5-sonnet-20241022-v2:0` | `ai-service/application.yml` + IRSA Bedrock policy resource ARN |

Run a search across `terraform/`, `gitops/`, and `.gitlab-ci.yml` for `123456789012` before
applying — it is the account ID in every ARN and ECR URL.

---

## Further Reading

| Topic | Where |
|---|---|
| Terraform module versions | `terraform/*.tf` `required_version` + module `version` constraints |
| Chart tuning per service | `charts/<service>/values.yaml` (shape) and `gitops/envs/{dev,prod}/<service>.yaml` (identity) |
| CI job definitions | `.gitlab/ci/templates.yml` (shared) and `.gitlab/ci/<service>.yml` |
| Service API contracts | `services/*/src/main/java/.../controller/` |
| Local dev stack | `docker-compose.local.yml` |
```