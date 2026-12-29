# Admin Panel Requirements — Phase 1.1

## 1. Overview & References
Enhance the Admin MFE (`mfe-admin-ui`) and backend (`api-service`) for **Issuer Services Static Data assignment**, **Data Group lifecycle management**, and **fine-grained entitlement administration** across the initial static data types: **Product**, **Dealers**, and **Issuing Agencies**.

* **Baseline Reference (Completed Phase 1):** Built from `prompt_phase_1.md` (frozen baseline) and aligned to:
  1. `eems_data_model_specification_v2_5.md` (updated from v2.4 with Phase 1.1 operating-model addenda).
  2. `unified_portal_navigation_architecture_ias.md` (IAS menu hierarchy, persona views, Phase 1 feature flags, UI gating).
  3. `eems_capabilities.md` (Two-layer EEMS vs. MFE split).
* **Baseline Audit Logging (Mandatory in Phase 1.1):** All Phase 1.1 create, edit, assign, approve, reject, deactivate, and user-disable mutations must write immutable baseline audit rows (`actor_id`, `on_behalf_of_firm`, `action`, `module`, `record_id`, `created_at`, `details_json`) to `entitlement_audit_log`.
* **Deferred to Phase 1.2:**
  * Audit trail UI viewer, rejection reasons, full historical change timelines, and withdraw/cancel logs.
  * Google-style full-text search across MFE and backend services.
  * Runtime access policy for deactivated Data Groups (immediate fail-closed vs. grandfathered assignments; in Phase 1.1, deactivated Data Groups are hidden from API responses by default).

---

## 2. MFE Admin Roles & Operating Model

### 2.1 Internal Business MFE Admin (Master User — `MFE_ADMIN_BIZ`)
* **Scope:** Can belong to any `FunctionalUnit` (no fixed unit lock). Focus is **Data Group creation and lifecycle management**.
* **Data Groups:** Creates reusable templates for internal users and customized collections for external issuers, investors, or dealers, including Phase 1 behavioral flags (`allows_direct_issuance`, `placing_dealer_restricted`).
* **Restrictions:** Cannot assign Data Groups or fine-grained entitlements to any firm or user.
* **Regional Data Group Definitions:**
  * **EMEA:** Collections of **Issuing Agencies** and **Dealers**.
  * **NAM:** Collections of **Products**.
* **Maker/Checker (`SOD-02` — Mandatory):** One `MFE_ADMIN_BIZ` user creates/edits a Data Group; a different `MFE_ADMIN_BIZ` user must approve it (`Maker_ID != Checker_ID`).

### 2.2 GIDA (Internal Entitlement Admin Team — `MFE_ADMIN_GIDA`)
* **Scope:** Scoped strictly to `Module: MFE_Admin` (no access to business-processing modules, including `View`).
* **Data Group Assignments:** Assigns approved Data Groups created by `MFE_ADMIN_BIZ` to:
  * **External users / firms** in **EMEA**.
  * **Both internal and external users / firms** in **NAM**.
* **Firm Onboarding & Ceilings:** Configures `firm_settings` (including the per-firm `maker_checker_enabled` toggle for `MFE_ADMIN_EXT`) and `firm_entitlements` (the firm's fine-grained entitlement ceiling, strictly bounded by the firm's EEMS Group MFE-delegable ceiling).
* **Internal Fine-Grained Entitlements:** Day-to-day responsibility for assigning fine-grained entitlements (`user_entitlements`) directly to **internal users**.
* **Maker/Checker (`SOD-02` — Mandatory):** One `MFE_ADMIN_GIDA` user initiates a Data Group assignment, firm ceiling change, or internal user entitlement assignment; a different `MFE_ADMIN_GIDA` user approves it (`Maker_ID != Checker_ID`).

