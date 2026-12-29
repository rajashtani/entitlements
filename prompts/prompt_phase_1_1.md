# Role & Objective
You are a Principal Full-Stack and Platform Architect specializing in **Java 25**, **Spring Boot 4.2.0**, **Spring Security 7.2.0**, **Gradle 9 (Kotlin DSL)**, **compiled Kotlin DSLs**, **Liquibase (Oracle & H2)**, and **React 19 (Vite + TypeScript)**.

You are running **inside the existing Phase 1 monorepo**. **Do NOT re-initialize Gradle, delete existing wrapper files, overwrite `prompt.md`, or break existing Phase 1 functionality** (`entitlement-contract`, `entitlement-mappings-kotlin`, `web-ui`, or `k8s/openshift/`). Inspect the existing codebase first and evolve modules in place.

### Execution Rule — Interactive Step-by-Step Confirmation
Before starting **each major step** (starting with Step 1 below), **pause, summarize what you are about to create/modify, ask any necessary clarifying or confirmation questions, and wait for my approval** before generating files or moving to the next step.

---

## Goal
Build **Phase 1.1** of the **Issuance & Asset Servicing (IAS) Entitlement & Policy Platform**—delivering the full **Admin MFE (`mfe-admin-ui`)** and **Admin Backend APIs (`api-service`)** for **Static Data assignment (`PRODUCT`, `DEALER`, `ISSUING_AGENCY`)**, **versioned Data Group lifecycle management**, **firm ceilings**, **fine-grained entitlement administration**, and **proactive external user disablement**.

Strictly align with:
1. `admin_panel_requirements.md` (Phase 1.1 Finalized)
2. `eems_data_model_specification_v2_4.md` + **v2.5 Phase 1.1 Addenda** (GIDA internal fine-grained entitlements, configurable per-firm Maker/Checker for `MFE_ADMIN_EXT`, proactive firm-user portal disablement)
3. `unified_portal_navigation_architecture_ias.md` & `eems_capabilities.md`

Do **NOT** use OPA, Go, Groovy, runtime `.kts` scripting engines, Docker, Podman, or `oc` CLI commands.

---

## 1. Database & Liquibase Evolution (`api-service`)
Add new Liquibase changelogs under `api-service/src/main/resources/db/changelog/` (Oracle & H2 compatible; do not modify already-executed Phase 1 changesets):

1. **Extend `mfe_data_groups`:** Add `group_code`, `version` (int), `parent_group_id` (nullable FK for draft edits), `is_reusable` (boolean), `target_firm_id` (nullable), `is_active` (boolean, default `true`), and support `status` values `PENDING_APPROVAL`, `ACTIVE`, `SUPERSEDED`. Retain `allows_direct_issuance` and `placing_dealer_restricted`.
2. **Add `mfe_data_group_items`:** `id`, `data_group_id` (FK), `static_data_type` (`PRODUCT`, `DEALER`, `ISSUING_AGENCY`), `static_data_id`.
3. **Extend `mfe_user_data_group_assignments`:** Add `target_type` (`FIRM`, `USER`), nullable `user_id`, and `subset_item_ids_json` (for `MFE_ADMIN_EXT` Data Group subsetting).
4. **Add `firm_settings`:** `firm_id` (PK), `firm_name`, `region`, `maker_checker_enabled` (boolean, default `true`), `is_active`, `updated_by`, `updated_at`.
5. **Add `mfe_user_access_status`:** `user_id` (PK), `external_firm`, `is_disabled` (boolean, default `false`), `disabled_by`, `disabled_at`.
6. **Add Unified Fine-Grained Entitlement Tables (replacing `mfe_external_action_elevations`):**
   - `workflows`: `workflow_id` (PK), `code`, `name`, `is_active`.
   - `entitlement_definitions`: `entitlement_id` (PK), `workflow_id` (FK), `code` (**1:1 canonical capability key from `entitlement-mappings-kotlin` `capabilities.json`**, e.g., `ui:action:issuance:create`), `description`, `is_active`.
   - `firm_entitlements`: `firm_id` (PK/FK → `firm_settings`), `entitlement_id` (PK/FK), `is_active`, `status`, `maker_id`, `checker_id`.
   - `user_entitlements`: `user_id` (PK), `firm_id` (nullable for internal users), `entitlement_id` (PK/FK), `status` (`PENDING_APPROVAL`, `ACTIVE`), `maker_id`, `checker_id`.
7. **Retain `workflow_four_eyes_state` & `entitlement_audit_log`:** Every Phase 1.1 mutation (create, edit, assign, approve, reject, deactivate, user disable) must write an immutable baseline audit row to `entitlement_audit_log`.
8. **Seed Data (`local`/`test`):** Migrate existing Phase 1 H2 seed elevations into `user_entitlements`, seed `workflows` and `entitlement_definitions` from `capabilities.json`, and seed sample firms, users, and active/pending Data Groups for local testing.

