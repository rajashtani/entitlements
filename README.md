# IAS Entitlement & Policy Platform

A modular entitlement evaluation and fine-grained administration platform for IAS (Issuance & Asset Servicing), built around a **two-layer EEMS + MFE policy model**:

- **EEMS (Coarse-Grained):** Upstream enterprise identity attributes (`UserType`, `FunctionalUnit`, `ExternalFirm`, `Region`, `Role`, `Groups`) and per-module action entitlements (`Module → Actions`).
- **MFE (Fine-Grained):** Local database-managed multi-entity Data Groups (`PRODUCT_ONLY`, `AGENCY_DEALER_ONLY`, `ALL`), flag-driven regional visibility (`NAM`, `LATAM`, `EMEA`, `APAC`) derived from firm legal entities, firm entitlement ceilings, opt-in per-firm Maker/Checker settings, external action elevations (bounded by EEMS group ceilings), and proactive user disablement.

---

## Architecture Overview

`api-service` has **no compile-time or runtime classpath dependency on Kotlin**. It depends only on the pure Java 25 `entitlement-contract` module and dynamically loads the compiled Kotlin DSL policy bundle (`entitlement-mappings.jar`) at startup via a parent-first `URLClassLoader` + `ServiceLoader`, verifying its SHA-256 checksum whenever a companion `.sha256` file is present.

```mermaid
flowchart LR
    PORTAL["web-ui / Host Portal (React 19 · :5173)"] -->|Module Federation remoteEntry.js| UI["mfe-admin-ui (React 19 · :5174)"]
    PORTAL -->|REST /api/v1| API["api-service (Java 25 / Spring Boot 4.2 · :8080)"]
    UI -->|REST /api/v1| API
    API -->|Compile-time API| CONTRACT["entitlement-contract (Pure Java 25 records & SPI)"]
    API -->|Runtime URLClassLoader + SHA-256| POLICY["entitlement-mappings.jar (Kotlin 2.4 DSL)"]
    POLICY -.->|compileOnly| CONTRACT
    API -->|JDBC / Liquibase| DB[("H2 (local/test) · Oracle (prod)")]
```

## Modules

| Module | Tech Stack | Role |
|---|---|---|
| `entitlement-contract` | Pure Java 25 (`java-library`) | Immutable contract records (`UserProfile`, `EemsPayload`, `MfeContext`, `CapabilityRequest`, `Decision`) and the `EntitlementEvaluator` SPI interface. |
| `entitlement-mappings-kotlin` | Kotlin 2.4.21 (JVM 25) | Type-safe Kotlin DSL defining IAS Phase 1 menu, feature, and module-action capability rules (`ias-phase1-v2.4.0`). Produces the standalone `entitlement-mappings.jar`, its `.sha256` checksum, and a deterministic `capabilities.json` manifest. |
| `api-service` | Java 25, Spring Boot 4.2.0, Spring Security 7.2.0, JDBC, Liquibase | REST API enforcing capability decisions via `CapabilityAuthorizationManager`, runtime 4-Eyes Separation of Duties (`SOD-01` / `SOD-02`), regional Data Group visibility policy (`RegionEvaluationService`), immutable audit logging, and admin CRUD / approval workflows. Uses local header auth + JSON mocks in `local`/`test` profiles and Oracle + REST EEMS client in `prod`/`openshift`. |
| `mfe-admin-ui` | React 19, TypeScript, Vite 6, Tailwind CSS v4, `@module-federation/vite` | Host-mountable & standalone Micro-Frontend exposing `./MfeAdminRoot`. Provides role-routed admin workspaces for `MFE_ADMIN_BIZ`, `MFE_ADMIN_GIDA`, `MFE_ADMIN_EXT`, and `IT_SUPPORT_RO`. |
| `web-ui` | React 19, TypeScript, Vite 6, Tailwind CSS v4, `@module-federation/vite` | Demo Host Portal mounting `mfe-admin-ui` over Module Federation. Provides a dev persona switcher, capability-gated sidebar, live RFC 9457 / 4-Eyes / visibility-policy inspector, and `On_Behalf_Of_Firm` switcher for Operations personas. |

---

## Module Details

### 1. `entitlement-contract`

