# ExpenseSimplified: v1.0.0 Pre-Release Application Readiness & Edge-Case Report

**Author:** Antigravity Pairing Assistant  
**Date:** November 2026  
**Target Release:** `v1.0.0`  
**Test Suite Status:** 289 / 289 Tests Passing (`BUILD SUCCESS`)  
**Scope:** Full end-to-end audit across Core Engine, Statement Parsers, Deduplication, Review Workflow, Friend & Split Management, Rule Mapping, SQLite Persistence, Email Order Enrichment Plugin, and Distribution Packaging.

---

## Executive Summary

Before releasing `v1.0.0` for everyday personal finance tracking and public distribution, we performed an exhaustive security, architectural, and edge-case audit across all application modules.

The application is in an exceptionally strong state:
- **Zero Test Regressions**: All 289 unit and integration tests across 24 test suites pass cleanly.
- **Robust Core**: Two-tier multiset deduplication, JLine interactive terminal navigation, Flyway-managed SQLite persistence with WAL mode, debt-tracking splits, and multi-profile CSV export are fully operational.
- **Enrichment Integration**: Swiggy Food, Swiggy Instamart, Amazon, and Flipkart receipts are parsed via IMAP and attached directly beneath statement transactions in the interactive CLI.
- **Previous Showstoppers Fully Resolved**: The SQLite `NOT NULL` constraint crash, floating-point split rounding bugs, non-UPI HDFC narration drops, and zero-ref duplicate false matches have all been tested and fixed.

However, **there is 1 CRITICAL SECURITY VULNERABILITY that must be resolved prior to distributing the application binary**, along with a key configuration requirement for standalone JAR execution and a few minor UX edge cases.

---

## 1. Showstoppers & Pre-Release Blockers

### 🚨 1. [CRITICAL] Sensitive Credentials Bundled Inside Packaged JAR Artifact
- **Severity:** Critical (Distribution Blocker)
- **Root Cause:** By default, the Maven Resources plugin copies all files from `src/main/resources/` into `target/classes/`. Even though `email-enrichment.yml`, `mapping-rules.yml`, `instruments.yml`, and `friends.yml` are properly ignored by Git (`.gitignore`), `pom.xml` currently has no resource exclusion rules.
- **Consequence:** Running `mvn package` packages `BOOT-INF/classes/email-enrichment.yml` directly into `target/expense-simplified-1.0-SNAPSHOT.jar`. If this `.jar` is published to GitHub Releases, distributed via Homebrew, or shared with others, **your plaintext Gmail App Passwords and personal configuration will be exposed to anyone who unzips the JAR**.
- **Remediation Required Before Release:** Configure `<resources>` in `pom.xml` to exclude sensitive YAML files from packaging, ensuring only `*.example.yml`, `export-profile.yml`, and base `application.yml` are bundled into the binary.

---

### ⚠️ 2. [HIGH] External Configuration Discovery for Standalone JAR Users
- **Severity:** High (Usability for Distributed Binary)
- **Context:** `application.yml` currently imports configurations via:
  ```yaml
  spring:
    config:
      import:
        - optional:classpath:mapping-rules.yml
        - optional:classpath:instruments.yml
        - optional:classpath:export-profile.yml
        - optional:classpath:friends.yml
        - optional:classpath:email-enrichment.yml
  ```
- **Consequence:** Because imports specify `optional:classpath:`, an end-user running `java -jar expense-simplified-1.0.0.jar` from their terminal cannot place `instruments.yml` or `email-enrichment.yml` in their working directory or a `./config/` directory — Spring Boot will only look inside the packaged JAR.
- **Remediation:** Update `spring.config.import` in `application.yml` to also look for external files:
  ```yaml
  spring:
    config:
      import:
        - optional:classpath:export-profile.yml
        - optional:file:./config/
        - optional:file:./
        - optional:file:${user.home}/.expense-simplified/
  ```
  This allows users to keep their personal rules, accounts, and instruments safely outside the JAR in `~/.expense-simplified/` or `./config/`.

---

## 2. Status of Previous Issues

