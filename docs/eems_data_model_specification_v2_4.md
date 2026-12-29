# Issuer Services — Enterprise Entitlement Management System (EEMS) Data Model Specification

**Version:** 2.4 *(Supersedes v2.3)*

**Status:** Aligned to Phase 1 Issuance & Asset Servicing rollout. Incorporates consolidated `OPERATIONS` `FunctionalUnit` (merging `OPS_ISSUANCE` and `OPS_PAYMENTS`), runtime 4-eyes enforcement for `SOD-01` and `SOD-02`, standardized `Confirm`/`Affirm` → `Check_L1` action mapping, `ECP` → `Commercial_Paper` (`EMEA`) product mapping, `Role: BONDHOLDER` (small Investors) support in `debt_issuance_ext` for Direct Issuance, and internal OPS Action profiles (*Clerk* / *Supervisor* / *Super User*) without adding internal `Role` entities.

**Scope:** Target-state, coarse-grained EEMS Data Model (Entities, Generic Actions, Groups, Page 1 → Page 2 Portal UX Contract, Navigation Mapping, MFE Admin & Support Context, Static & Runtime SoD Evaluation Rules, and Access Request Portal Examples). *(Legacy `IPA` role and product notes are maintained separately in `eems_legacy_ipa_migration.md` as historical reference only; `IAS` replaces `IPA` permanently. Dealer API entitlements are out of scope for the portal design and will be covered in service design.)*

**Out of Scope (Handled Outside EEMS):** Fine-grained deal/MNPI walls, asymmetric `Region × Product` pairing, Issuer vs. Dealer vs. Investor data/feature filtering via Data Groups (e.g., *Manual Trade*, *Direct ISIN Request* for non-EPIM clients, and *Payment* visibility for Placing Dealers), external workflow action elevation inside MFE, runtime 2-level Maker-Checker routing (`Maker_ID != Checker_ID`), emergency audited single-person overrides, financial/dollar thresholds, Data Group authoring, sub-group slicing, report-delivery selections, and UI preferences inside the MFE.

---

## 1. Architecture Overview (Two-Layer Split)

| Layer | Responsibility | Examples |
| :--- | :--- | :--- |
| **Inside EEMS** *(This Document)* | Coarse-grained **Entities**, **Generic Actions**, **Groups**, **Portal UX Linking**, static **SoD Policies** (`SOD-03`–`SOD-10`), and **MFE Admin / Support** ceilings. Grants exact workflow actions for **Internal** users and safe-by-default **`View`** baseline for **External** users. | `UserType`, `FunctionalUnit`, `ExternalFirm`, `Region`, `Application`, `Product`, `Module`, `Action`, `Role` |
| **Outside EEMS** *(Fine-Grained Policy Layer / MFE)* | Dynamic business rules, data-level walls, Data Group creation, Issuer/Dealer/Investor UI & feature slicing, **external workflow action elevation** (`Create`/`Modify`/`Delete`/`Check_L1`/`Check_L2`/`Export` via `MFE_ADMIN_EXT`), sub-group slicing, report delivery, UI preferences, and **runtime 4-eyes checks (`SOD-01` & `SOD-02`)**. | MNPI deal-level overrides, Dealer lists, Issuing Agencies, CUSIP/ISIN walls, dollar limits, regional CSD/rail routing (PIM, EPIM, local CSDs) |

---

## 2. EEMS Entities (Building Blocks)

Entities are typed value collections selected or locked on **Page 2** of the Access Request Portal.

