# IAS Entitlement & Policy Platform — Phase 1.1 Verification Runbook

## 1. Automated Backend & Frontend Build Verification

Run all JUnit 5 tests (`entitlement-mappings-kotlin` + `api-service` `MockMvc` Phase 1 & Phase 1.1 suites):

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home
./gradlew test --rerun-tasks
```

Verify TypeScript & Vite production bundles for both `mfe-admin-ui` and `web-ui`:

```bash
cd mfe-admin-ui && npm run build
cd ../web-ui && npm run build
```

---

## 2. Starting the Local Stack

### Terminal 1 — Start `api-service` (Port `8080`, H2 + Liquibase `001`–`004`)
```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home
./gradlew :api-service:bootRun
```
* H2 Console (optional): `http://localhost:8080/h2-console` (`JDBC URL`: `jdbc:h2:mem:ias_entitlement`, `User Name`: `sa`, empty password)

### Terminal 2A — Start Unified IAS Portal Shell `web-ui` (Port `5173`, embeds `<MfeAdminRoot />`)
```bash
cd web-ui
npm run dev
```
* Open `http://localhost:5173` and click **Administration -> User & Role Management** in the left navigation bar when using an admin/support persona.

### Terminal 2B (Optional) — Start Standalone `mfe-admin-ui` (Port `5174`)
```bash
cd mfe-admin-ui
npm run dev
```
* Open `http://localhost:5174` to test `<MfeAdminRoot />` standalone with its built-in Dev Persona Switcher.

---

## 3. Persona-by-Persona Verification Checklist

### A. `MFE_ADMIN_BIZ` — Versioned Data Group Lifecycle & `SOD-02`
1. **Inspect Seeded Versioned Draft (`HAS_PENDING_EDIT`):**
   * Switch persona to `mfe_admin_biz` (EMEA Maker) and open **Administration**.
   * Verify `EMEA Standard Corporate Issuer` (`v1`) displays both `ACTIVE` and `HAS_PENDING_EDIT (v2)` badges.
2. **Verify `SOD-02` Self-Approval Block:**
   * Click **Pending Approvals** (or **View Diff**) on `DG_EMEA_STANDARD_ISSUER_V2` (`maker_id = mfe_admin_biz`).
   * Verify the side-by-side comparison (`Active v1` vs. `Proposed v2`) highlights `+ ADDED` (`IAS Luxembourg`, `BNP Paribas`, `UBS`) and `- REMOVED` (`Clearstream`, `Barclays`).
   * Confirm **Approve & Activate** is **disabled** with tooltip: `"SOD-02: You cannot approve your own change."`
3. **Approve as Independent Checker (`v1 -> SUPERSEDED`, `v2 -> ACTIVE`):**
   * Switch persona to `mfe_admin_biz_checker`.
   * Open **Pending Approvals** -> **Inspect Side-by-Side Diff & Review** -> click **Approve & Activate**.
   * Verify `v2` is now `ACTIVE` (`v1` marked `SUPERSEDED`) and `HAS_PENDING_EDIT` clears.
4. **Create, Delete Draft, and Deactivate (`NAM` Products vs. `EMEA` Agencies/Dealers):**
   * Switch persona to `mfe_admin_biz_nam` (or toggle region to `NAM`).
   * Click **+ Create NAM Data Group**, use `<DualListBuilder />` (**Add All**, inline filter, keyboard `Enter`/`Space`), toggle `Allows Direct Issuance`, and submit.
   * Confirm the new `v1` draft shows `PENDING_APPROVAL` and **Delete Draft** succeeds (`DELETE` on an `ACTIVE` group is hidden in UI and returns `409 Conflict` via API).
   * Click **Deactivate** on an `ACTIVE` group and confirm it disappears from active listings.

---

### B. `MFE_ADMIN_GIDA` — Firm Settings, Ceilings, Assignments & Internal Entitlements
1. **Typeahead Search (`>= 3` Chars, 275 ms Debounce, Max 25):**
   * Switch persona to `mfe_admin_gida` (note that all business-processing menus in `web-ui` are hidden per `SOD-03`; only **Administration** is accessible).
   * In **1. Firm Setup & Ceilings**, click the search box and type `Gl` (2 chars) -> verify `"Type at least 3 characters"` appears and no network call fires. Type `Glo` -> select **Global Issuer PLC**.