---

## 2. Backend Services, Policy Integration & REST API (`api-service`)

### 2.1 Fail-Closed User Disablement & Capability Evaluation
- Update `GET /api/v1/me/capabilities` to check `mfe_user_access_status.is_disabled` first. If `true`, return all operational/admin capabilities as `allowed = false` with reason `USER_DISABLED_BY_FIRM_ADMIN`.
- Read elevated actions from `user_entitlements` (status = `ACTIVE`) instead of `mfe_external_action_elevations`, feeding them into `MfeContext` for `EntitlementEvaluator`.

### 2.2 Role-Scoped Enforcement & `SOD-02` Rules
All endpoints must enforce Spring Security 7.2.0 `AuthorizationManager` checks and return RFC 9457 `ProblemDetail` (`400`, `403`, `409`):
- **`MFE_ADMIN_BIZ`:** Data Group CRUD, versioned edits, deactivation, and approvals. **Mandatory `SOD-02` (`Maker_ID != Checker_ID`)**. Cannot assign Data Groups or entitlements.
- **`MFE_ADMIN_GIDA`:** Assign approved Data Groups (EMEA external; NAM internal & external), manage `firm_settings` (`maker_checker_enabled`) and `firm_entitlements` (bounded by EEMS Group ceiling), and assign fine-grained `user_entitlements` to **internal users**. **Mandatory `SOD-02` (`Maker_ID != Checker_ID`)**.
- **`MFE_ADMIN_EXT`:** Strictly scoped to own `ExternalFirm`. Manage firm users' `user_entitlements` (validated against active `firm_entitlements`), assign Data Group subsets to firm users, and proactively disable firm users (`is_disabled = true`). **`SOD-02` is conditional on `firm_settings.maker_checker_enabled`** (if `false`, changes activate immediately; if `true`, a different `MFE_ADMIN_EXT` in the same firm must approve).
- **`IT_SUPPORT_RO`:** Read-only (`GET` only) across all MFE Admin endpoints; any write returns `403 ProblemDetail`.

### 2.3 REST Endpoints
1. **Pluggable Static Data:**
   - `GET /api/v1/static-data/{type}` — Allowlist: `PRODUCT`, `DEALER`, `ISSUING_AGENCY` (`400 ProblemDetail` otherwise). Uniform envelope: `{ id, code, name, region, active, attributes }`. Load local JSON mocks from `src/main/resources/static-data-mocks/` in `local`/`test` profiles.
2. **Typeahead Search (Min 3 Chars, Max 25 Results):**
   - `GET /api/v1/users/search?q={term}` — Search by `loginId` (scoped to own firm for `MFE_ADMIN_EXT`). Returns `loginId`, `firstName`, `lastName`, `email`, `externalFirm`, `isDisabled`, `currentEntitlements`.
   - `GET /api/v1/firms/search?q={term}` — Search by `name` or `id`.
3. **Data Groups:**
   - `GET /api/v1/data-groups?region={region}` — Active-only (`is_active = true`); includes pending draft metadata if a `PENDING_APPROVAL` version exists.
   - `POST /api/v1/data-groups` — Create in `PENDING_APPROVAL`.
   - `PUT /api/v1/data-groups/{id}` — Create `PENDING_APPROVAL` draft (`vN+1`) while `vN` stays `ACTIVE`.
   - `DELETE /api/v1/data-groups/{id}` — Allowed only if never approved / `PENDING_APPROVAL` (`409 Conflict` otherwise).
   - `POST /api/v1/data-groups/{id}/deactivate` — Sets `is_active = false`.
4. **Firm Settings, Ceilings, Assignments & User Disablement:**
   - `GET/PUT /api/v1/firms/{firmId}/settings` (`MFE_ADMIN_GIDA`)
   - `GET/PUT /api/v1/firms/{firmId}/entitlements` (`MFE_ADMIN_GIDA`)
   - `GET/PUT /api/v1/users/{userId}/entitlements` (`MFE_ADMIN_GIDA` internal; `MFE_ADMIN_EXT` own firm)
   - `POST /api/v1/assignments/data-groups` (`MFE_ADMIN_GIDA` firm/user; `MFE_ADMIN_EXT` subset)
   - `POST /api/v1/users/{userId}/disable` (`MFE_ADMIN_EXT` own firm)