| Entity Name | Allowed Values / Examples | Purpose |
| :--- | :--- | :--- |
| **`UserType`** | `Internal`, `External` | Separates internal employees/OPS from external client/vendor personas. Single-select / IdP-locked. |
| **`FunctionalUnit`** | `SALES`, `SALES_SUP`, `CLIENT_SVC`, `TRM`, `ANALYTICS`, `OPS_TXN_SETUP`, `OPERATIONS`, `OPS_LEDGER`, `OPS_RECON`, `IT_SUPPORT`, `GIDA` | Maps the internal operating model using standardized functional units. **`OPERATIONS`** consolidates legacy `OPS_ISSUANCE` and `OPS_PAYMENTS` so a single OPS user can request both `debt_issuance_ops` and `payments_ops` in one request. *(Internal requests only.)* |
| **`ExternalFirm`** | *(Tenant / Firm ID from IdP)* | Anchors external client requests and **External Firm MFE Admin** ceilings to a single client firm. *(External requests only; IdP-locked.)* |
| **`Region`** | `NAM`, `EMEA`, `LATAM`, `APAC` | Top-level geography and compliance boundary. All four regions are enabled in EEMS; regional issuance rail routing (`NAM` → PIM/CUSIP, `EMEA` → EPIM/ISIN, `LATAM`/`APAC` → EPIM/PIM or domestic CSDs) is handled in the application/MFE layer. |
| **`Application`** | `Deal Execution Portal` (`DEP`), `Issuance & Asset Servicing` (`IAS`) | `DEP`: Deal Onboarding & Maintenance. `IAS`: Issuing & Paying Agent, Debt & Direct Issuance, Settlement, Servicing, Ledger & Reconciliation *(replaces legacy `IPA`)*. Always explicitly **locked** or **picked** on Page 2. |
| **`Product`** | `Bond`, `MTN`, `Commercial_Paper`, `CD`, `Escrow` | Financial instrument / deal types processed by `DEP` and `IAS`. **EPIM Product Mapping:** `ECP` maps to `Product: Commercial_Paper` + `Region: EMEA`; `MTN` and `Bond` map directly. *(Excludes service roles/mandates such as `Agency_Paying_Agent` and `Corporate_Trust`.)* |
| **`Module`** | `Deal_Onboarding`, `Deal_Maintenance`, `Issuance_Mgmt`, `Trade_Settlement_Mgmt`, `Corporate_Actions`, `Payments`, `Ledger`, `Reconciliation`, `Reports`, `Dashboards`, `MFE_Admin` | Functional capability inside `DEP` or `IAS`. `Issuance_Mgmt` unifies Programs & Issuance and Direct Issuance (extensible for future splits). `Payments` covers Payments & Rates; `Corporate_Actions` remains separate from Rates. `MFE_Admin` is the formal module for MFE administration. |
| **`Role`** | `ISSUER`, `DEALER`, `COUNSEL`, `PAYING_AGENT`, `BONDHOLDER`, `AUDITOR`, `MFE_ADMIN_BIZ`, `MFE_ADMIN_GIDA`, `MFE_ADMIN_EXT`, `IT_SUPPORT_RO` | Reserved strictly for external business personas, MFE Admin capabilities, and read-only IT support (not used for internal OPS). `ISSUER`, `DEALER`, and `BONDHOLDER` (small Investors without EPIM) share `debt_issuance_ext`; data and sub-menu visibility are enforced downstream via Data Groups. |

---

## 3. Standardized Generic Actions

* **Default `View` Rule:** `View` is granted by default whenever a user has access to a `Module`; Data Groups control which records are visible.
* **Internal vs. External Grant Model:**
  * **Internal Users:** EEMS directly grants the exact permitted workflow actions (`View`, `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Attest`, `Export`).
  * **External Users:** EEMS grants baseline **`View`** (safe default) + Group/Module membership. **`MFE_ADMIN_EXT`** elevates firm users to permitted workflow actions inside the MFE, bounded by the Group's MFE-delegable actions and local `SOD-02` 4-eyes checks.
* **Confirm / Affirm Action Mapping:** Trade, Issuance, and Servicing Payment confirmations/affirmations (including the final human affirmation step in automated `SYSTEM_EPIM` workflows) map to **`Check_L1`** (preferred for 4-eyes auditability) or `Modify` (if status-only).