Pure Java 25 library defining the immutable boundary shared between `api-service` and the dynamically loaded policy JAR:

- **`EntitlementEvaluator`** (`@FunctionalInterface`) — Primary SPI discovered via `java.util.ServiceLoader`:
  - `Decision evaluate(CapabilityRequest request)`
  - `String mappingVersion()`
  - `List<String> registeredCapabilities()`
- **`CapabilityRequest`** — Pairs target `capability` key with `UserProfile`, `EemsPayload`, and `MfeContext`.
- **`UserProfile`** — `loginId`, `location`, `applicationId`, and optional `onBehalfOfFirm`.
- **`EemsPayload`** — Unmodifiable copies of EEMS `headers` (`Map<String, Object>`) and per-module `entitlements` (`Map<String, List<String>>`).
- **`MfeContext`** — Fine-grained context resolved outside EEMS: `dataGroups` and `elevatedActions`.
- **`Decision`** — Immutable result (`allowed`, `missing`, `reason`, `mappingVersion`) with `Decision.allow(...)` and `Decision.deny(...)` factories.

### 2. `entitlement-mappings-kotlin`

Standalone policy module compiled with Kotlin 2.4.21 targeting JVM 25. Declares `entitlement-contract` as `compileOnly` so it uses the parent classloader's contract classes at runtime.

- **DSL (`EntitlementDsl.kt`):** Type-safe `@DslMarker` builder (`entitlementMappings`, `capability`, `featureFlag`, `whenProfile`, `whenEntitlement`, `whenMfe`, `whenRequest`) with zero reflection.
- **Canonical Keys (`IasCapabilities.kt`):**
  - Menus: `ui:menu:dashboard`, `ui:menu:issuance:programs`, `ui:menu:issuance:direct`, `ui:menu:trade-settlement`, `ui:menu:payments`, `ui:menu:corporate-actions`, `ui:menu:ledger`, `ui:menu:reconciliation`, `ui:menu:reports`, `ui:menu:admin`
  - Features: `ui:feature:manual-trade`, `ui:feature:placing-dealer-payment-restricted`
  - Actions: `ui:action:<module>:<action>` across actions `view`, `create`, `modify`, `delete`, `check_l1`, `check_l2`, `export`, and `admin`.
- **Phase 1 Policy Rules (`IasPhase1Mappings.kt`, version `ias-phase1-v2.4.0`):**
  - Feature-flags `Corporate_Actions` and `Reconciliation` **OFF** for Phase 1.
  - Enforces **SOD-03**: `MFE_ADMIN_GIDA` has zero access to business-processing modules.
  - Binds `Admin` action strictly to `MFE_Admin` (never inherits onto business modules).
  - Restricts `ui:feature:manual-trade` to External `DEALER` users with `Issuance_Mgmt`.
  - Applies EEMS v2.4 Section 5 MFE-delegable action ceilings for external groups:
    - `debt_issuance_ext`: `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Export`
    - `external_portal_access`: `Export`
- **Build Artifacts (produced by `assemble`):**
  - `build/libs/entitlement-mappings.jar` — bundles `kotlin-stdlib`, excludes `entitlement-contract`, registers `CompiledEntitlementEvaluator` under `META-INF/services/com.ias.entitlement.contract.EntitlementEvaluator`.
  - `build/libs/entitlement-mappings.jar.sha256` — SHA-256 checksum verified by `api-service`.
  - `build/generated/capabilities/capabilities.json` — deterministic manifest exported by `CapabilitiesManifestExporterKt` so frontend and backend keys stay aligned.

### 3. `api-service`

Pure Java 25 Spring Boot 4.2.0 / Spring Security 7.2.0 service.

#### Policy Loading (`PolicyJarLoader`)
- Loads `policy.jar.path` via parent-first `URLClassLoader` (sharing `entitlement-contract` types with the host app) and `ServiceLoader<EntitlementEvaluator>`.
- Verifies `entitlement-mappings.jar.sha256` if present; throws `SecurityException` on mismatch.
- Stores the active evaluator and classloader in an `AtomicReference`, closing previous classloaders cleanly on `reload()` or shutdown.