| Issue from Previous Audit | Previous Risk | v1.0.0 Status | Verification |
| :--- | :--- | :--- | :--- |
| **`transactions.type` NOT NULL DB Constraint** | Crashed SQLite on unreviewed account transactions | ✅ **RESOLVED** | Migrated in `V6__allow_null_transaction_type.sql`. `transactions.type` is nullable; unreviewed imports persist cleanly. |
| **Floating-Point Equality in `SplitService`** | Failed custom/percent splits due to IEEE-754 rounding | ✅ **RESOLVED** | Replaced `Double.equals` with epsilon tolerance (`EPSILON = 0.01`). |
| **HDFC Account Narration Drops (Non-UPI/IMPS)** | ATM, POS, Sweep-In, NEFT narrations were dropped | ✅ **RESOLVED** | Added fallback narration parser that captures POS, ATM, Netbanking, and fees under `DEBIT_CARD` or `OTHER`. |
| **Zero-Ref Deduplication False Matching** | Multiple `00000000` bank refs matched as identical transactions | ✅ **RESOLVED** | `DuplicateKey.from()` treats all-zero bank references (`^0+$`) as blank and falls back to normalized counterparty matching. |
| **Header Casing & Format Fragilities** | Case differences (`Date` vs `date`) broke CSV parsers | ✅ **RESOLVED** | Added `ParseUtil.matchesHeaders()` with lowercase trimming, and multi-pattern date formats. |
| **Review Enrichment Status Check Bypass** | `review` command with no args skipped enrichment prompt | ✅ **RESOLVED** | `StatementCommands.review` derives `effectiveStatementId` from loaded transactions when `--statement` is omitted. |

---

## 3. Comprehensive Component Audit (v1.0.0)

```mermaid
flowchart TD
    subgraph Input["1. Ingestion & Deduplication"]
        P1["HDFC Account CSV"] --> D["Deduplication Engine"]
        P2["HDFC Credit Card CSV"] --> D
        P3["Scapia Credit Card CSV"] --> D
        D -->|Multiset Frequency Match| DB[("SQLite v7 DB")]
        D -->|Cross-Instrument Check| W1["Collision Alert"]
    end

    subgraph Enrichment["2. Email Enrichment Plugin (Async)"]
        IMAP["ImapEmailReader (Gmail SSL 993)"] --> PR["Parsers (Swiggy, Instamart, Amazon, Flipkart)"]
        PR --> M["TransactionReceiptMatcher (10-Paise Tolerance, Date Window)"]
        M --> TI[("transaction_items Table")]
    end

    subgraph Review["3. Interactive Review Loop"]
        DB --> R["StatementCommands.review"]
        TI --> R
        R -->|Prompt [c]| CAT["Categorize & Remarks"]
        R -->|Prompt [s]| SPL["Split (Equal / % / Custom)"]
        R -->|Prompt [r]| RUL["Mapping Rules Table"]
    end

    subgraph Output["4. Export & Settlement"]
        DB --> EXP["CsvExportService"]
        EXP -->|Default Profile| CSV1["Standard Expense CSV"]
        EXP -->|Notion Profile| CSV2["Notion-Formatted CSV"]
        SPL --> SPT["Split Management (split --mark-posted)"]
    end
```

### A. Statement Parsing & Formats
- **HDFC Account**: Supports both `"Value Date"` and `"Value Dat"` column headers. Date pattern handles 2-digit and 4-digit years (`dd/MM/yyyy`, `dd/MM/yy`, `dd-MM-yyyy`, `dd-MM-yy`). Fallback handles sweep-in deposits, ATM withdrawals, and debit card purchases.
- **HDFC Credit Card**: Requires raw `~|~` delimited file. Opening and re-saving as comma-separated CSV in Excel will strip required delimiters. Loop termination uses `break;` when encountering non-transaction summary rows at the end of the statement.
- **Scapia Credit Card**: Column names matched case-insensitively (`date`, `time`, `description`, `amount`). Supports slash and hyphen date delimiters.
- **PDF Formats**: Explicitly rejected with friendly CLI message: `"Invalid file format. PDF is not supported yet"`.

### B. Deduplication & Data Integrity
- **Two-Tier Matching**:
  - *Tier 1 (High Confidence)*: Match on Date + Amount + Direction + Non-zero Bank Reference.
  - *Tier 2 (Fallback)*: Match on Date + Amount + Direction + Normalized Counterparty string.
- **Multiset Frequency Queue**: Uses FIFO queue per `DuplicateKey` to ensure that multiple legitimate identical purchases (e.g., two ₹200 coffees on the same day) are consumed 1-to-1 without dropping valid transactions.
- **Cross-Instrument Protection**: Only triggers an abort when **100% of incoming transactions** match an existing instrument in the same date window, avoiding false alarms on coincidental same-day merchant transactions across cards.

### C. Interactive Review CLI
- **Terminal Control**: JLine `BindingReader` captures raw keystrokes (`c`, `s`, `r`, `n`/`→`, `p`/`←`, `q`) without requiring Enter.
- **Item-Level Enrichment Display**: Enriched items are rendered cleanly below the transaction:
  ```text
  [1/15] 14 Aug (Fri) | UPI | ₹450.00 (Dr) | Swiggy (upi@swiggy) | - | PURCHASE
      - 2x Truffles: All American Burger | ₹420.00
      - Packaging Charges | ₹30.00
  [c] Categorize  [s] Split  [r] Save Rule  [n/→] Next  [p/←] Prev  [q] Quit
  ```