| Action | Binding Target | Description | Typical Assignment |
| :--- | :--- | :--- | :--- |
| **`View`** | `(Group, Application, Module)` | Baseline read-only access to records and dashboards. | All roles by default; `IT_SUPPORT_RO` |
| **`Create`** *(or `Make_L1`)* | `(Group, Application, Module)` | Initiate a new transaction, ISIN request, ledger entry, break adjustment, or onboarding record. | Internal Clerks/Supervisors (EEMS); External Makers (elevated in MFE) |
| **`Modify`** *(or `Edit`)* | `(Group, Application, Module)` | Update an existing draft or active record. | Internal Clerks/Supervisors (EEMS); External Makers (elevated in MFE) |
| **`Delete`** | `(Group, Application, Module)` | Remove or cancel draft/eligible records. | Supervisors / Super Users *(subject to runtime `SOD-02`)* |
| **`Check_L1`** | `(Group, Application, Module)` | First-level 4-eyes verification, approval, and **Trade/Payment/Issuance Affirmation**. | Supervisors, TRM Checkers (EEMS); External Checkers/Affirmers (elevated in MFE) |
| **`Check_L2`** | `(Group, Application, Module)` | Second-level / senior approval *(independent tier from `Check_L1`)*. | Super Users, Senior Checkers |
| **`Attest`** | `(Group, Application, Module)` | Period-end substantiation / account certification sign-off. | `OPS_RECON` certifiers |
| **`Export`** | `(Group, Application, Module)` | Download CSV / Excel / PDF reports. | `ANALYTICS`, Ops/TRM operational reports, Auditors (EEMS); External users (elevated in MFE) |
| **`Admin`** | `(Group, Application, Module: MFE_Admin)` | Manage MFE Admin capabilities within a bounded ceiling *(cannot modify EEMS itself)*. | `MFE_ADMIN_BIZ`, `MFE_ADMIN_GIDA`, `MFE_ADMIN_EXT` |

### 3.1 Internal `OPERATIONS` Action Profiles (No New `Role` Entities)
Internal OPS authority tiers are provisioned via EEMS **Action combinations** on `debt_issuance_ops` and `payments_ops` (which automatically extend to Direct Issuance under `Issuance_Mgmt`):
* **Clerk:** `View`, `Create`, `Modify` — Enter, view, and update trades/requests; cannot verify, cancel (`Delete`), approve, or administer.
* **Supervisor:** `View`, `Create`, `Modify`, `Delete`, `Check_L1`, `Export` — All Clerk capabilities plus verifying, affirming, and canceling Clerk-entered items (enforced via runtime `Maker_ID != Checker_ID`).
* **Super User (Senior Supervisor):** `View`, `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Export` — Full lifecycle authority across tiers, still subject to runtime `Maker_ID != Checker_ID`. *(Any emergency single-person override must be handled as an audited, time-bound exception in the App/MFE layer, not as a permanent EEMS Action.)*

---

## 4. Multi-Group Composition, Navigation Mapping & Portal UX Rules

### 4.1 Portal UX Rules

1. **Single `UserType` Lock (Page 1):** A single access request cannot mix `Internal` and `External` Groups; selecting a Group on Page 1 immediately disables Groups with the opposite `UserType`.
2. **Per-Group Scoped Sections (Page 2):** When multiple Groups are selected on Page 1, Page 2 renders a **distinct collapsible section per Group** rather than flattening all Entity/Action pickers into one shared bag. Shared header attributes (`UserType`, `FunctionalUnit` for internal, `ExternalFirm` for external) are entered once at the top of Page 2 and inherited by every section.
3. **Deterministic `Application` Binding:** Every Group either **locks** `Application` (read-only badge on Page 2) or **exposes** it as a required picker. `Application` is never left implicit.
4. **Baseline `Dashboards` & `Reports`:** Every operational and external Group includes `Dashboards` and `Reports` (`View` by default), with record-level visibility filtered by Data Groups in MFE.
5. **Action Binding Rule:** All actions bind to a `(Group, Application, Module)` tuple. The `Admin` action binds strictly to `Module: MFE_Admin` and never inherits onto transactional Modules.
6. **Per-Application Module Filtering:** On multi-app picker Groups (`DEP`, `IAS`), Page 2 renders only valid modules for the selected application (`DEP`: `Deal_Onboarding`, `Deal_Maintenance`, `Reports`, `Dashboards`, `MFE_Admin`; `IAS`: `Issuance_Mgmt`, `Trade_Settlement_Mgmt`, `Corporate_Actions`, `Payments`, `Ledger`, `Reconciliation`, `Reports`, `Dashboards`, `MFE_Admin`).