#### Security & Authorization (`SecurityConfig`, `CapabilityAuthorizationManager`)
- Stateless session policy with CORS enabled for `http://localhost:*` and `http://127.0.0.1:*`.
- Keeps policy rules outside Spring Security: `CapabilityAuthorizationManager` delegates route checks to `EntitlementEvaluator` and returns RFC 9457 `ProblemDetail` (`application/problem+json`) on denial.
- Admin API routes (`/api/v1/static-data/**`, `/api/v1/entitlement-definitions/**`, `/api/v1/users/**`, `/api/v1/firms/**`, `/api/v1/data-groups/**`, `/api/v1/assignments/**`, `/api/v1/approvals/**`) require:
  - `GET` → `ui:action:admin:view`
  - `POST` / `PUT` / `DELETE` → `ui:action:admin:admin`
- In `local`/`test` profiles, `LocalHeaderAuthFilter` builds `IasUserPrincipal` from:
  - `X-User-LoginId` (required to authenticate)
  - `X-User-Location` (default: `EMEA`)
  - `X-App-Name` (default: `IAS`)
  - `X-On-Behalf-Of-Firm` (optional)

#### Runtime 4-Eyes & Audit (`FourEyesService`)
- Evaluates `SOD-01` & `SOD-02` on `Check_L1`, `Check_L2`, `Attest`, and `Approve`.
- Enforces `Maker_ID != Checker_ID`, while explicitly allowing human `Check_L1` affirmation when `maker_id == "SYSTEM_EPIM"`.
- Enforces `Check_L2` independence from `Check_L1`.
- Writes every evaluation (allow, deny, or disabled user) to `entitlement_audit_log` with `actor_id`, `on_behalf_of_firm`, `action`, `module`, `record_id`, timestamp, and JSON details.

#### Data Group Scope & Regional Visibility (`RegionEvaluationService`, `DataGroupFeatureFlagProperties`)
- **Multi-Entity Data Groups:** A Data Group can compose `PRODUCT`, `ISSUING_AGENCY`, and `DEALER` items under a `dataScope` (`PRODUCT_ONLY`, `AGENCY_DEALER_ONLY`, or `ALL`). Scope is editable while a v1 Data Group is `PENDING_APPROVAL` and locked (`scopeLocked = true`) once approved (`ACTIVE` or any `vN+1` draft).
- **Generic vs. Client-Specific:** `isReusable` is derived from `targetFirmId == null` (Generic Template) vs. `targetFirmId != null` (Client-specific).
- **Flag-Driven Regional Visibility:** `RegionEvaluationService` derives canonical region (`NAM`, `LATAM`, `EMEA`, `APAC`) from `firm_settings.legal_entity_code` (with `legal-entity-region-overrides` support) and evaluates separate `internal` / `external` visibility flags configured under `ias.data-group.feature-flags.regions.*` (default: `NAM` enables `PRODUCT`; `EMEA`/`APAC`/`LATAM` enable `ISSUING_AGENCY` & `DEALER`).

#### REST API Endpoints