### 2.3 External MFE Admin (Firm Admin — `MFE_ADMIN_EXT`)
* **Coverage:** At least one user per issuer/dealer firm holds `MFE_ADMIN_EXT` access.
* **Scope & Visibility:** Strictly scoped to their own `ExternalFirm`. Can view only Data Groups assigned to their firm and users belonging to their firm.
* **User Attributes Displayed:** `loginId`, `firstName`, `lastName`, `email`, `currentEntitlements`, and `isDisabled` status.
* **Capabilities:**
  * **Proactive User Disablement ("Delete"):** Immediately disable a firm user from accessing the IAS portal (`is_disabled = true`) as Step 1 of offboarding while GIDA completes full enterprise offboarding.
  * **Fine-Grained Entitlement Assignment:** Assign IAS workflow privileges (`user_entitlements`) to firm users, strictly validated against `firm_entitlements` (and bounded by the EEMS Group ceiling).
  * **Data Group Subsetting:** Assign subsets of the firm's assigned Data Groups to firm users (e.g., splitting a 3-dealer collection as 1 to User A, 2 to User B, and retaining all 3 for the admin).
  * **Preferences:** Configure report delivery and UI/app preferences (MFE-local, outside EEMS).
* **Maker/Checker (`SOD-02` — Optional / Toggleable per Firm):** Controlled by `firm_settings.maker_checker_enabled` (managed by `MFE_ADMIN_GIDA`). When enabled, `MFE_ADMIN_EXT` changes require a second `MFE_ADMIN_EXT` checker within the same firm (`Maker_ID != Checker_ID`). When disabled, changes take effect immediately.

### 2.4 IT Support (`IT_SUPPORT_RO`)
* **Scope:** **Not** an MFE Admin; `FunctionalUnit: IT_SUPPORT`.
* **Access:** Read-only (`View`) access to all MFE Admin views and records (all Dual-List Builders, toggles, and action controls render in read-only/disabled mode without triggering `403` errors on load).

---

## 3. Functional & UI/UX Requirements

### 3.1 Data Group Lifecycle (`MFE_ADMIN_BIZ`)
* **Creation:** Build Data Groups from Static Data items (`PRODUCT`, `DEALER`, `ISSUING_AGENCY`) using a **Dual-List Builder** (Available vs. Assigned). Configure `region`, `is_reusable` / `target_firm_id`, `allows_direct_issuance`, and `placing_dealer_restricted`.
* **Contextual Visibility:** Display only active, region-appropriate Data Groups in the UI.
* **Versioned Editing & Approval:** Approved (`ACTIVE`) Data Groups can be edited. While an edit is in `PENDING_APPROVAL`, the previously approved version (`vN`) **remains `ACTIVE`** for all assigned firms/users. Upon checker approval, `vN+1` is atomically promoted to `ACTIVE` and `vN` is marked `SUPERSEDED`.
* **Deactivation:** Active Data Groups can be deactivated (`is_active = false`). Deactivated items are excluded from API responses by default in Phase 1.1.
* **Deletion:** Hard delete is permitted **only** if the Data Group has never been approved or is still in `PENDING_APPROVAL` status.

### 3.2 UI Controls & UX Standards (`mfe-admin-ui`)
* **Styling:** Import `src/styles/org-theme.css` first with Tailwind CSS fallback using semantic tokens/CSS variables (no hardcoded hex values).
* **Dual-List Builder (Used Across All 3 Admin Workflows):**
  1. `MFE_ADMIN_BIZ`: Static Data items → Data Group.
  2. `MFE_ADMIN_GIDA`: Data Groups → Firm or User.
  3. `MFE_ADMIN_EXT`: Firm's Data Group items → Firm User (subset).
  * Must include inline client-side search/filter, bulk "Add All / Remove All", and visual diff indicators for pending edits.
* **Maker/Checker UI States:**
  * Status badges: `ACTIVE`, `PENDING_APPROVAL`, `HAS_PENDING_EDIT`.
  * **Side-by-side Diff View** (Active vN vs. Proposed vN+1) in the Pending Approvals Queue.
  * When a Maker views their own pending item, disable the **Approve** button with tooltip: *"SOD-02: You cannot approve your own change."*
