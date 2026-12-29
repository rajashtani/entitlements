Incremental UI & Data Group Refinement (Phase 1.1)

In `mfe-admin-ui` (and `api-service` if needed for filtering/seed data), refactor the `MFE_ADMIN_BIZ` Data Groups view and Create/Edit modal so **Products**, **Agencies**, and **Dealers** are managed in **three separate tabs** instead of merging Agencies and Dealers into a single `DualListBuilder`.

### Requirements
1. **Three Separate Tabs (Replace the 2-way `EMEA (Agencies & Dealers)` / `NAM (Products)` toggle):**
   - Replace the current region toggle with 3 distinct tabs:
     - **Products** (`staticDataType = PRODUCT`, Region: `NAM`)
     - **Agencies** (`staticDataType = ISSUING_AGENCY`, Region: `EMEA`)
     - **Dealers** (`staticDataType = DEALER`, Region: `EMEA`)
   - Filter the Data Groups table to show only Data Groups belonging to the active tab, and dynamically update the primary CTA button label (`+ Create Product Data Group`, `+ Create Agency Data Group`, `+ Create Dealer Data Group`).

2. **Separate `DualListBuilder` per Static Data Type:**
   - In the Create/Edit Data Group modal, bind `<DualListBuilder />` strictly to the single active static data type (`GET /api/v1/static-data/PRODUCT`, `/ISSUING_AGENCY`, or `/DEALER`).
   - Never merge `ISSUING_AGENCY` and `DEALER` items into the same `DualListBuilder`.
   - Ensure `<ApprovalDiffModal />` and the `Pending Approvals` tab cleanly display the static data type badge (`PRODUCT`, `ISSUING_AGENCY`, or `DEALER`) for each group.

3. **Backend & Seed Data Alignment (Minimal Changes Only):**
   - If `GET /api/v1/data-groups` does not yet support an optional `?staticDataType=PRODUCT|ISSUING_AGENCY|DEALER` query parameter (or return `staticDataType` on the group DTO), add it while keeping existing parameters backward-compatible.
   - Update local H2 seed data (if any seeded EMEA group currently mixes `ISSUING_AGENCY` and `DEALER` items) so each seeded Data Group belongs cleanly to one type (`PRODUCT`, `ISSUING_AGENCY`, or `DEALER`) and all three tabs have sample records.

4. **Guardrails:**
   - Do **not** break existing Phase 1.1 features: versioned `v1`/`v2` draft edits, `SOD-02` self-approval blocking, `IT_SUPPORT_RO` read-only mode, `MFE_ADMIN_GIDA`, `MFE_ADMIN_EXT`, or existing tests.
   - Keep `org-theme.css` + Tailwind CSS token styling intact.

### Execution Rule
First inspect the affected `mfe-admin-ui` components and `api-service` Data Group DTO/controller/seed files, summarize the exact files you will modify, and **pause for my approval** before making edits.
```[cite: 5, 6]