# EEMS Capabilities

## 1. Core Design Principle (Two-Layer Split)

EEMS manages **coarse-grained, system-level entitlements**—defining who can access which application, scope, and module, enforcing static Separation of Duties (SoD), and setting administrative ceilings.

* **Inside EEMS:** Grants exact workflow actions for **Internal** users and a safe-by-default **`View`** baseline for **External** users, alongside bounded `Admin` ceilings for MFE administrators.
* **Outside EEMS (Downstream Applications & MFE Admin Layer):** Handles fine-grained, data-level controls—including **Data Groups**, deal/MNPI walls, CUSIP/ISIN limits, Issuer vs. Dealer UI/feature gating, dollar thresholds, **external workflow action elevation** (by `MFE_ADMIN_EXT`), and runtime 4-eyes (`Maker_ID != Checker_ID`) routing.

---

## 2. EEMS Building Blocks (Definition & `DEP` / `IAS` Examples)

* **Groups (Access Bundles & Request Templates):**
  * *Definition:* Named collections that bundle entitlements to simplify provisioning, represent business or operational functions, serve as Page 1 entry points in the request portal, and anchor static SoD rules.
  * *Examples (`DEP` / `IAS`):* *Deal Onboarding & Maintenance* (`dep_onboarding_ops`), *Debt & Direct Issuance (External Client)* (`debt_issuance_ext`), *Reconciliation & Substantiation Operations* (`recon_substantiation_ops`), and *GIDA Entitlement Admin* (`mfe_admin_gida`). Groups lock `UserType` (`Internal` vs. `External`) and include baseline `Dashboards` and `Reports` by default.

* **Entities (Typed Scope & Attribute Collections):**
  * *Definition:* Structured, typed attribute lists that define the boundaries, dimensions, and personas of access.
  * *Examples (`DEP` / `IAS`):*
    * **Identity & Scope:** `UserType`, `FunctionalUnit` (internal), `ExternalFirm` (external, IdP-locked), `Region` (`NAM`, `EMEA`, `LATAM`, `APAC`).
    * **Target Capability:** `Application` (`DEP`, `IAS`), `Product` (`Bond`, `MTN`, `Commercial_Paper`, `CD`, `Escrow`), `Module` (e.g., `Issuance_Mgmt`, `Trade_Settlement_Mgmt`, `Payments`, `Corporate_Actions`, `Ledger`, `Reconciliation`, `Dashboards`, `Reports`, `MFE_Admin`).
    * **Persona / Admin Ceiling:** `Role` — used selectively for external business personas (`ISSUER`, `DEALER`, `COUNSEL`, `PAYING_AGENT`, `BONDHOLDER`, `AUDITOR`), MFE administrators (`MFE_ADMIN_BIZ`, `MFE_ADMIN_GIDA`, `MFE_ADMIN_EXT`), and read-only support (`IT_SUPPORT_RO`).

* **Actions (Permitted Operations):**
  * *Definition:* Standardized verbs representing the operations a user is allowed to perform on a given module or admin scope.
  * *Examples (`DEP` / `IAS`):* `View` (granted by default on assigned modules), `Create`, `Modify`, `Delete`, `Check_L1`, `Check_L2`, `Attest` (for period-end substantiation), `Export`, and `Admin` (strictly bound to `Module: MFE_Admin`).
  * *Internal vs. External Model:* Internal users receive exact workflow actions directly in EEMS; external users receive baseline `View` in EEMS and are elevated to permitted workflow actions inside the MFE by `MFE_ADMIN_EXT`.

---

## 3. Access Request Portal Flow (Page 1 → Page 2 Linking)

The portal enforces the data model by splitting entitlement requests into two dynamically linked steps:

1. **Page 1 — Select Group(s):**  
   The requester selects one or more business-readable **Groups**. Selecting a Group immediately locks `UserType` (preventing mixed `Internal` and `External` requests) and determines which downstream controls are valid.

2. **Page 2 — Select Linked Entities, Actions & Validate SoD:**  
   * **Shared Header:** Common attributes (`UserType`, plus `FunctionalUnit` for internal or `ExternalFirm` for external) are captured once at the top and inherited across the request.
   * **Per-Group Sections:** Each selected Group renders in its own collapsible section with only its linked Entity pickers, deterministic `Application` binding (locked badge or picker with per-application `Module` filtering), and permitted `Action` options.
   * **Inline Static SoD Validation:** Before submission, the portal evaluates `StaticBlock` rules against the effective union of `(Active Entitlements ∪ Pending Requests ∪ Current Draft)` and blocks conflicting combinations inline.