| Area | Method | Path | Notes |
|---|---|---|---|
| Capabilities | `GET` | `/api/v1/me/capabilities` | Evaluates all registered capabilities for the active user; returns `userDisabled` and fails closed if disabled. |
| 4-Eyes / Protected | `POST` | `/api/v1/policy/evaluate-4eyes` | Runs capability check + runtime 4-Eyes check; returns `403` `ProblemDetail` on violation. |
| | `POST` | `/api/v1/protected/direct-issuance` | Requires `ui:menu:issuance:direct`. |
| | `POST` | `/api/v1/protected/admin-action` | Requires `ui:action:admin:admin`. |
| | `POST` | `/api/v1/protected/manual-trade` | Requires `ui:feature:manual-trade`. |
| Data Groups | `GET` | `/api/v1/data-groups/visibility-policy` | Resolves regional visibility & creation scope policy (`firmId`, `userId`, `region`, `userType`). |
| | `GET` | `/api/v1/data-groups` | Filters: `staticDataType`, `q` (min 3 chars, max 50 results). |
| | `POST` | `/api/v1/data-groups` | Create versioned Data Group with `dataScope` (`201 Created`). |
| | `PUT` | `/api/v1/data-groups/{id}` | Update Data Group (edits in-place if v1 pending; creates vN+1 draft if `ACTIVE`). |
| | `DELETE` | `/api/v1/data-groups/{id}` | Delete Data Group (`204 No Content`). |
| | `POST` | `/api/v1/data-groups/{id}/deactivate` | Deactivate Data Group. |
| Firms & Users | `GET` | `/api/v1/firms` | List firms (includes `legalEntityCode` and `makerCheckerEnabled`). |
| | `GET` | `/api/v1/firms/search` | Search firms (`q`). |
| | `GET` | `/api/v1/firms/{firmId}/users` | List users in a firm. |
| | `GET` / `PUT` | `/api/v1/firms/{firmId}/settings` | Read / update firm settings (e.g., opt-in Maker/Checker toggle, default `false`). |
| | `GET` / `PUT` | `/api/v1/firms/{firmId}/entitlements` | Read / update firm entitlement ceiling. |
| | `GET` | `/api/v1/users/search` | Search users (`q`, `userType`). |
| | `GET` / `PUT` | `/api/v1/users/{userId}/entitlements` | Read / update user fine-grained entitlements. |
| | `POST` | `/api/v1/users/{userId}/disable` | Proactively disable user (`is_disabled = true`). |
| Assignments | `GET` / `POST` | `/api/v1/assignments/data-groups` | List (`firmId`, `userId`) or assign Data Groups / subsets (tracks `assignedByRole`). |
| Approvals | `GET` | `/api/v1/approvals/pending` | List pending Maker/Checker items (with multi-entity `dataGroupDiff`). |
| | `POST` | `/api/v1/approvals/{recordId}/approve` | Approve and promote pending record to `ACTIVE`. |
| | `POST` | `/api/v1/approvals/{recordId}/reject` | Reject pending record. |
| Static Data | `GET` | `/api/v1/static-data/{type}` | Optional `region` and `q` filters (`PRODUCT`, `ISSUING_AGENCY`, `DEALER`). |
| | `GET` | `/api/v1/entitlement-definitions` | Workflow and entitlement definition catalog. |
| Dev Helpers | `GET` | `/api/v1/dev/personas` | `local`/`test` profiles only; lists mock EEMS personas from `resources/eems-mocks/`. |

#### Database Schema (Liquibase)
Managed via `db/changelog/db.changelog-master.yaml`:
- `001-create-schema.yaml`: `mfe_data_groups`, `mfe_user_data_group_assignments`, `mfe_external_action_elevations`, `workflow_four_eyes_state`, `entitlement_audit_log`
- `002-seed-local-data.yaml`: Local/test seed records
- `003-phase1-1-schema.yaml`: Extends `mfe_data_groups` (versioning, `group_code`, `parent_group_id`, `is_reusable`, `target_firm_id`, `is_active`), adds `mfe_data_group_items`, extends `mfe_user_data_group_assignments` (`target_type`, `subset_item_ids_json`), adds `firm_settings`, `mfe_user_access_status`, `workflows`, `entitlement_definitions`, `firm_entitlements`, `user_entitlements`
- `004-phase1-1-seed-data.yaml`: Phase 1.1 seed data
- `005-simplify-data-groups.yaml`: Drops `region`, `group_type`, `allows_direct_issuance`, and `placing_dealer_restricted` from `mfe_data_groups`; normalizes `is_reusable` from `target_firm_id`; defaults `firm_settings.maker_checker_enabled` to `false`; adds `assigned_by_role` to `mfe_user_data_group_assignments`; seeds multi-entity and firm-specific Data Groups (`DG_GLOBAL_ISSUER_CUSTOM`)
- `006-regional-data-group-scope.yaml`: Adds `data_scope` (`PRODUCT_ONLY`, `AGENCY_DEALER_ONLY`, `ALL`) to `mfe_data_groups` and `legal_entity_code` to `firm_settings`; seeds firm legal entities (`LE_GB_LONDON`, `LE_US_NEWYORK`, etc.) and Data Group scopes