* **Typeahead Search (Scale: 4,000–7,000 GIDA Users; 3–50 Firms / External Users):**
  * Single search text box (no multi-field paginated search page).
  * Trigger API call only after **≥ 3 characters** with 250–300 ms debounce.
  * Cap results at 25 matches per query; display explicit *"Type at least 3 characters"* and *"No matches found"* states; support keyboard navigation.
  * Users searchable by `loginId`; firms searchable by `name` or `id`.

---

## 4. Database Schema & Liquibase Changes (Oracle & H2 Compatible)

Extend existing Phase 1 tables and replace `mfe_external_action_elevations` with a unified, normalized model that supports both internal (`MFE_ADMIN_GIDA`) and external (`MFE_ADMIN_EXT`) fine-grained entitlements.

| Table | Change Type | Key Columns & Rules |
| :--- | :--- | :--- |
| **`mfe_data_groups`** | **Extend (Phase 1)** | `id`, `group_code`, `version` (int), `parent_group_id` (nullable FK for draft edits), `name`, `region`, `group_type`, `is_reusable`, `target_firm_id`, `allows_direct_issuance`, `placing_dealer_restricted`, `status` (`PENDING_APPROVAL`, `ACTIVE`, `SUPERSEDED`), `is_active` (boolean), `maker_id`, `checker_id`. |
| **`mfe_data_group_items`** | **New** | `id`, `data_group_id` (FK → `mfe_data_groups.id`), `static_data_type` (`PRODUCT`, `DEALER`, `ISSUING_AGENCY`), `static_data_id`. |
| **`mfe_user_data_group_assignments`** | **Extend (Phase 1)** | `id`, `target_type` (`FIRM`, `USER`), `user_id` (nullable), `external_firm`, `data_group_id`, `subset_item_ids_json` (nullable; used when `MFE_ADMIN_EXT` assigns a subset), `status` (`PENDING_APPROVAL`, `ACTIVE`), `maker_id`, `checker_id`. |
| **`firm_settings`** | **New** | `firm_id` (PK), `firm_name`, `region`, `maker_checker_enabled` (boolean, default `true`), `is_active`, `updated_by`, `updated_at`. |
| **`mfe_user_access_status`** | **New** | `user_id` (PK), `external_firm`, `is_disabled` (boolean, default `false`), `disabled_by`, `disabled_at`. *(Evaluated fail-closed in `api-service` before capability evaluation.)* |
| **`workflows`** | **New** | `workflow_id` (PK), `code`, `name`, `is_active`. |
| **`entitlement_definitions`** | **New** | `entitlement_id` (PK), `workflow_id` (FK), `code` (**1:1 canonical key from `entitlement-mappings-kotlin` `capabilities.json`**, e.g., `ui:action:issuance:create`), `description`, `is_active`. |
| **`firm_entitlements`** | **New** | `firm_id` (PK/FK → `firm_settings.firm_id`), `entitlement_id` (PK/FK → `entitlement_definitions.entitlement_id`), `is_active`, `status`, `maker_id`, `checker_id`. *(Strictly bounded by EEMS Group's MFE-delegable ceiling.)* |
| **`user_entitlements`** | **New (Replaces `mfe_external_action_elevations`)** | `user_id` (PK), `firm_id` (nullable for internal users), `entitlement_id` (PK/FK), `status` (`PENDING_APPROVAL`, `ACTIVE`), `maker_id`, `checker_id`. *(When assigned by `MFE_ADMIN_EXT`, backend enforces `entitlement_id` exists and is active in `firm_entitlements` for `firm_id`.)* |
| **`workflow_four_eyes_state` & `entitlement_audit_log`** | **Retain (Phase 1)** | Unchanged; all Phase 1.1 mutations write to `entitlement_audit_log`. |

### Policy Engine Integration (`entitlement-contract` & `entitlement-mappings-kotlin`)
* `entitlement_definitions.code` uses the exact capability keys exported in `capabilities.json` so database records, Spring Boot enforcement, Kotlin DSL rules, and React `<FeatureGate>` keys never drift.
* On `GET /api/v1/me/capabilities`, `api-service` checks `mfe_user_access_status.is_disabled`: if `true`, all operational/admin capabilities resolve to `allowed = false` (reason: `USER_DISABLED_BY_FIRM_ADMIN`).

---

## 5. Backend REST API Contracts (`api-service`)

All endpoints enforce Spring Security 7.2.0 `AuthorizationManager` checks and return RFC 9457 `ProblemDetail` on `400`/`403`/`409` errors.

### 5.1 Pluggable Static Data & Typeahead Search
* `GET /api/v1/static-data/{type}` — Valid `{type}` allowlist: `PRODUCT`, `DEALER`, `ISSUING_AGENCY` (returns `400 ProblemDetail` for unknown types). Uniform item envelope: `{ id, code, name, region, active, attributes }`. Local profile reads JSON fixtures from `src/main/resources/static-data-mocks/`.
* `GET /api/v1/users/search?q={term}` — Enforces `q.length >= 3`; returns up to 25 matching users (`loginId`, `firstName`, `lastName`, `email`, `externalFirm`, `isDisabled`, `currentEntitlements`). Scoped to own firm for `MFE_ADMIN_EXT`.
* `GET /api/v1/firms/search?q={term}` — Enforces `q.length >= 3`; returns up to 25 matching firms (`firmId`, `name`, `region`, `makerCheckerEnabled`).

### 5.2 Data Groups (`MFE_ADMIN_BIZ`; Read-Only for `GIDA`, `EXT` [scoped], `IT_SUPPORT_RO`)
* `GET /api/v1/data-groups?region={region}` — Returns active Data Groups (`is_active = true`) plus any pending draft indicator for authorized admins.
* `POST /api/v1/data-groups` — Creates a new Data Group in `PENDING_APPROVAL`.
* `PUT /api/v1/data-groups/{id}` — Creates a `PENDING_APPROVAL` draft version (`vN+1`) linked to active `vN` without interrupting active assignments.
* `DELETE /api/v1/data-groups/{id}` — Allowed only while `PENDING_APPROVAL` / never approved (`409 Conflict` otherwise).
* `POST /api/v1/data-groups/{id}/deactivate` — Sets `is_active = false` (hidden from subsequent `GET` responses).

### 5.3 Firm Ceilings, Assignments & User Entitlements (`MFE_ADMIN_GIDA` & `MFE_ADMIN_EXT`)
* `GET /api/v1/firms/{firmId}/settings` & `PUT /api/v1/firms/{firmId}/settings` — Manage `maker_checker_enabled` (`MFE_ADMIN_GIDA`).
* `GET /api/v1/firms/{firmId}/entitlements` & `PUT /api/v1/firms/{firmId}/entitlements` — Manage firm ceiling (`MFE_ADMIN_GIDA`; validated against EEMS Group ceiling).
* `GET /api/v1/users/{userId}/entitlements` & `PUT /api/v1/users/{userId}/entitlements` — Assign fine-grained entitlements (`MFE_ADMIN_GIDA` for internal users; `MFE_ADMIN_EXT` for own-firm users, validated against `firm_entitlements`).
* `POST /api/v1/assignments/data-groups` — Assign Data Groups to firm/user (`MFE_ADMIN_GIDA`) or Data Group subsets to firm user (`MFE_ADMIN_EXT`).
* `POST /api/v1/users/{userId}/disable` — Proactively disables a firm user from portal access (`MFE_ADMIN_EXT`, own firm only).

### 5.4 Pending Approvals Queue (`SOD-02` Enforcement)
* `GET /api/v1/approvals/pending` — Lists pending Data Groups (with active-vs-proposed diff), assignments, firm ceiling changes, and user entitlement changes visible to the caller's role/scope.
* `POST /api/v1/approvals/{recordId}/approve` — Enforces `Maker_ID != Checker_ID` (returns `403 ProblemDetail` on violation), promotes pending state to `ACTIVE`, and logs to `entitlement_audit_log`.
* `POST /api/v1/approvals/{recordId}/reject` — Discards pending draft/request and logs to `entitlement_audit_log`.