### 4.2 High-Level Navigation-to-Module Mapping (`navigation.md` Alignment)

| Application | Portal Top-Level Menu / Submenu | EEMS `Module` | Notes / MFE & Data Group Controls |
| :--- | :--- | :--- | :--- |
| **`IAS`** | **Dashboard / Work Queue** → Overview & Tasks | `Dashboards` | Included in all groups by default; surfaces Pending Affirmations & ISIN Status filtered by Data Group. |
| **`IAS`** | **Issuance & Asset Servicing** → 1. Programs & Issuance & 2. Direct Issuance (ISIN/CUSIP Requests) | `Issuance_Mgmt` | Merged across all 4 regions. *Manual Trade* gated to `Role: DEALER`; *Direct Issuance* gated via Data Group for small `ISSUER`, `DEALER`, and `BONDHOLDER` clients without EPIM, plus `OPERATIONS`. |
| **`IAS`** | **Issuance & Asset Servicing** → 3. Trade & Settlement | `Trade_Settlement_Mgmt` | Confirmations/affirmations (Issuers & OPS), DvP, CSD settlement, trade processing workflow, fails. |
| **`IAS`** | **Issuance & Asset Servicing** → 4. Payments & Rates | `Payments` | Coupon/maturity schedules, variable rate calculations, servicing payment confirmations (Issuers & OPS), payouts *(Placing Dealer restrictions enforced via Data Group / `Role`)*. |
| **`IAS`** | **Issuance & Asset Servicing** → 5. Corporate Actions | `Corporate_Actions` | Redemptions, calls, amendments, notices, elections. *(Feature-flagged in MFE until Phase 2.)* |
| **`IAS`** | **Issuance & Asset Servicing** → 6. Ledger, Reconciliation & Substantiation | `Ledger`, `Reconciliation` | Separate modules inside EEMS for strict SoD (`SOD-06`–`SOD-09`). Displayed as *Balances & Positions* (`Ledger`) for external Issuers. |
| **`IAS`** | **Issuance & Asset Servicing** → 7. Reports & Documents | `Reports` | Included in all groups by default; filtered by Data Group. |
| **`IAS` / `DEP`** | **Administration** → User & Role Management | `MFE_Admin` | Mapped to `MFE_ADMIN_EXT` (External Admin) and `MFE_ADMIN_BIZ` / `MFE_ADMIN_GIDA` (Internal Admin). |
| **`DEP`** | *(Not in `navigation.md` — Separate Portal)* | `Deal_Onboarding`, `Deal_Maintenance` | In scope of EEMS; actions controlled by `FunctionalUnit` (`TRM` onboarding; `OPS_TXN_SETUP` / `SALES_SUP` full lifecycle). |

---

## 5. Page 1 → Page 2 Group-Entity-Action Contract

*(Group keys below are the single canonical IDs across EEMS and migration documentation. `debt_issuance_ops` and `payments_ops` remain distinct Groups to preserve `SOD-06`, `SOD-07`, and `SOD-09`, while sharing `FunctionalUnit: OPERATIONS`.)*