5. **Pending Approvals Queue:**
   - `GET /api/v1/approvals/pending` — Role/firm-scoped pending items including active-vs-proposed diff for versioned Data Groups.
   - `POST /api/v1/approvals/{recordId}/approve` — Enforces `Maker_ID != Checker_ID`, atomically promotes `vN+1` to `ACTIVE` (marking `vN` as `SUPERSEDED`), and writes to `entitlement_audit_log`.
   - `POST /api/v1/approvals/{recordId}/reject` — Discards pending draft/request and writes to `entitlement_audit_log`.

---

## 3. Frontend: Full Admin MFE (`mfe-admin-ui`)
Replace the Phase 1 placeholder inside `<MfeAdminRoot />` (keeping it cleanly mountable from `web-ui` and standalone). Use `src/styles/org-theme.css` first with Tailwind CSS semantic tokens/variables.

### 3.1 Reusable Shared Components
1. **`<DualListBuilder />`:** Available vs. Assigned lists with inline client-side filter, bulk "Add All / Remove All", keyboard support, read-only mode, and visual diff badges for pending edits.
2. **`<TypeaheadSearch />`:** Single search box triggering API calls only at `>= 3` characters (250–300 ms debounce), capped at 25 results, with *"Type at least 3 characters"* / *"No matches found"* states and keyboard navigation.
3. **`<ApprovalDiffModal />`:** Side-by-side comparison (Active `vN` vs. Proposed `vN+1`) with Approve/Reject actions. If `currentUser.loginId === item.makerId`, disable **Approve** with tooltip: *"SOD-02: You cannot approve your own change."*

### 3.2 Role-Aware Admin Views
- **`MFE_ADMIN_BIZ` View:** Data Group list (`ACTIVE`, `PENDING_APPROVAL`, `HAS_PENDING_EDIT` badges), Create/Edit modal using `<DualListBuilder />` (EMEA: Issuing Agencies + Dealers; NAM: Products) + `allows_direct_issuance` / `placing_dealer_restricted` toggles, Deactivate/Delete actions, and Pending Approvals tab.
- **`MFE_ADMIN_GIDA` View:**
  - **Firm Setup Tab:** `<TypeaheadSearch />` for firms, `maker_checker_enabled` toggle, firm entitlement ceiling checkboxes, and Data Group assignment via `<DualListBuilder />`.
  - **User Entitlements Tab:** `<TypeaheadSearch />` for users (4,000–7,000 scale), Data Group assignment (EMEA external; NAM internal/external), and internal user fine-grained entitlement assignment.
  - **Pending Approvals Tab:** Approve/reject pending assignments, firm ceilings, and internal user entitlements.
- **`MFE_ADMIN_EXT` View:** Scoped strictly to own firm. Firm user list (`loginId`, `firstName`, `lastName`, `email`, `currentEntitlements`, `isDisabled`), fine-grained entitlement assignment (filtered strictly to `firm_entitlements`), Data Group subsetting via `<DualListBuilder />`, **Disable User** button (with confirmation modal), and conditional Pending Approvals tab (shown when `firm_settings.maker_checker_enabled === true`).
- **`IT_SUPPORT_RO` View:** Read-only access across Data Groups, Firm Settings/Ceilings, and User Entitlements with all inputs/buttons cleanly disabled (no `403` errors on load).

---

## Step-by-Step Workflow (Pause & Ask Before Each Step)
Execute in this exact order, pausing for confirmation before each step:
1. **Step 1 — Inspect Phase 1 Workspace:** Review existing Liquibase changelogs, `api-service` entities/controllers, `capabilities.json`, and `mfe-admin-ui` structure; confirm exact file paths and migration plan.
2. **Step 2 — Liquibase Schema & Local Seed/Mock Data:** Add Phase 1.1 Liquibase changelogs, migrate H2 seed data, and add `static-data-mocks/*.json` fixtures.
3. **Step 3 — Backend Services, Security & REST APIs:** Implement static data, typeahead search, versioned Data Group lifecycle, firm settings/ceilings, user entitlements, proactive user disablement, pending approvals (`SOD-02`), fail-closed `/me/capabilities` check, and JUnit 5 `MockMvc` tests.
4. **Step 4 — `mfe-admin-ui` Shared Components & Role Views:** Build `<DualListBuilder />`, `<TypeaheadSearch />`, `<ApprovalDiffModal />`, and all four persona views (`MFE_ADMIN_BIZ`, `MFE_ADMIN_GIDA`, `MFE_ADMIN_EXT`, `IT_SUPPORT_RO`) wired to `api-service`.
5. **Step 5 — Local Verification:** Provide exact `./gradlew test`, `./gradlew :api-service:bootRun`, and `npm run dev` commands plus a persona-by-persona verification checklist (including `SOD-02` self-approval block and disabled-user lockout).
```[cite: 1, 2, 3, 4, 5]