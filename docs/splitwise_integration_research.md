# Splitwise API Integration Research

## 1. Executive Summary

This document evaluates the feasibility of integrating Splitwise into `expense-simplified`.
The integration is **technically feasible**, but **gated by a Splitwise Pro subscription**.
Splitwise provides an official REST API (v3.0).
However, Splitwise requires an active **Splitwise Pro** account to register an application or generate an API key on `https://secure.splitwise.com/apps`.
If the app owner's Pro subscription lapses, both the owner's apps and their users lose API access until resubscribing.

Because `expense-simplified` is a local-first app with optional plugins:
- **API sync** works for Splitwise Pro users (personal API key) or via a centrally registered OAuth app (if the maintainer holds Pro and runs an OAuth token broker).
- **Free Splitwise users** can export expenses per group or friend as a CSV file from the Splitwise web app without Pro. A local Splitwise CSV statement parser can support free users with zero API keys.

---

## 2. Authentication and Secret Storage

### Splitwise Pro Requirement (Important Constraint)
On `https://secure.splitwise.com/apps`, Splitwise states:
- *"Third-party access to the Splitwise API requires an active Splitwise Pro subscription."*
- *"If your Pro subscription lapses, your apps and their users will lose third-party API access until you resubscribe."*

This affects authentication choices:
1. **Personal API Key (Each user registers an app)**:
   - Requires every user to have an active Splitwise Pro account.
   - Simple to implement (`Authorization: Bearer <API_KEY>`), no backend needed.
2. **Central OAuth 2.0 App (Maintainer registers one app)**:
   - Only the app maintainer needs an active Splitwise Pro subscription.
   - End users click "Allow" in the browser without creating their own Splitwise app or buying Pro.
   - **Limitation for local-first apps**: Standard OAuth 2.0 token exchange requires a `client_secret`, which cannot be safely embedded in an open-source local CLI binary. Avoiding exposure requires a small hosted token-exchange proxy server, which conflicts with a zero-backend local-first architecture, and ties all users to the maintainer's ongoing Pro subscription.
3. **Free-Tier Alternative (Splitwise CSV Export)**:
   - Free Splitwise users can download a `.csv` file per group or friendship from the Splitwise web app (`Export as spreadsheet`).
   - Adding a Splitwise CSV parser to `expense-simplified` supports Goal 1 (pull, review, export) for free users without API keys or Pro.