| Group Name | Group Key | `UserType` | `Application` (Locked or Picker) | Linked Entities (Page 2) | Permitted `Action` Values | Primary Users / Operating Model |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Deal Onboarding & Maintenance** | `dep_onboarding_ops` | `Internal` | **Locked:** `DEP` | `FunctionalUnit` (`SALES_SUP`, `OPS_TXN_SETUP`), `Region`, `Product`, `Module` (`Deal_Onboarding`, `Deal_Maintenance`, `Reports`, `Dashboards`) | `View`, `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Export` | `SALES_SUP`, `OPS_TXN_SETUP` (full `DEP` lifecycle) |
| **Debt & Direct Issuance (External Client)** | `debt_issuance_ext` | `External` | **Locked:** `IAS` | `ExternalFirm` *(IdP-locked)*, `Region`, `Product`, `Module` (`Issuance_Mgmt`, `Trade_Settlement_Mgmt`, `Corporate_Actions`, `Payments`, `Ledger`, `Reports`, `Dashboards`), `Role` (`ISSUER`, `DEALER`, `BONDHOLDER`) | **EEMS Baseline:** `View` *(safe default)* <br> **MFE-Delegable Ceiling:** `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Export` | External `ISSUER`, `DEALER`, and small `BONDHOLDER` (Investor) users; `MFE_ADMIN_EXT` elevates workflow actions in MFE; Data Groups gate Direct Issuance & features |
| **Debt & Direct Issuance** | `debt_issuance_ops` | `Internal` | **Locked:** `IAS` | `FunctionalUnit` (`OPERATIONS`), `Region`, `Product`, `Module` (`Issuance_Mgmt`, `Trade_Settlement_Mgmt`, `Reports`, `Dashboards`) | `View`, `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Export` | `OPERATIONS` Clerks/Supervisors/Super Users *(acting on behalf of clients is captured in the audit trail)* |
| **Corporate Actions Operations** | `corporate_actions_ops` | `Internal` | **Locked:** `IAS` | `FunctionalUnit` (`OPERATIONS`), `Region`, `Product`, `Module` (`Corporate_Actions`, `Reports`, `Dashboards`) | `View`, `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Export` | Asset servicing lifecycle operations *(runtime 4-eyes with `payments_ops`)* |
| **Payments & Settlement Operations** | `payments_ops` | `Internal` | **Locked:** `IAS` | `FunctionalUnit` (`OPERATIONS`), `Region`, `Product`, `Module` (`Payments`, `Reports`, `Dashboards`) | `View`, `Create`, `Modify`, `Check_L1`, `Check_L2`, `Export` | `OPERATIONS` *(isolated from Ledger/Recon via `SOD-06`, `SOD-07`, `SOD-09`; `Delete` excluded by default)* |
| **Ledger Operations** | `ledger_ops` | `Internal` | **Locked:** `IAS` | `FunctionalUnit` (`OPS_LEDGER`), `Region`, `Product`, `Module` (`Ledger`, `Reports`, `Dashboards`) | `View`, `Create`, `Modify`, `Check_L1`, `Check_L2`, `Export` | `OPS_LEDGER` *(isolated for strict SoD)* |
| **Reconciliation & Substantiation Operations** | `recon_substantiation_ops` | `Internal` | **Locked:** `IAS` | `FunctionalUnit` (`OPS_RECON`), `Region`, `Product`, `Module` (`Reconciliation` + read-only `Payments`, `Ledger`, `Reports`, `Dashboards`) | `View`, `Create`, `Modify`, `Check_L1`, `Check_L2`, `Attest`, `Export` | `OPS_RECON` *(isolated for strict SoD; `View` on `Payments`/`Ledger` exempt from `SOD-07`/`SOD-08`)* |
| **Transaction Relationship Manager** | `trm` | `Internal` | **Picker:** `DEP`, `IAS` | `FunctionalUnit` (`TRM`), `Region`, `Product`, `Module` (`Deal_Onboarding`, `Deal_Maintenance`, `Trade_Settlement_Mgmt`, `Reports`, `Dashboards`) | `View`, `Create` *(`DEP` Deal Onboarding)*, `Check_L1`, `Export` | `TRM` *(can onboard deals in `DEP`; excludes `Payments` release)* |
| **Internal Read-Only & Analytics** | `readonly_analytics` | `Internal` | **Picker:** `DEP`, `IAS` | `FunctionalUnit` (`SALES`, `CLIENT_SVC`, `ANALYTICS`), `Region`, `Product`, `Module` (`Reports`, `Dashboards`) | `View`, `Export` | `SALES`, `CLIENT_SVC`, `ANALYTICS` |
| **External Portal Access** | `external_portal_access` | `External` | **Picker:** `DEP`, `IAS` | `ExternalFirm` *(IdP-locked)*, `Region`, `Product`, `Module` (`Reports`, `Dashboards`, `Corporate_Actions`), `Role` (`COUNSEL`, `PAYING_AGENT`, `BONDHOLDER`, `AUDITOR`) | **EEMS Baseline:** `View` <br> **MFE-Delegable Ceiling:** `Export` | External read-only / non-issuance personas |
| **Internal Business MFE Admin (Master User)** | `mfe_admin_biz` | `Internal` | **Picker:** `DEP`, `IAS` | `FunctionalUnit` *(any — no fixed unit lock)*, `Region`, `Product`, `Module` (`MFE_Admin`), `Role` (`MFE_ADMIN_BIZ`) | `Admin` | Master Users across functional units *(Data Group authoring)* |
| **GIDA Entitlement Admin** | `mfe_admin_gida` | `Internal` | **Picker:** `DEP`, `IAS` | `FunctionalUnit` (`GIDA`), `Region`, `Module` (`MFE_Admin`), `Role` (`MFE_ADMIN_GIDA`) | `Admin` | Dedicated GIDA entitlement team *(Data Group assignment only; no business-processing module access)* |
| **External Firm MFE Admin** | `mfe_admin_ext` | `External` | **Picker:** `DEP`, `IAS` | `ExternalFirm` *(IdP-locked)*, `Region`, `Product`, `Module` (`MFE_Admin`), `Role` (`MFE_ADMIN_EXT`) | `Admin` | External client Admin users *(manages firm users, sub-groups, and MFE action elevation)* |
| **IT Support (Read-Only)** | `it_support_ro` | `Internal` | **Picker:** `DEP`, `IAS` | `FunctionalUnit` (`IT_SUPPORT`), `Region`, `Product`, `Module` (`MFE_Admin` + select app modules), `Role` (`IT_SUPPORT_RO`) | `View` | IT Support *(read-only diagnostics; no `Admin` rights)* |

