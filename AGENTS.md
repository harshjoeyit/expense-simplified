# AGENTS.md

## Project Overview

`expense-simplified` is a local-first Java CLI application for personal expense tracking. It parses bank and credit-card statements, removes duplicate entries, categorizes transactions, splits expenses with friends, enriches receipts from IMAP email, and exports CSV files.

### Tech Stack

- **Language**: Java 17
- **Frameworks**: Spring Boot 3.3.4, Spring Shell 3.3.4 (interactive prompt: `expsim:>`)
- **Database**: SQLite (`sqlite-jdbc` 3.45.3.0) with Flyway migrations (`src/main/resources/db/migration/`, `V1`–`V9`)
- **Build tool**: System Maven (`mvn`). This repository has no `mvnw` wrapper.
- **Libraries**: Lombok, Apache Commons CSV, Jsoup, Spring Boot Starter Mail

### Architecture

Application code lives under `src/main/java/io/github/harshjoeyit/`:

- `cli/` — Spring Shell commands (`command/`), interactive prompt helpers (`helper/`), and prompt provider (`prompt/`).
- `config/` — SQLite and HikariCP setup (`DatabaseConfig`), plus instrument configuration (`InstrumentConfig`).
- `core/` — Canonical models (`model/`), statement and narration parsers (`parse/`), deduplication (`dedup/`), rule mapping (`mapping/`), core repositories (`repository/`), and domain exceptions (`exception/`).
- `service/`, `model/` — Statement import, review orchestration, and instrument services.
- `enrichment/` — IMAP email reader, Jsoup receipt parsers (Amazon, Flipkart, Swiggy, Instamart), item matching, and `TransactionItemRepository`.
- `split/` — Expense split strategies (`EQUAL`, `CUSTOM`, `SHARE`, `PERCENT`), friend management, and repositories.
- `export/` — CSV export service and preflight checks.
- `settings/` — Application settings service and repository.

**Dual persistence pattern**: Every repository provides two implementations:
- `Jdbc*`: Uses Spring `JdbcClient` against SQLite when `app.persistence=sqlite` (the default).
- `InMemory*`: Stores data in memory when `app.persistence=in-memory` for fast unit tests.

## Build, Test, and Run Commands

Run all commands from the repository root with system `mvn`:

- **Compile**: `mvn compile`
- **Run all tests**: `mvn test`
- **Package JAR**: `mvn package`
- **Run in dev mode**: `./startup-dev.sh`
- **Run in dev mode (quiet Maven output)**: `mvn -q spring-boot:run -Dspring-boot.run.jvmArguments="-Dspring.profiles.active=dev"`

Flyway applies SQLite migrations automatically at application startup.

## Code Style and Conventions

- **Dependency injection**: Use constructor injection.
- **Models and DTOs**: Use Lombok `@Data` and `@Builder(toBuilder = true)` for mutable entities. Use Java `record` types for DTOs, configs, and result objects.
- **Logging**: Use SLF4J with `@Slf4j`. Console logging is off (`logging.threshold.console: OFF`) so logs do not corrupt the JLine shell prompt. Logs write to rolling files. Set `LOGGING_LEVEL_IO_GITHUB_HARSHJOEYIT=DEBUG` when debugging.
- **Transaction invariants**: Keep `NormalizedTransaction.amount >= 0`. Represent cash flow direction exclusively with `TxnDirection`. Default `myShare` to `amount`. Leave `category` null at parse time until `TransactionMapper` or manual `review` sets it. Leave `type` null unless the statement implies it (credit-card parsers set `type`).
- **YAML rule keys**: Wrap keys containing `@` or spaces in brackets (for example, `"[test@sbi]"`) so Spring Boot binds them cleanly.
- **Database tests**: Annotate `@SpringBootTest` repository tests with `spring.shell.interactive.enabled=false`, point `spring.datasource.url` to a SQLite file under `target/`, and set `@TestExecutionListeners(listeners = {DependencyInjectionTestExecutionListener.class})`.
- **Unit tests**: Prefer `InMemory*` repositories with JUnit 5, AssertJ, and Mockito (`mock-maker-subclass` is configured in `src/test/resources/mockito-extensions/`).

## Safety and Data Hygiene

- **Keep private data untracked**: Leave personal configs (`instruments.yml`, `friends.yml`, `mapping-rules.yml`, `email-enrichment.yml`), databases (`*.db*`), logs (`*.log*`), exports (`/export/`, `/exports/`), and `docs/private/` out of version control. `pom.xml` excludes the four private YAML files from packaged resources, and `.gitignore` ignores them. Use the `*.example.yml` templates in `src/main/resources/` as references.
- **Protect local databases**: Whenever asked to delete, clear, or modify "the database", always target only the `dev` profile database (`./expense-simplified-dev.db`, plus `-wal`/`-shm`) or a `target/*.db` test database — NEVER touch the production database (`~/.expense-simplified/expense-simplified.db`).
- **SQLite concurrency**: Keep `hikari.maximum-pool-size: 1` with `journal_mode=WAL&foreign_keys=ON&busy_timeout=5000`.

## Skills and Workflows

Project skills live in `.agents/skills/` and load on demand. Open a skill's `SKILL.md` only when your task matches its trigger:

- **Feature or bugfix (test-first)**: Read [tdd](.agents/skills/tdd/SKILL.md) before writing code.
- **Module boundaries or interface design**: Read [codebase-design](.agents/skills/codebase-design/SKILL.md) to shape seams and modules.
- **Hard bugs or test failures**: Read [diagnosing-bugs](.agents/skills/diagnosing-bugs/SKILL.md) to build a red reproduction loop first.
- **Branch or diff review**: Read [code-review](.agents/skills/code-review/SKILL.md) for Standards and Spec checks.
- **Domain terms or ADRs**: Read [domain-modeling](.agents/skills/domain-modeling/SKILL.md) before defining new domain terminology or `docs/adr/` records.
- **Specs, tickets, retros, or repo setup**: Read [ask-matt](.agents/skills/ask-matt/SKILL.md) to select the right workflow skill, or [setup-matt-pocock-skills](.agents/skills/setup-matt-pocock-skills/SKILL.md) to initialize `docs/agents/`.