### Splitwise Authentication Options
The Splitwise API supports two authentication methods:
1. **Personal API Key (Bearer Token)**:
   - Pro users register an app at [Splitwise Apps](https://secure.s plitwise.com/apps) and copy their personal API key.
   - Every HTTP request passes this key in the header:
     ```http
     Authorization: Bearer <API_KEY>
     ```
   - This method requires no OAuth callback server or browser redirect.
   - This method fits local-first CLI applications for Pro users.
2. **OAuth 2.0**:
   - Useful when a maintainer hosts an application or backend token broker.
   - Requires a `client_id`, `client_secret`, and registered `redirect_uri` (such as `http://localhost:<port>/callback`).

### YAML Storage (Phase 1)
You can store the API token in a YAML file.
The pattern matches [email-enrichment.example.yml](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/resources/email-enrichment.example.yml).

Proposed template (`src/main/resources/splitwise.example.yml`):
```yaml
app:
  plugins:
    splitwise:
      enabled: true
      api-key: "YOUR_SPLITWISE_API_KEY"
      sync:
        default-limit: 50
        include-deleted: false
```

Configuration points:
- Add `optional:file:${user.home}/.expense-simplified/splitwise.yml` to `spring.config.import` in [application.yml](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/resources/application.yml).
- Add `optional:file:./splitwise.yml` in [application-dev.yml](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/resources/application-dev.yml).
- Add `splitwise.yml` to `.gitignore` and `pom.xml` excludes.
- Keep `enabled: false` by default so the plugin remains optional.

### Database Migration (Phase 2)
Later, the application can move this token to SQLite.
The application can encrypt the token with a user master key or system keychain before writing to the database.

---

## 3. Evaluation of `splitwise-java` vs Direct HTTP Client

The user referenced [sritejakv/splitwise-java](https://github.com/sritejakv/splitwise-java).

### Limitations of `splitwise-java`:
1. **Outdated**: The repository released version 1.0 in July 2019 and is unmaintained.
2. **Legacy OAuth 1.0**: It uses ScribeJava and OAuth 1.0 three-legged authentication. It does not use simple Bearer API tokens.
3. **Dependency Conflicts**: It brings older transitive libraries (old JSON parsers) that can conflict with Spring Boot 3.3.4 and Java 17.

### Recommendation:
Do not use `splitwise-java`.
Use Spring Boot's built-in `RestClient` (or `RestTemplate`).
`RestClient` provides:
- Native Java 17 records for JSON mapping.
- Clean Bearer token headers.
- Zero extra dependencies.
- Full control over timeouts, error logging, and retry logic.

---

## 4. API Endpoints for Target Capabilities

Base URL: `https://secure.splitwise.com/api/v3.0`

### A. Pulling Transactions (Goal 1)
1. **Verify Token**:
   - `GET /get_current_user`
   - Returns the current user ID, name, and email.
   - Validates that the API key works.
2. **Fetch Expenses**:
   - `GET /get_expenses`
   - Parameters:
     - `dated_after` (ISO 8601 string)
     - `dated_before` (ISO 8601 string)
     - `limit` (integer, e.g., 50)
     - `offset` (integer for pagination)
   - Returns a list of expense objects:
     - Total cost (`cost`)
     - Currency code (`currency_code`)
     - Date (`date`)
     - Description (`description`)
     - Category (`category`)
     - Participant shares (`users`: `user_id`, `paid_share`, `owed_share`, `net_balance`)
     - Repayments (`repayments`: tells if the expense is a debt settlement)

### B. Expense Management (Goal 2)
1. **Create Expense**:
   - `POST /create_expense`
   - Parameters: `cost`, `description`, `details`, `date`, `group_id`, `users__0__user_id`, `users__0__paid_share`, `users__0__owed_share`.
2. **Update Expense**:
   - `POST /update_expense/{id}`
   - Updates fields of an existing expense.
3. **Delete Expense**:
   - `POST /delete_expense/{id}`
   - Deletes an expense by ID.
4. **Fetch Groups and Friends**:
   - `GET /get_groups`
   - `GET /get_friends`
   - Syncs friends and group IDs with local [Friend.java](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/java/io/github/harshjoeyit/split/model/Friend.java).

---

## 5. Mapping Splitwise Expenses to `NormalizedTransaction`

A Splitwise expense maps directly to [NormalizedTransaction.java](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/java/io/github/harshjoeyit/core/model/NormalizedTransaction.java):

| Splitwise Field | NormalizedTransaction Field | Note |
| :--- | :--- | :--- |
| `date` | `datetime` | Converted to `LocalDateTime`. |
| `description` | `userComment` / `counterparty` | Title of the expense. |
| User's `paid_share` | `amount` | Cash paid by the user. If user paid 0, use user's `owed_share`. |
| User's `owed_share` | `myShare` | The user's net personal expense share. |
| User role in expense | `direction` | `DEBIT` for purchases/debts. `CREDIT` for debt settlements received. |
| `id` | `bankReference` | Format: `splitwise:<id>`. Prevents duplicate imports. |
| Entire JSON | `rawTxn` | Stores full payload for audit and lineage. |
| Category name | `category` | Mapped to [TxnCategory](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/java/io/github/harshjoeyit/core/model/TxnCategory.java). |
| Virtual Batch ID | `statementId` | Grouped under a synthetic `Statement` of type `SPLITWISE`. |
| Review state | `reviewStatus` | Starts as `UNREVIEWED`. |

### Deduplication:
Splitwise provides an immutable numerical `id` for each expense.
Saving `bankReference = "splitwise:" + expense.id()` ensures that subsequent syncs skip already imported expenses.

### Review and Export Compatibility:
1. **Interactive Review**:
   - Because the imported items are saved as `NormalizedTransaction` records with `reviewStatus = UNREVIEWED`, the user can run the standard `review` command.
2. **CSV Export**:
   - [CsvExportService.java](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/java/io/github/harshjoeyit/export/service/CsvExportService.java) already exports transactions by `statementId` or by date range.
   - Splitwise transactions export to CSV immediately without changes to export logic.

---

## 6. Phased Implementation Roadmap

### Phase 1: Configuration & Read Integration
1. Add `splitwise.example.yml` and wire `SplitwiseConfig` record.
2. Implement `SplitwiseClient` using Spring `RestClient`.
3. Add a CLI command `splitwise-check` to test authentication via `/get_current_user`.
4. Add `splitwise-sync` command:
   - Fetches recent expenses via `/get_expenses`.
   - Creates a synthetic `Statement` (`type = SPLITWISE`).
   - Normalizes expenses to `NormalizedTransaction`.
   - Skips existing transactions by `bankReference`.
5. User reviews transactions via `review` and exports via `export`.

### Phase 2: Split Creation & Direct Posting
1. Wire `splitwise_id` on [Friend.java](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/java/io/github/harshjoeyit/split/model/Friend.java).
2. Add `splitwise-post` option to [SplitCommands.java](file:///Users/harshitgangwar/Documents/MyProjects/expense-simplified/src/main/java/io/github/harshjoeyit/cli/command/SplitCommands.java) to push local splits to Splitwise groups or friends via `/create_expense`.
3. Support update and delete operations (`/update_expense/{id}`, `/delete_expense/{id}`).

### Phase 3: Token Storage in Database
1. Create a database migration for plugin settings.
2. Encrypt token at rest in SQLite.
3. Remove dependency on plaintext YAML token.

---

## 7. Chosen Direction for Goal 1: Splitwise IMAP Email Sync

**Decision (2026-12-01):** Start Goal 1 using **IMAP Email Sync** instead of the paid Splitwise Pro API or manual per-group CSV exports.

### Why IMAP Email Sync
- Free Splitwise users cannot access the developer API without Splitwise Pro.
- Free CSV export only works one group or friend at a time.
- The app already has an IMAP reader in `enrichment/`.
- Expenses the user pays by bank, UPI, or card already appear in bank/card statements.
- Splitwise emails capture shared expenses added, updated, or deleted by friends.

### Onboarding & Release Note (Required)
- **User notification on enable:** When a user enables the Splitwise IMAP sync feature, the app must clearly instruct them to turn on email notifications in their Splitwise app or web account settings (`Your account -> Notifications` on web, or `Account -> Notification/Email settings` in mobile app).
- Without email notifications enabled, Splitwise will not send the emails needed for IMAP sync.

### Next Step
- Gather real Splitwise notification emails ("added an expense", "updated an expense", "deleted an expense", settlements) over 1–2 weeks to inspect exact HTML/text structure before building the Jsoup parser.