---

## 6. MFE Admin & Support Context

1. **Internal Business MFE Admin (`mfe_admin_biz` / `MFE_ADMIN_BIZ` — Master User)**
   * Can belong to any `FunctionalUnit` (no fixed unit lock).
   * Creates reusable internal Data Group templates and custom external Data Groups (**EMEA:** collections of Issuing Agencies and Dealers; **NAM:** collections of Products).
   * **Maker/Checker required:** One `MFE_ADMIN_BIZ` user creates the Data Group, and a **different** `MFE_ADMIN_BIZ` user approves it before it becomes assignable.

2. **GIDA Entitlement Admin (`mfe_admin_gida` / `MFE_ADMIN_GIDA`)**
   * Dedicated firm-wide entitlement department (`FunctionalUnit: GIDA`).
   * Assigns Data Groups created by `MFE_ADMIN_BIZ` to **external users in EMEA** and to **both internal and external users in NAM**.
   * **No access to any business-processing module** (including `View`); scoped strictly to `Module: MFE_Admin`.
   * **Maker/Checker required:** One `MFE_ADMIN_GIDA` user assigns the Data Group / product group, and a **different** `MFE_ADMIN_GIDA` user approves it.

3. **External Firm MFE Admin (`mfe_admin_ext` / `MFE_ADMIN_EXT`)**
   * `UserType: External` + `ExternalFirm` + `Module: MFE_Admin` + `Role: MFE_ADMIN_EXT` + `Action: Admin`.
   * Can **only** manage users belonging to their own external client firm (`ExternalFirm`) and operate on Data Groups assigned to them by GIDA.
   * **Action Elevation & Override:** Because EEMS provisions external users with baseline **`View`** only, `MFE_ADMIN_EXT` grants/elevates permitted workflow actions (`Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Export`) inside the MFE within the firm's Group ceiling, creates **sub-groups** (strict subsets of assigned Data Groups), and configures report delivery and UI preferences *(outside EEMS)*.
   * **Subset validation and `SOD-02` Maker/Checker enforcement on delegated firm roles are enforced locally inside the MFE layer.**
   * **Cannot** grant internal (`_ops`) Groups or modify Enterprise EEMS configuration.