#### Spring Profiles
- `local` (default): In-memory H2 (`jdbc:h2:mem:ias_entitlement`), H2 console at `/h2-console`, Swagger UI / OpenAPI enabled, `LocalHeaderAuthFilter`, JSON EEMS mocks.
- `test`: In-memory H2 (`jdbc:h2:mem:ias_entitlement_test`), `LocalHeaderAuthFilter`, JSON EEMS mocks.
- `prod,openshift`: Oracle JDBC (`ojdbc11`), OpenAPI/Swagger UI disabled, `ProdRestEemsPayloadProvider` configured via `eems.client.base-url`.

### 4. `mfe-admin-ui`

Standalone and host-mountable React 19 Micro-Frontend exposing `./MfeAdminRoot` via `@module-federation/vite`.

#### Role-Routed Workspaces

| Role | Workspace Component | Capabilities & Tabs |
|---|---|---|
| `MFE_ADMIN_BIZ` | `InternalAdminWorkspace` | Default tab: **Data Groups** (edit — split-pane authoring with Overview, `dataScope` selector/lock, Generic vs. Client-Specific toggle, and per-entity tabs for Products, Issuing Agencies & Dealers governed by regional visibility flags). Also **Firm Settings** (read-only) and **Pending Approvals** (edit, Maker ≠ Checker). **User Entitlements** tab hidden. |
| `MFE_ADMIN_GIDA` | `InternalAdminWorkspace` | Default tab: **User Entitlements** (edit, filtered by regional visibility policy). Also **Data Groups** (read-only), **Firm Settings** (edit — displays `legalEntityCode`, firm ceilings, and opt-in `makerCheckerEnabled` toggle defaulting to `false`), and **Pending Approvals** (edit, Maker ≠ Checker). |
| `IT_SUPPORT_RO` | `InternalAdminWorkspace` | All 4 tabs (**User Entitlements**, **Data Groups**, **Firm Settings**, **Pending Approvals**) in **read-only** mode. |
| `MFE_ADMIN_EXT` | `ExtAdminView` | Tenant-locked to `externalFirm`. Tabs: **Firm Users & Subsets** (delegate within ceiling, assign policy-filtered Data Group subsets with `assignedByRole = MFE_ADMIN_EXT`, proactively disable users), **Firm Preferences**, and conditional **Pending Approvals** (shown only when `makerCheckerEnabled` is `true` for the firm). |

### 5. `web-ui` (Demo Host Portal)

Reference React 19 host application demonstrating Module Federation integration with `mfe-admin-ui` and live policy evaluation against `api-service`:

- **Dev Persona Switcher (`TopBar`):** Lists all 20 local mock personas from `GET /api/v1/dev/personas` (including EMEA vs. NAM admins and users such as `mfe_admin_biz` vs. `mfe_admin_biz_nam` and `issuer_emea_baseline` vs. `issuer_nam_user`), displays `UserType`, `FunctionalUnit` / `ExternalFirm`, `Role`, and `Region` badges, and provides an `On_Behalf_Of_Firm` selector for `OPERATIONS` personas.
- **Capability-Gated Navigation (`Sidebar`):** Renders menu items dynamically via `<FeatureGate>` against `/api/v1/me/capabilities` and mounts `<MfeAdminRoot />` when **User & Role Management** (`ui:menu:admin`) is selected.
- **Entitlement & Policy Inspector (`EntitlementInspector`):** Displays `userDisabled` fail-closed alerts, the resolved **Regional Data Group Visibility Policy** (for admin-view personas), raw Layer 1 EEMS payload vs. Layer 2 MFE context, the full capability decision table, and interactive buttons to test protected endpoints, `GET /api/v1/data-groups/visibility-policy`, and 4-Eyes RFC 9457 `ProblemDetail` responses.

---

## Hosting `mfe-admin-ui` in an Application Portal

`mfe-admin-ui` is published as a Vite Module Federation remote:

- **Remote name:** `mfeAdmin`
- **Entry file:** `remoteEntry.js`
- **Exposed module:** `./MfeAdminRoot` (exports `MfeAdminRoot`)
- **Shared singletons:** `react`, `react-dom`

### 1. Register the Remote in the Host Portal (`vite.config.ts`)