- **Live Persistence Reload**: Transaction state is re-queried from SQLite on each step (`reviewService.getTransaction(id)`), ensuring the CLI view never drifts from persisted state during split or categorization edits.

### D. Expense Splitting & Debt Tracking
- **Participant Management**: Full CLI CRUD support via `friends`, `friend-add`, `friend-update`, `friend-delete`.
- **Validation**: Epsilon tolerance (`0.01`) prevents floating-point rounding lockouts in percentage and custom amount splits. Credit/income transactions cannot be split.
- **Debt Tracking**: Standalone `split` command allows viewing pending vs. posted splits, filtering by statement, and marking debt as posted in Splitwise (`split --mark-posted <split-id>`).

### E. Email Order Enrichment Plugin
- **Connection Security**: Connects over IMAP SSL (`port: 993`, default timeout 15s) with configurable multi-folder fallback (`INBOX`, `[Gmail]/All Mail`).
- **Resilient Parsing**:
  - Swiggy Food & Instamart: HTML table parsing with restaurant name, grocery items, quantities, and prices.
  - Amazon & Flipkart: Order numbers, items, delivery fees, and order totals.
- **Matching Tolerance**: Matches transactions within `±0.10` (10 paise) to accommodate rounding variances in bank SMS/email totals, and a search window of `[-2 days, +1 day]`.
- **Failure Isolation**: If IMAP fails (network offline, bad password, server timeout), the error is logged, marked `FAILED`, and the review CLI prompts the user with options to `Retry` or `Continue without enrichment`. Statement import and core review never crash.

### F. CSV Export & Formatting
- **Profile Architecture**: Supports single-file and multi-file export configurations (`default`, `notion`).
- **Date Boundary Handling**: Start and end dates expand to full day boundaries (`00:00:00` to `23:59:59.999999999`), preventing dropped transactions due to time-of-day offsets.
- **Preflight Exclusions**: Automatically warns the user if unreviewed (`PENDING_REVIEW`) transactions exist and prompts for confirmation before exporting.

---

## 4. Known Limitations & Usability Friction Points in v1.0.0

| Feature | Current Behavior | User Impact | Recommended Post-1.0 Enhancement |
| :--- | :--- | :--- | :--- |
| **No "Unsplit" in Review** | Selecting only "Myself" produces: `⚠ Need to select at least one friend (other than self) to split`. | Cannot remove an accidental split inside the review loop. | Add an option `[u] Unsplit` or allow selecting only Myself to clear splits and reset `my_share = amount`. |
| **Rule Saving Not Retroactive** | Pressing `[r]` saves the rule to SQLite for future imports, but does not categorize the active transaction or other loaded transactions in the current review. | User must still press `[c]` to categorize the current transaction. | Prompt user: `Apply to current transaction and all matching in statement? (Y/n)`. |
| **No Standalone `enrich` Command** | Enrichment only triggers on `parse` or during `review` retry prompt. | If user imports with enrichment disabled and later enables it, they cannot re-run enrichment on that statement. | Add CLI command `statement-enrich -s <statement-id>`. |
| **HDFC CC Delimiter Strictness** | Requires raw `~|~` delimited file. | Opening and saving in Excel corrupts the delimiter format. | Add a pre-check suggesting raw export if delimiter is not found. |
| **In-Memory Enrichment Status Map** | Status (`IN_PROGRESS`, `FAILED`) is tracked in-memory. | If the app is killed while enrichment is running, restarting reports status as `NOT_STARTED`. | Persist enrichment status column in SQLite `statements` table (`enrichment_status`). |

---

## 5. Pre-Release Action Items (Ready for v1.0.0)

To make `v1.0.0` completely safe for shipping and distribution:

1. **[MUST FIX] Configure Maven Resource Exclusions in `pom.xml`**:
   Ensure `src/main/resources/email-enrichment.yml`, `mapping-rules.yml`, `instruments.yml`, and `friends.yml` are excluded from the packaged JAR so secrets are never leaked.
2. **[MUST FIX] Add External File Config Imports**:
   Update `application.yml` so that standalone JAR distributions can read user config from `~/.expense-simplified/` or `./config/`.
3. **[OPTIONAL] Update `README.md`**:
   Document how an end-user runs the pre-built JAR and configures their accounts using the `.example.yml` files.