4. **IT Support (`it_support_ro` / `IT_SUPPORT_RO`)**
   * `UserType: Internal` + `FunctionalUnit: IT_SUPPORT` + `Role: IT_SUPPORT_RO` + `Action: View`.
   * **Read-only (`View`) access** to `MFE_Admin` records and select application modules for diagnostics and support.
   * **Not** an MFE Admin; cannot create, modify, delete, approve, or administer MFE entities or Data Groups, and cannot hold transactional write/approve/attest rights (`SOD-10`).

---

## 7. Separation of Duties (SoD) Matrix (Static & Runtime)

* **Static Evaluation Timing (`StaticBlock`):** Evaluates in EEMS against the **effective union** of `(Existing Active Entitlements ∪ Pending Requests ∪ Current Request Draft)` and blocks violations inline on **Page 2**.
* **Runtime 4-Eyes Enforcement (`SOD-01` & `SOD-02`):** Enforced dynamically inside the **Application / MFE layer** (`Maker_ID != Checker_ID`), allowing `OPERATIONS` users to hold both `debt_issuance_ops` and `payments_ops` and rotate between Maker (`Create`/`Modify`) and Checker (`Check_L1`/`Check_L2`) roles across different transactions. In automated EPIM workflows, `SYSTEM_EPIM` is recorded as `Maker_ID` so human affirmation (`Check_L1`) does not trigger self-approval conflicts.
* **Read-Only Exemption (`recon_substantiation_ops`):** `View` on `Payments` and `Ledger` inside `recon_substantiation_ops` is explicitly **exempt** from `SOD-07` and `SOD-08` provided no `Create`, `Modify`, `Check_L1`, `Check_L2`, or `Attest` actions are granted on those modules.

