# Expense Simplified

`expense-simplified` is a local-first Java CLI application for personal expense tracking.
It imports bank and credit card statements, removes duplicate entries, categorizes transactions, splits expenses with friends, enriches receipts from email, and exports CSV files for Notion.

## Features

- **Statement Ingestion**: Imports bank and credit card statements (HDFC bank accounts, HDFC credit cards in CSV and PDF, Scapia credit cards, ICICI credit card PDFs, and Bank of Baroda account PDFs).
- **Deduplication**: Identifies and removes duplicate transactions across overlapping statements.
- **Transaction Review**: Provides an interactive terminal interface (`expsim:>`) to categorize transactions, assign types, and add remarks.
- **Rule-Based Mapping**: Auto-categorizes transactions using configurable rules stored in SQLite (`rules`, `rule-add`, `rule-update`, `rule-delete`).
- **Expense Splitting**: Splits shared expenses with friends using multiple split methods (`EQUAL`, `CUSTOM`, `SHARE`, `PERCENT`).
- **Receipt Enrichment**: Connects via IMAP to read receipts from Amazon, Flipkart, Swiggy, and Instamart. Matches item-level purchases to statement charges.
- **CSV Export**: Exports cleaned and reviewed transactions to timestamped CSV files formatted for Notion databases.

## Prerequisites

- **Java**: Version 17 or higher
- **Maven**: Version 3.8 or higher (system `mvn` command)

## Tech Stack

- **Framework**: Spring Boot 3.3.4, Spring Shell 3.3.4
- **Database**: SQLite with Flyway migrations (`V1`–`V9`)
- **Libraries**: Lombok, Apache Commons CSV, Apache PDFBox, Jsoup, Spring Boot Starter Mail

## Setup

### 1. Configure Application Files

> [!NOTE]
> Friends, instruments, mapping rules, and email accounts for transaction enrichment are stored in SQLite and managed directly in the CLI (`friend-add`, `instrument-add`, `rule-add`, `email-account-add`).
> Database files (`*.db`), log files, and exports stay untracked by git to keep financial data private.

### 2. Configure Logging (Optional)

Console logging is disabled by default to protect the interactive shell prompt.
Logs write to rolling files (`logs/app.log`).

To enable debug logging, set the environment variable:

```bash
export LOGGING_LEVEL_IO_GITHUB_HARSHJOEYIT=DEBUG
```

## Running the Application

### Development Mode

Run the application with the development profile:

```bash
./startup-dev.sh
```

Or run with quiet Maven output to open the shell prompt directly:

```bash
mvn -q spring-boot:run -Dspring-boot.run.jvmArguments="-Dspring.profiles.active=dev"
```

The interactive prompt starts:

```text
expsim:>
```

### Production Mode

Run with the default profile:

```bash
mvn spring-boot:run
```

The default profile stores data in SQLite at `~/.expense-simplified/expense-simplified.db`.
The development profile stores data in `./expense-simplified-dev.db`.
Flyway applies database migrations automatically on startup.

## CLI Commands

The interactive shell provides the following command groups:

### General Commands
- `ping`: Verifies that the interactive CLI is active.
- `help`: Lists all available commands.

### Statement Parsing and Review
- `statements`: Displays imported statement records.
- `import` (alias: `parse`): Parses a statement file (e.g. `import --path <file> --type <type>`).
- `review`: Starts the interactive review session to categorize pending transactions.
- `export`: Exports reviewed transactions to CSV files in timestamped export folders.

### Split Commands
- `split-create`: Creates a new expense split for a transaction.
- `split-post`: Posts split transactions to the ledger.
- `split-view`: Displays split details for a transaction.

### Instrument Commands
- `instruments`: Lists all configured instruments.
- `instrument-add`: Adds a new bank account or credit card instrument.
- `instrument-update`: Updates an instrument's description, masked number, or unused statement type.
- `instrument-delete`: Removes an unused instrument.

### Mapping Rule Commands
- `rules`: Lists all configured mapping rules.
- `rule-add`: Adds a new transaction mapping rule.
- `rule-update`: Updates an existing mapping rule.
- `rule-delete`: Deletes a mapping rule.

### Friend Commands
- `friends`: Lists all configured friends.
- `friend-add`: Adds a new friend.
- `friend-update`: Updates an existing friend.
- `friend-delete`: Removes a friend.

### Email Account Commands
- `email-accounts`: Lists all configured email accounts.
- `email-account-add`: Adds an email account and tests its IMAP connection.
- `email-account-update`: Updates an email account and re-tests its IMAP connection.
- `email-account-delete`: Deletes an email account.
- `email-account-test`: Tests IMAP login for a configured email account.

### Setup Commands
- `setup`: Guided first-time setup to add bank accounts, cards, and optional friends.

### Settings Commands
- `settings`: Displays application settings.
- `setting-set`: Updates an application setting key and value.
- `setting-get`: Retrieves the value of a specific setting.

## Build and Test

Run all unit and integration tests:

```bash
mvn test
```

Compile the project:

```bash
mvn compile
```

Package the executable JAR:

```bash
mvn package
```

## FAQ

### How do I create a Gmail App Password for email enrichment?

Gmail requires an App Password instead of your regular Google account password for IMAP access.

1. Turn on **2-Step Verification** in your Google Account security settings.
2. Open [Google App Passwords](https://myaccount.google.com/apppasswords) (or go to [myaccount.google.com](https://myaccount.google.com/) and search for **App Passwords**).
3. Enter an app name (for example, `expense-simplified`) and click **Create**.
4. Copy the 16-character password and paste it when `email-account-add` prompts for **App Password**.
