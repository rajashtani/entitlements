Our implementation of Data Group looks good so far. However, in two legacy applications, NIPA (App #1, NAM) and EIPA (App #2, EMEA + APAC), Data Group concept is not consistent. We need to adjust our implementation so that it is not very diffent in this phase. 
---
## Current state in the leacy apps
**Products:** EIPA covers 4 to 5 products, so internal users see all products. NIPA has less than 20 product groups, and internal users see only assigned groups. IAS will eventually expand product coverage globally.
**Issuer Agencies & Dealers:** NIPA is US-centric with a limited entity list and has no Issuer Agency/Dealer concept. EIPA covers many countries and relies heavily on Issuers and Dealers.
## Proposed Design (IAS)
**Region Evaluation (Service Layer):** Region (NAM, LATAM, EMEA, APAC) will be derived in the service layer from the firm's legal entity (which is where training/onboarding occurs, even when a firm shares a single parent location).
**Initial Scope:** Treat NAM as US-aligned for now (hide Dealer & Agency assignment). Hide Product assignment for non-NAM regions.
**Extensible Feature Flags:** Regional visibility rules can be flag-based rather than hardcoded, with separate flags for Internal and External users.
**Data Group Scope & Lock:** During creation (template or firm-specific), a flag-driven toggle should set the scope (Product only, Agency + Dealer only, or All). Scope can be edited while In Progress, but becomes immutable once Confirmed by Checker.
## Assumptions
After initial setup, new product onboarding is rare (at most once per year).
Primary users are Investors and Issuers; Dealers rarely access the system.