| Rule ID | Rule Name | Conflict A | Cannot Combine With (Conflict B) | Scope | Enforcement |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **SOD-01** | **Payment vs. Issuance & Corporate Actions** | `payments_ops` | `debt_issuance_ops`, `corporate_actions_ops` *(same actor cannot both initiate an issuance/event and release/approve the resulting payment)* | Cross-Group (Transaction-level) | **Runtime 4-Eyes (App/MFE)** |
| **SOD-02** | **Maker vs. Checker (4-Eyes)** | `Create`, `Modify`, or `Delete` *(including OPS transactions, Data Group authoring/assignment, and MFE-elevated external workflow rights)* | `Check_L1`, `Check_L2`, or `Attest` *(same actor cannot both initiate and approve/affirm the same record: `Maker_ID != Checker_ID`)* | Same Record / Transaction (Internal & External) | **Runtime 4-Eyes (App/MFE)** |
| **SOD-03** | **Internal Admin vs. Operator / Module Isolation** | `MFE_ADMIN_BIZ`, `MFE_ADMIN_GIDA` (`Action: Admin`) | Any `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, or `Attest`; **`MFE_ADMIN_GIDA` is additionally blocked from all business-processing modules (including `View`)** | Cross-Group | `StaticBlock` (EEMS) |
| **SOD-04** | **BI/Analytics Export Isolation** | `readonly_analytics` (`Action: Export`) | Any `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, or `Attest` *(scoped strictly to `readonly_analytics`; does not block standard operational `Reports` exports in `_ops` groups)* | Cross-Group | `StaticBlock` (EEMS) |
| **SOD-05** | **Deal Setup vs. Payment Release** | `dep_onboarding_ops` (`Create`, `Modify`, or `Delete`) | `payments_ops` (`Check_L1` or `Check_L2`) | Cross-Group | `StaticBlock` (EEMS) |
| **SOD-06** | **Payment vs. Ledger** | `payments_ops` (`Create`/`Modify`/`Check_L1`/`Check_L2`) | `ledger_ops` (`Create`/`Modify`/`Check_L1`/`Check_L2`) | Cross-Group | `StaticBlock` (EEMS) |
| **SOD-07** | **Payment vs. Reconciliation** | `payments_ops` (`Create`/`Modify`/`Check_L1`/`Check_L2`) | `recon_substantiation_ops` (`Create`/`Modify`/`Check_L1`/`Check_L2`/`Attest`) *(read-only `View` exempt)* | Cross-Group | `StaticBlock` (EEMS) |
| **SOD-08** | **Ledger vs. Reconciliation** | `ledger_ops` (`Create`/`Modify`/`Check_L1`/`Check_L2`) | `recon_substantiation_ops` (`Create`/`Modify`/`Check_L1`/`Check_L2`/`Attest`) *(read-only `View` exempt)* | Cross-Group | `StaticBlock` (EEMS) |
| **SOD-09** | **3-Way Control Isolation (Composite)** | Any combination of **Payments** + **Ledger** + **Reconciliation** write/approve/attest rights | Evaluated across all active, pending, and draft grants | Cross-Group (User-level) | `StaticBlock` (EEMS) |
| **SOD-10** | **IT Support Read-Only Isolation** | `it_support_ro` (`IT_SUPPORT_RO`, `Action: View`) | Any transactional `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, or `Attest` action | Cross-Group (User-level) | `StaticBlock` (EEMS) |

### Open & Deferred Items
* **NAM Data Group product-level SoD:** Kept simplified for v2.4 (users cannot act outside assigned products); revisit whether cross-product vs. same-product SoD enforcement requires tighter Data Group-level checks.
* **`Non Empl/Temp`, TTL/auto-expiry, temporary `IAS` payment coverage, and periodic admin recertification:** Deferred for a future phase/ADR.

---

## 8. Access Request Portal Examples (Page 1 → Page 2)

### Example 1: External Client — Corporate Issuer (EMEA, Phase 1)
* **Page 1 (Group):** `Debt & Direct Issuance (External Client)` (`debt_issuance_ext`)
* **Page 2 Header:** `UserType: External` | `ExternalFirm: Global_Issuer_PLC`
* **Page 2 Section (`debt_issuance_ext`):** `Application: IAS` *(locked)* | `Region: EMEA` | `Product: Bond, MTN, Commercial_Paper` | `Module: Issuance_Mgmt, Trade_Settlement_Mgmt, Payments, Ledger, Reports, Dashboards` | `Role: ISSUER` | `Action: View` *(EEMS baseline; `MFE_ADMIN_EXT` elevates to `Create`/`Check_L1` in MFE for Direct Issuance and Trade/Payment Affirmation)*

### Example 2: Internal OPS — Supervisor Spanning Issuance & Payments (EMEA, Phase 1)
* **Page 1 (Groups):** `Debt & Direct Issuance` (`debt_issuance_ops`) + `Payments & Settlement Operations` (`payments_ops`)
* **Page 2 Header:** `UserType: Internal` | `FunctionalUnit: OPERATIONS`
* **Page 2 Section 1 (`debt_issuance_ops`):** `Application: IAS` *(locked)* | `Region: EMEA` | `Product: Bond, MTN, Commercial_Paper` | `Module: Issuance_Mgmt, Trade_Settlement_Mgmt, Reports, Dashboards` | `Action: View, Create, Modify, Delete, Check_L1, Export`
* **Page 2 Section 2 (`payments_ops`):** `Application: IAS` *(locked)* | `Region: EMEA` | `Product: Bond, MTN, Commercial_Paper` | `Module: Payments, Reports, Dashboards` | `Action: View, Create, Modify, Check_L1, Export`
* *(Runtime `SOD-01` & `SOD-02` enforced in App/MFE so the Supervisor cannot self-approve their own entries.)*

### Example 3: Internal OPS — Reconciliation & Substantiation
* **Page 1 (Group):** `Reconciliation & Substantiation Operations` (`recon_substantiation_ops`)
* **Page 2 Header:** `UserType: Internal` | `FunctionalUnit: OPS_RECON`
* **Page 2 Section (`recon_substantiation_ops`):** `Application: IAS` *(locked)* | `Region: NAM, EMEA` | `Product: Bond, MTN` | `Module: Reconciliation` *(+ read-only `Payments`, `Ledger`, `Reports`, `Dashboards`)* | `Action: View, Check_L1, Attest, Export`