2. **Firm Maker/Checker Toggle & EEMS-Bounded Ceiling:**
   * Observe `maker_checker_enabled` toggle and `firm_entitlements` checkboxes.
   * Select **Euro Counsel LLP** (`eemsGroup = external_portal_access`) -> verify non-`Export` capabilities show `Blocked by EEMS` and are disabled; select **Global Issuer PLC** (`debt_issuance_ext`), check an additional capability (e.g., `ui:action:issuance:export`), and click **Submit Ceiling for GIDA 4-Eyes Approval**.
3. **User Search & Regional Data Group + Internal Fine-Grained Entitlements:**
   * Open **2. User Entitlements & Data Groups** and search `ops_clerk_nam` (`Internal`, `NAM`).
   * Assign `NAM US Commercial Paper & MTN Desk` via `<DualListBuilder />` (note that internal EMEA users like `ops_clerk` cannot receive EMEA Data Groups).
   * Check `ui:action:issuance:create` and `ui:action:issuance:check_l1` under **Internal User Fine-Grained Entitlements** and submit.
4. **Approve via `mfe_admin_gida_checker`:**
   * Verify `mfe_admin_gida` cannot self-approve in **3. Pending Approvals**.
   * Switch to `mfe_admin_gida_checker`, approve the pending requests, then switch to `ops_clerk_nam` in `web-ui` and verify `ui:action:issuance:create` is now **ALLOWED**!

---

### C. `MFE_ADMIN_EXT` — Firm Scoping, Conditional 4-Eyes, Subsetting & User Disablement
1. **Firm with `maker_checker_enabled = true` (`Global_Issuer_PLC`):**
   * Switch to `mfe_admin_ext`. Confirm only `Global_Issuer_PLC` users and Data Groups appear, and the **Pending Approvals** tab is visible.
   * Click **Manage Access** on `gi_treasury_analyst`:
     * Notice checkboxes are strictly limited to `Global_Issuer_PLC`'s active `firm_entitlements` ceiling. Check `ui:action:issuance:create` and submit -> enters **Pending Approvals**.
     * Under **Data Group Subsetting**, pick `EMEA Standard Corporate Issuer`, move a 2-item subset into **Assigned**, and submit -> enters **Pending Approvals**.
   * Switch to `mfe_admin_ext_checker` and approve both items.
2. **Firm with `maker_checker_enabled = false` (`Apex_Dealer_Bank`):**
   * Switch to `mfe_admin_ext_apex`.
   * Verify the **Pending Approvals** tab is **hidden** and badge displays `Firm 4-Eyes: OFF (Immediate Activation)`.
   * Click **Manage Access** on `apex_syndicate_trader`, assign an entitlement or Data Group subset, and verify it becomes `ACTIVE` immediately.
3. **Proactive External User Disablement & Fail-Closed Lockout:**
   * As `mfe_admin_ext`, click **Disable User** on `gi_treasury_analyst` and confirm in the modal.
   * Verify `gi_treasury_analyst` displays `DISABLED (Locked Out)`.
   * Switch persona in `web-ui` to `gi_treasury_analyst` -> verify **all** sidebar menus and capabilities resolve to **DENIED** with reason `USER_DISABLED_BY_FIRM_ADMIN`.

---

### D. `IT_SUPPORT_RO` — Read-Only Diagnostics (`SOD-10`)
1. Switch persona to `it_support_ro` and open **Administration**.
2. Open **Data Groups**, **Firm Settings & Ceilings**, **User Entitlements Lookup**, and **Pending Queue**.
3. Verify zero `403` errors occur on load, `<DualListBuilder />` renders in `Read-Only` mode, all checkboxes are disabled, and `<ApprovalDiffModal />` hides Approve/Reject buttons (while any direct `POST`/`PUT`/`DELETE` API call returns RFC 9457 `403 ProblemDetail`).