```ts
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { federation } from '@module-federation/vite';

export default defineConfig({
  plugins: [
    react(),
    federation({
      name: 'portalHost',
      remotes: {
        mfeAdmin: {
          type: 'module',
          name: 'mfeAdmin',
          entry: 'http://localhost:5174/remoteEntry.js', // Replace with environment URL
        },
      },
      shared: {
        react: { singleton: true },
        'react-dom': { singleton: true },
      },
    }),
  ],
  build: {
    target: 'esnext',
  },
});
```

### 2. Lazy-Load and Mount `MfeAdminRoot`

Pass the authenticated user context, capability decisions from `GET /api/v1/me/capabilities`, and optional auth headers / API base URL:

```tsx
import React, { Suspense } from 'react';

const MfeAdminRoot = React.lazy(() =>
  import('mfeAdmin/MfeAdminRoot').then((mod) => ({ default: mod.MfeAdminRoot }))
);

export function AdminPortalPage({ capabilitiesResponse, accessToken }: Props) {
  const { profile, eems, decisions, mappingVersion } = capabilitiesResponse;

  return (
    <Suspense fallback={<div>Loading Admin Console…</div>}>
      <MfeAdminRoot
        loginId={profile.loginId}
        userType={eems.headers.UserType}
        functionalUnit={eems.headers.FunctionalUnit}
        externalFirm={eems.headers.ExternalFirm}
        role={eems.headers.Role}
        region={eems.headers.Region ?? profile.location}
        groups={eems.headers.Groups}
        mappingVersion={mappingVersion}
        decisions={decisions}
        apiBaseUrl="https://ias-api.example.com" // Omit if host proxies /api
        authHeaders={{
          Authorization: `Bearer ${accessToken}`,
        }}
      />
    </Suspense>
  );
}
```

### 3. `MfeAdminProps` Reference

| Prop | Type | Required | Description |
|---|---|---|---|
| `loginId` | `string` | Yes | Authenticated user identifier. Sent as `X-User-LoginId` in local/test mode. |
| `role` | `string` | Recommended | Routes to the matching workspace (`MFE_ADMIN_BIZ`, `MFE_ADMIN_GIDA`, `MFE_ADMIN_EXT`, or `IT_SUPPORT_RO`). Missing/unauthorized roles render an access-denied panel. |
| `externalFirm` | `string` | For `MFE_ADMIN_EXT` | Tenant firm ID used to scope the external admin workspace. |
| `region` | `string` | No | Default region hint (`EMEA` by default). Sent as `X-User-Location`. |
| `userType` | `string` | No | EEMS `UserType` (`Internal` / `External`). |
| `functionalUnit` | `string` | No | EEMS `FunctionalUnit`. |
| `groups` | `string[]` | No | EEMS `Groups`. |
| `mappingVersion` | `string` | No | Policy mapping version from `/api/v1/me/capabilities`. |
| `decisions` | `Record<string, MfeAdminDecision>` | No | Capability map from `/api/v1/me/capabilities`. Specifically reads `ui:action:admin:view` and `ui:action:admin:admin` to enforce view/write mode. |
| `apiBaseUrl` | `string` | No | Base URL for `api-service` requests (defaults to `""`, using same-origin `/api/...`). |
| `authHeaders` | `Record<string, string>` | No | Additional/override HTTP headers merged onto every API call (e.g., `Authorization: Bearer ...` in production SSO environments). |

### 4. API Proxying, CORS, & Headers

- **Same-origin proxy (recommended):** Route `/api/*` from the host portal to `api-service` and omit `apiBaseUrl`.
- **Cross-origin API:** Set `apiBaseUrl` on `<MfeAdminRoot />` and ensure `api-service` CORS allows the host portal origin.
- **Request headers:** `createAdminApiClient` automatically sends `X-User-LoginId`, `X-User-Location`, and `X-App-Name: IAS`, then spreads `authHeaders` on top (so the host can supply `Authorization` or override any header).

### 5. Portal Theming (Optional)

All components in `mfe-admin-ui` consume CSS custom properties defined in `mfe-admin-ui/src/styles/org-theme.css`. The host portal can override these variables in its global stylesheet to match corporate branding:

- Brand: `--org-brand-primary`, `--org-brand-primary-hover`, `--org-brand-accent`
- Surfaces & text: `--org-surface-bg`, `--org-surface-card`, `--org-surface-subtle`, `--org-border-color`, `--org-text-primary`, `--org-text-muted`
- Status badges: `--org-status-{active,pending,info,danger}-{bg,text,border}`

---

## Local Development & Testing

### Prerequisites

- **Java 25** (configured via Gradle toolchain)
- **Node.js & npm** (for `mfe-admin-ui` and `web-ui`)

### Backend (`entitlement-contract`, `entitlement-mappings-kotlin`, `api-service`)

```bash
# Build all backend modules (including entitlement-mappings.jar, .sha256, and capabilities.json)
./gradlew build

# Run all unit and integration tests
./gradlew test

# Start api-service locally on http://localhost:8080 (profile: local)
# Automatically builds entitlement-mappings-kotlin:assemble first
./gradlew :api-service:bootRun
```

Local developer endpoints (profile `local`):
- **Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **H2 Console:** `http://localhost:8080/h2-console` (JDBC URL: `jdbc:h2:mem:ias_entitlement`, user: `sa`, empty password)
- **Mock Personas:** `GET http://localhost:8080/api/v1/dev/personas`

Example local request using header auth:

```bash
curl -s http://localhost:8080/api/v1/me/capabilities \
  -H "X-User-LoginId: mfe_admin_gida" \
  -H "X-User-Location: EMEA" \
  -H "X-App-Name: IAS"
```

### Micro-Frontend (`mfe-admin-ui`)

```bash
cd mfe-admin-ui
npm install

# Start dev server on http://localhost:5174 (proxies /api -> http://localhost:8080)
npm run dev

# Type-check and build production bundle (includes remoteEntry.js)
npm run build
```

### Demo Host Portal (`web-ui`)

Run `api-service` (`:8080`) and `mfe-admin-ui` (`:5174`) first, then start `web-ui`:

```bash
cd web-ui
npm install

# Start demo host portal on http://localhost:5173
# Loads mfe-admin-ui from VITE_MFE_ADMIN_URL (default: http://localhost:5174/remoteEntry.js)
# and proxies /api -> http://localhost:8080
npm run dev

# Type-check and build production bundle
npm run build
```

---

## Configuration Reference

Key properties from `api-service/src/main/resources/application.yml`:

| Property / Env Var | Default | Description |
|---|---|---|
| `SERVER_PORT` (`server.port`) | `8080` | HTTP port for `api-service`. |
| `POLICY_JAR_PATH` (`policy.jar.path`) | `../entitlement-mappings-kotlin/build/libs/entitlement-mappings.jar` | Filesystem path to the compiled Kotlin DSL policy JAR (with optional `.sha256` sibling). |
| `ias.data-group.feature-flags.scope-toggle-enabled` | `true` | Enables/disables the Data Group scope selector in the UI and API. |
| `ias.data-group.feature-flags.allowed-creation-scopes` | `PRODUCT_ONLY, AGENCY_DEALER_ONLY, ALL` | Scopes permitted when authoring new Data Groups. |
| `ias.data-group.feature-flags.regions.<REGION>.<internal\|external>.{product-enabled, agency-dealer-enabled}` | `NAM`: products only; `EMEA`/`APAC`/`LATAM`: agencies & dealers only | Per-region Internal and External entity visibility flags. |
| `ias.data-group.feature-flags.legal-entity-region-overrides` | *(empty map)* | Optional overrides mapping specific legal entity codes to canonical regions (`NAM`, `LATAM`, `EMEA`, `APAC`). |
| `DB_URL` (`spring.datasource.url`) | `jdbc:oracle:thin:@//oracle-host:1521/IAS_PDB` (`prod`/`openshift`) | Oracle JDBC URL for production profiles. |
| `DB_USERNAME` (`spring.datasource.username`) | `ias_entitlement` | Oracle database username (`prod`/`openshift`). |
| `DB_PASSWORD` (`spring.datasource.password`) | *(empty)* | Oracle database password (`prod`/`openshift`). |
| `EEMS_BASE_URL` (`eems.client.base-url`) | `https://eems.internal.firm/api/v1` | Upstream EEMS REST API base URL (`prod`/`openshift`). |
