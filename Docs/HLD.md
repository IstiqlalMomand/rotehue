# RotaHue — High-Level & Detailed Design

> **Purpose of this document.** This is the bridge between the *Project Blueprint* (what RotaHue must do) and the codebase (how it will be built). It is written to be read in order before you write a line of code, and then kept open beside you while you implement. Every significant decision is stated as **Decision → Rationale → Alternatives considered → Trade-offs**, so that six months from now you can see not just *what* was chosen but *why*, and change it deliberately if the forces change.
>
> **How to read it.**
> - **Part 1** is the High-Level Design (HLD): the shape of the system, the stack, and how it is split into modules.
> - **Part 2** is the domain & data model — the single most important part, because RotaHue's whole correctness story lives in its data.
> - **Part 3** is the detailed backend design, module by module, culminating in a deep dive on the scheduling engine.
> - **Part 4** is the frontend design.
> - **Part 5** walks the two hardest end-to-end flows as sequence diagrams.
> - **Part 6** maps every non-functional requirement to the decision that satisfies it.
> - **Part 7** is a concrete, dependency-ordered build plan so you can start tomorrow.
> - The **Appendix** is a one-screen decision log.
>
> Diagrams are written in **Mermaid**, which renders natively on GitHub/GitLab and in most Markdown viewers.

---

## A note on terminology used throughout

The blueprint's colour legend is the system's vocabulary, so the design uses it literally:

| Colour | Meaning | Stored as | Is it "available"? |
|---|---|---|---|
| 🟩 **Green** | Assigned to a shift | a `Shift` row with an assignee | n/a — already working |
| 🟥 **Red** | Approved unavailable (hard block) | an approved `AvailabilitySubmission` day | no |
| 🟦 **Blue** | Approved annual holiday (global block) | an approved `HolidayRequest` day | no |
| 🟪 **Purple** | Sick | a `SickLeave` day | no |
| 🟨 **Yellow** | Not scheduled / neutral | **nothing** — it is the *absence* of the other four | **potentially** — the coverage pool |

Keep that last row in mind; it drives a surprising amount of the design (see §2.1).

---

# Part 1 — High-Level Design

## 1.1 Architectural goals (the forces that shape everything)

Before choosing an architecture, it pays to extract the *forces* the blueprint actually imposes, because the right architecture is simply the cheapest one that holds all of them at once.

1. **Correctness over cleverness.** The blueprint's reliability requirements are unusually strict for a CRUD app: "an employee cannot be both 🟩 assigned and 🟥 unavailable on the same day", "approved holidays/unavailability are enforced as hard constraints", "no lost updates". Scheduling disputes are explicitly a concern. This means the system must make illegal states *unrepresentable* or *rejected*, not merely discouraged.
2. **A replaceable brain.** "*The scheduler should be replaceable/upgradable without rewriting the whole app.*" The auto-scheduler is the one component most likely to be rewritten (greedy today, constraint-solver tomorrow). It must sit behind a hard boundary.
3. **Read-heavy, bursty-write.** The weekly grid is read constantly and must load in ~2s; the heavy write events (generate a month, approve a batch) are infrequent and may take up to 10–30s. The design should optimise the common read path and tolerate occasional slow writes.
4. **Small blast radius.** A typical store is 10–50 employees. This is *not* a high-scale system. Every architectural choice should be weighed against "am I paying distributed-systems tax for a single-store problem?"
5. **Auditability and configurability as first-class features**, not afterthoughts — both are called out in the NFRs (auditing for disputes; configurable business rules for fairness/eligibility).

Those five forces, especially #2 and #4, point firmly at one answer.

## 1.2 Decision: a **Modular Monolith** with a hexagonal core

**Decision.** Build RotaHue as a single deployable application (one backend process + one frontend bundle + one database), but structure the backend internally as a set of **strictly separated modules** (bounded contexts), with the domain logic isolated from infrastructure using a **ports-and-adapters (hexagonal)** layout. The scheduling engine in particular is hidden behind a `SchedulingEnginePort` interface.

**Rationale.**
- Force #4 (small scale) kills microservices outright — there is no scaling, team-autonomy, or independent-deploy pressure that would justify the operational and consistency cost of splitting into services. A 10–50-person store does not need a distributed system, and distributing it would actively *fight* the "no lost updates / no conflicting states" requirement, because cross-service transactions are hard.
- Force #2 (replaceable brain) is satisfied *without* services: hexagonal architecture gives you a swap point at the interface boundary. You can replace the greedy scheduler with an OR-Tools solver, or even extract it into its own service *later*, by re-implementing one port — the rest of the app never knows.
- Force #1 (correctness) is best served by a **single ACID database** the whole app shares within one transaction boundary. That is the simplest possible way to guarantee "no lost updates" and atomic multi-step operations (e.g. *report sick → vacate shifts → create open shifts → queue notifications* must all commit or none of it).
- Modules (not a big ball of mud) keep the codebase maintainable and make the bounded contexts from the blueprint explicit, satisfying the maintainability/extensibility NFR.

**Alternatives considered.**
- *Microservices* (e.g. separate Scheduling, Notification, Identity services). Rejected: enormous accidental complexity (network, partial failure, eventual consistency, deployment orchestration) for zero benefit at this scale, and it directly endangers the strong-consistency requirements.
- *Unstructured monolith.* Rejected: would meet the functional needs but violate "replaceable scheduler" and "modular business rules", and would rot quickly.
- *Serverless functions.* Rejected: the 10–30s scheduling job and the need for a persistent transactional core fit a long-lived process far better; cold starts and per-function state-passing would add friction with no payoff here.

**Trade-offs (accepted).** A monolith scales vertically and deploys as one unit; a single team must coordinate releases. At this scale those are non-issues. If RotaHue ever becomes multi-tenant SaaS at thousands of stores, the hexagonal boundaries are exactly the seams along which you would later split — so today's choice does not paint us into a corner.

## 1.3 System context

```mermaid
flowchart TB
    EMP["👤 Employee<br/>(submits availability, requests holiday,<br/>reports sick, volunteers)"]
    MGR["👤 Manager<br/>(approves, sets targets,<br/>generates & publishes schedules)"]

    subgraph RH["RotaHue System"]
        direction TB
        SPA["Browser<br/>(server-rendered HTML + HTMX)"]
        API["Application Backend<br/>(Spring Boot modular monolith,<br/>Spring MVC + Thymeleaf, hexagonal)"]
        DB[("PostgreSQL<br/>system of record")]
        WORKER["Background Worker<br/>(@Scheduled: notifications, async scheduling)"]
        SPA -->|"HTTPS (HTML fragments via HTMX)"| API
        API --> DB
        WORKER --> DB
        API -. "outbox rows" .-> WORKER
    end

    EMAIL["✉️ Email provider<br/>(SMTP / transactional API)"]

    EMP --> SPA
    MGR --> SPA
    WORKER -->|"send coverage emails"| EMAIL
```

**Why a background worker exists at all (Decision + Rationale).** Two operations must not block the user's request/response cycle: (a) **sending notifications**, which can be slow and must survive provider outages without losing the open shift (UC9 minimal guarantee), and (b) optionally **draft generation**, which the NFRs allow up to 30s. Both are pushed onto a durable job queue and executed by a worker. This is still the *same codebase and same database* (it is the monolith running in "worker mode"), so we keep operational simplicity while getting reliability and a responsive UI. The mechanism is the **transactional outbox** (see §3.6).

## 1.4 Technology stack (each choice justified)

The architecture above is stack-agnostic; the concrete picks below are recommendations with reasons. Where a pick is interchangeable, that is stated.

### 1.4.1 Database — **PostgreSQL**
**Decision.** PostgreSQL is the system of record.
**Rationale.** This domain is *relational and consistency-critical*, which is exactly relational-database territory. Three Postgres features map almost one-to-one onto the blueprint's hardest requirements:
- **ACID transactions** → the atomic multi-step workflows and "no lost updates".
- **`daterange` type + `EXCLUDE USING gist` exclusion constraints** → can enforce "no overlapping holiday for the same employee" *at the database level* (see §2.4) — the database itself refuses to store a conflicting state.
- **Row-level locking (`SELECT … FOR UPDATE`)** → cleanly resolves the volunteer race condition (two managers, or stale eligibility) in UC10/UC11.
**Alternatives.** A document store (MongoDB) — rejected: weak multi-document transactional guarantees and no native range/exclusion constraints make the integrity requirements harder, not easier. MySQL — viable, but lacks `daterange`/exclusion constraints, so you would re-implement that integrity in application code.
**Trade-off.** Relational schema migrations require discipline; accepted, and a normal cost.

### 1.4.2 Backend language/framework — **Java + Spring Boot**
**Decision.** Build the backend with **Java (17+) and Spring Boot 3**, using **Spring Data JPA** over PostgreSQL, **Flyway** (or Liquibase) for migrations, **Spring Security** for auth, and **Spring Modulith** to enforce the module boundaries.

**Rationale.** This is the strongest fit for RotaHue's requirements *and* an excellent stack to learn on, because the design's hardest demands line up almost one-to-one with first-class Spring features rather than hand-rolled machinery:
- *"No lost updates"* → JPA's `@Version` gives optimistic locking as a single annotation on an entity (§2.4.4); `@Transactional` makes the multi-step atomic commands (sick → vacate → open-shift → outbox) trivially correct.
- *"Modular business rules" / replaceable scheduler* → Spring's dependency injection makes ports-and-adapters idiomatic (a port is a Java `interface`; adapters are `@Component`s wired in), and **Spring Modulith can verify at build time** that one module never reaches into another's internals — turning the §1.5 boundaries from a convention into an enforced rule.
- *Security NFR* → Spring Security provides the role + ownership guard (method-level `@PreAuthorize`) and password hashing out of the box (§3.9).
- *Strong-consistency core* → Hibernate + PostgreSQL is one of the most battle-tested ORM/DB pairings in existence, with mature support for the transactions and locking the reliability NFRs require.
- Java's static typing keeps the domain logic safe within the backend, and the ecosystem (Flyway, Bean Validation, Spring Events, `@Scheduled` workers) covers every cross-cutting concern in Part 1.6 without extra libraries.

**Alternatives considered.** *TypeScript + NestJS* — would let the frontend and backend share one set of types; rejected here because it does not match the goal of learning Java/Spring, and the type-sharing benefit can be largely recovered another way (see the trade-off). *Python + FastAPI* — attractive only if you wanted the whole backend in the same language as an OR-Tools scheduler; not needed, since OR-Tools also ships Java bindings (§3.5.4).

**Trade-off (and its fix).** Unlike a TypeScript backend, Java cannot *share* its DTO/enum types with a JavaScript/TypeScript frontend automatically, so the two could drift on, say, the spelling of a status. The fix is to make the backend the single source of truth and **generate the frontend types from the API**: expose an OpenAPI document with **springdoc-openapi**, then run a generator (e.g. `openapi-typescript`) so the frontend's status enum and DTOs are produced *from* your Java code. That recovers most of the safety a shared-language stack would have given, at the cost of one codegen step in the build. *(If you instead render the UI server-side with Thymeleaf — see Part 4 — this trade-off disappears entirely, because there is no separate frontend type system.)*

### 1.4.3 Frontend — **Thymeleaf + HTMX** (server-side rendering)
**Decision.** Render the UI on the server with **Thymeleaf** templates; drive interactivity with **HTMX**, which swaps server-rendered HTML *fragments* in response to actions (e.g. repaint the affected grid cells after an approval) without writing a JavaScript application; use a small amount of **Alpine.js** for the few genuinely client-side widgets (drag-to-select date ranges in the availability and holiday pickers).

**Rationale.** This keeps you almost entirely in the Java / Spring MVC / Thymeleaf world you are here to learn — no second build pipeline, no npm ecosystem to learn in parallel, and no separate frontend type system, so the §1.4.2 type-drift cost disappears entirely. It also fits RotaHue's interaction profile precisely: nearly all of the app's behaviour is *"do an action, then re-render some cells"* — approve a request and repaint that row, publish and flip the grid to its published styling, fill an open shift and turn the cell green — which is exactly the pattern HTMX is built for. Along the way you learn genuinely useful Spring fundamentals (MVC view rendering, form handling, CSRF, Spring Security's Thymeleaf integration) that an SPA would hide from you.

**Alternatives considered.** *React SPA* (plain JS, or TypeScript with OpenAPI-generated types) — the more transferable frontend skill and the cleaner API/UI separation, but rejected for this project because it means learning Spring *and* a JavaScript frontend at once, against a stated goal of focusing on Spring.

**Trade-off (and why it's low-risk).** HTMX/Thymeleaf is a less résumé-flashy skill than React, and a genuinely rich, highly dynamic UI would be awkward this way — but RotaHue is not that kind of app. Critically, this choice does **not** lock React out later: because the domain and application layers are UI-agnostic (§3.1), adding a React frontend in future is just adding a parallel set of JSON `@RestController`s over the *same* `@Service`s — nothing in Parts 1–3 or 5–7 changes. So this is the "learn Spring deeply now" path, with React available as a clean follow-up exercise.

### 1.4.4 Async jobs — a durable outbox drained by a Spring worker
**Decision.** Persist notification *intent* in an outbox table and process it asynchronously with a **`@Scheduled` poller** (or **Spring Integration** / **JobRunr** if you want richer tooling), with retry + backoff + dead-lettering.
**Rationale.** "If notification fails, the open shift still exists" and "retry based on policy" (UC9) require *durable, retryable* work, not fire-and-forget. Because the outbox row is written in the same transaction as the open shift (§3.6), the state is safe regardless of delivery; a background `@Scheduled` method then drains pending rows and sends. This needs **no extra infrastructure** — the queue *is* a PostgreSQL table — which keeps the stack to "Spring + Postgres."
**Alternatives.** **JobRunr** (a Java background-job library backed by your existing database) gives a dashboard, scheduling, and retries with minimal setup, and is a good next step if the simple poller feels limiting. **Quartz** is the classic Java scheduler. A dedicated broker (RabbitMQ/Kafka) is unnecessary at single-store scale.
**Trade-off.** A polling worker has a small latency floor (the poll interval) and runs in the same app; both are immaterial for coverage emails and avoid operating a separate broker.

### 1.4.5 Summary table

| Layer | Choice | One-line reason |
|---|---|---|
| DB | PostgreSQL | ACID + `daterange`/exclusion constraints = integrity for free |
| Backend | **Java + Spring Boot 3** (Spring Data JPA, Spring Security, Spring Modulith, Flyway) | `@Version`/`@Transactional` = the reliability NFRs as annotations; Modulith enforces module boundaries |
| Frontend | **Thymeleaf + HTMX** (Alpine.js for date-range pickers) | server-rendered HTML; interactivity via fragment swaps; stays in the Spring world; no JS app/build |
| Jobs | Outbox table + `@Scheduled` worker (or JobRunr) | durable, retryable notifications, no extra infra |
| Transport | HTTPS + JSON REST | simple, cache-friendly reads, maps cleanly to use cases |

## 1.5 Module decomposition (the bounded contexts)

The backend is divided into the modules below. Each owns its tables, exposes a small service API to the others, and never reaches into another module's tables directly. This is the concrete expression of the "modular business rules" NFR.

```mermaid
flowchart TB
    subgraph APP["RotaHue Backend (modular monolith)"]
        direction TB
        IAM["**Identity & Access**<br/>users, roles, auth, RBAC guard"]
        ORG["**Store & Staffing**<br/>stores, employees, contract hours,<br/>daily staffing targets, scheduler config"]
        AVAIL["**Availability**<br/>monthly unavailability drafts,<br/>approval → 🟥 hard blocks"]
        HOL["**Holiday**<br/>annual requests, limits (33d / 14d),<br/>approval → 🟦 global blocks"]
        SCHED["**Scheduling**<br/>schedules, shifts, draft generation,<br/>finalize times, publish<br/>⤷ SchedulingEnginePort"]
        SICK["**Sick & Coverage**<br/>sick leave → 🟪, open shifts,<br/>eligibility, volunteers, approval"]
        NOTIF["**Notifications**<br/>targeted + deduped delivery,<br/>outbox + worker"]
        AUDIT["**Audit**<br/>append-only log of key actions"]
        READ["**Schedule Read Model**<br/>effective day-status projection<br/>(powers grid + eligibility)"]
    end

    AVAIL --> READ
    HOL --> READ
    SICK --> READ
    SCHED --> READ
    SCHED -->|reads constraints| READ
    SICK -->|computes eligibility| READ
    SICK --> NOTIF
    SCHED --> NOTIF
    AVAIL -. logs .-> AUDIT
    HOL -. logs .-> AUDIT
    SCHED -. logs .-> AUDIT
    SICK -. logs .-> AUDIT
    ORG --> SCHED
    IAM -.guards.-> AVAIL & HOL & SCHED & SICK & ORG
```

**Why these particular seams (Rationale).** The modules mirror the blueprint's own structure — its requirement groups A–F map almost one-to-one onto these modules — which is the strongest evidence that they are the *natural* bounded contexts and not an arbitrary cut. Two of them deserve special note:

- **The Schedule Read Model is its own module on purpose.** Both "render the weekly grid fast" and "compute who is eligible for an open shift" need the same thing: the *effective colour* of every (employee, day) pair, derived from four different source modules. Rather than have each consumer re-join four tables (slow, and easy to get the precedence wrong in five places), we compute it once in a dedicated read model. This is a light **CQRS** split — writes go to the normalized source tables; reads come from the projection. It directly serves the ~2s grid NFR and centralises the tricky "neutral state" logic (§2.1). This is the single most leveraged structural decision in the design.
- **Notifications is isolated** so that the *targeting/dedup policy* (a configurable business rule) and the *delivery mechanism* (email/in-app, retries) live in one place, satisfying both the notification-quality NFR and "configurable rules".

**Alternatives considered.** Merging Sick & Coverage into Scheduling (they both touch shifts) — rejected because the coverage workflow (eligibility, volunteering, approval) is a distinct sub-domain with its own lifecycle and its own dependency on Notifications; keeping it separate keeps Scheduling focused on *generation/finalisation*. Merging Availability and Holiday (both are "blocks") — rejected because their rules differ sharply (monthly vs annual scope, the 33/14-day limits, global vs per-month blocking), and conflating them would muddy both.

## 1.6 Cross-cutting concerns (resolved once, used everywhere)

| Concern | Where it lives | Mechanism (detail in Part 3) |
|---|---|---|
| **AuthN** | IAM module + HTTP middleware | session cookie or JWT; password hashing with Argon2/bcrypt |
| **AuthZ (RBAC + ownership)** | a guard/policy layer applied at the API edge | role check (`MANAGER`/`EMPLOYEE`) + resource-ownership check |
| **Auditing** | Audit module, invoked from each command | append-only `audit_log`, written *in the same transaction* as the action |
| **Validation** | per-module domain services | DTO validation at the edge + invariant checks in the domain |
| **Configuration** | Store & Staffing module | typed config objects (eligibility filter, fairness tolerance, nominal shift length) loaded per store |
| **Error handling** | global exception filter | uniform error shape; distinguishes *validation*, *conflict*, *not-found*, *forbidden* |
| **Time/timezone** | a single time utility | store has one timezone; all dates stored in DB as `date`/`timestamptz`, never naïvely |

## 1.7 Deployment view

```mermaid
flowchart LR
    user(["Browser"]) -->|HTTPS| lb["Reverse proxy / TLS<br/>(e.g. nginx, managed LB)"]
    lb --> api["App container<br/>(web mode: Spring MVC + Thymeleaf,<br/>serves HTML + static assets)"]
    lb -. same image .- wk["App container<br/>(worker mode: @Scheduled)"]
    api --> pg[("PostgreSQL")]
    wk --> pg
    api -. writes .-> q[("Outbox table<br/>in PostgreSQL")]
    wk --> q
    wk --> smtp["Email provider"]
    cdn["Optional CDN<br/>(static CSS/JS: htmx, alpine)"] -. caches .-> api
```

**Decision.** One Docker image (a Spring Boot fat JAR), run in two modes (web / worker); managed PostgreSQL; the app **serves the HTML itself** (Thymeleaf) plus its static assets — optionally fronted by a CDN for the small CSS/JS files; TLS terminated at a reverse proxy or managed load balancer.
**Rationale.** Single image keeps build/release trivial (force #4) — and with server-side rendering there is no separate frontend build or static bundle to deploy, which is one fewer moving part than an SPA. Managed Postgres offloads backups/encryption-at-rest (a security NFR) to the platform. A CDN in front of the handful of static files (HTMX, Alpine, your CSS) is a cheap optional optimisation, not a requirement. This whole topology fits comfortably on a single small VM or a basic container platform for one store, and scales by adding web replicas behind the proxy if ever needed.
**Trade-off.** Vertical-first scaling; acceptable as argued in §1.2.

---

# Part 2 — Domain Model & Data Design

This is the load-bearing part of the document. RotaHue's correctness is almost entirely a property of its data model: if the schema makes illegal states hard to represent and the database enforces the hard constraints, the application code on top becomes mostly straightforward.

## 2.1 The central insight: Yellow is computed, not stored

The blueprint is emphatic that *"days not marked as unavailable are **not** automatically treated as free … they remain in a neutral 'not assigned yet' state."* The cleanest way to honour that is to **never store a "Yellow" record at all**. Yellow is defined as: *for a given (employee, day), there is no Green, Red, Blue, or Purple record.* It is a derived default.

**Why this matters (it is not just tidiness):**
- It makes "nobody is implicitly assumed available" literally true in the data — there is nothing to misread, because absence-of-block is represented by absence-of-row.
- The **coverage eligibility query** (UC9) becomes a clean set difference: *eligible = active employees − (assigned ∪ unavailable ∪ holiday ∪ sick) for that day.* No "is this Yellow flag stale?" class of bug can exist, because there is no flag.
- It keeps the four real states in four well-owned tables, each with its own lifecycle, rather than one giant overloaded "status" table that every module fights over.

Everything in §2.2 follows from this.

## 2.2 Entity-relationship model

```mermaid
erDiagram
    STORE ||--o{ USER : "employs"
    STORE ||--o{ STAFFING_TARGET : "defines"
    STORE ||--|| SCHEDULER_CONFIG : "configures"
    STORE ||--o{ SCHEDULE : "owns"

    USER ||--o| EMPLOYEE_PROFILE : "has (if employee)"
    USER ||--o{ AVAILABILITY_SUBMISSION : "submits"
    USER ||--o{ HOLIDAY_REQUEST : "requests"
    USER ||--o{ SICK_LEAVE : "reports"
    USER ||--o{ SHIFT : "assigned to"
    USER ||--o{ COVERAGE_VOLUNTEER : "volunteers"
    USER ||--o{ NOTIFICATION : "receives"
    USER ||--o{ AUDIT_LOG : "acts"

    AVAILABILITY_SUBMISSION ||--o{ UNAVAILABLE_DAY : "contains"
    SCHEDULE ||--o{ SHIFT : "contains"
    SHIFT ||--o{ COVERAGE_VOLUNTEER : "open shift attracts"
    SHIFT ||--o{ NOTIFICATION : "coverage triggers"

    USER {
        uuid id PK
        uuid store_id FK
        string email UK
        string password_hash
        enum role "MANAGER | EMPLOYEE"
        string full_name
        bool active
    }
    EMPLOYEE_PROFILE {
        uuid user_id PK_FK
        int monthly_contract_hours "e.g. 60, 85, 120, 140"
    }
    STORE {
        uuid id PK
        string name
        string timezone "IANA, e.g. Europe/Madrid"
    }
    SCHEDULER_CONFIG {
        uuid store_id PK_FK
        numeric nominal_shift_hours "default shift length for planning"
        numeric min_shift_hours
        numeric max_shift_hours
        numeric fairness_tolerance_pct "allowed deviation from contract"
        int max_holiday_days_per_year "default 33"
        int max_consecutive_holiday_days "default 14"
        bool holiday_counts_calendar_days "policy toggle"
    }
    STAFFING_TARGET {
        uuid id PK
        uuid store_id FK
        enum scope "WEEKDAY_PATTERN | DATE_OVERRIDE"
        int day_of_week "0-6, null if override"
        date specific_date "null if pattern"
        int required_headcount
    }
    AVAILABILITY_SUBMISSION {
        uuid id PK
        uuid employee_id FK
        date period_month "first day of target month"
        enum status "DRAFT | PENDING | APPROVED | REJECTED"
        uuid decided_by FK
        timestamptz submitted_at
        timestamptz decided_at
    }
    UNAVAILABLE_DAY {
        uuid id PK
        uuid submission_id FK
        date day
    }
    HOLIDAY_REQUEST {
        uuid id PK
        uuid employee_id FK
        int year
        daterange period "[start, end] one block"
        enum status "PENDING | APPROVED | REJECTED"
        uuid decided_by FK
        timestamptz submitted_at
        timestamptz decided_at
    }
    SCHEDULE {
        uuid id PK
        uuid store_id FK
        date period_month UK "with store_id"
        enum status "DRAFT | PUBLISHED"
        int version "optimistic lock"
        timestamptz generated_at
        timestamptz published_at
    }
    SHIFT {
        uuid id PK
        uuid schedule_id FK
        uuid employee_id FK "null when OPEN"
        date day
        time start_time "null until finalized"
        time end_time "null until finalized"
        numeric planned_hours "nominal until times set"
        enum status "DRAFT | PUBLISHED | OPEN | FILLED | CANCELLED"
        uuid original_employee_id FK "who vacated, for audit"
        int version "optimistic lock"
    }
    SICK_LEAVE {
        uuid id PK
        uuid employee_id FK
        daterange period
        timestamptz reported_at
    }
    COVERAGE_VOLUNTEER {
        uuid id PK
        uuid shift_id FK
        uuid employee_id FK
        enum status "APPLIED | SELECTED | NOT_SELECTED | WITHDRAWN"
        timestamptz applied_at
        timestamptz decided_at
    }
    NOTIFICATION {
        uuid id PK
        uuid recipient_id FK
        enum type "COVERAGE_REQUEST | DECISION | PUBLISHED | ..."
        enum channel "EMAIL | IN_APP"
        uuid related_shift_id FK
        string dedup_key UK
        jsonb payload "date, time, store, how-to-volunteer"
        enum status "PENDING | SENT | FAILED"
        int attempts
        timestamptz created_at
        timestamptz sent_at
    }
    AUDIT_LOG {
        uuid id PK
        uuid actor_id FK
        string action "e.g. AVAILABILITY_APPROVED"
        string entity_type
        uuid entity_id
        jsonb details "before/after snapshot"
        timestamptz created_at
    }
```

## 2.3 Entity catalogue — the non-obvious modelling choices explained

Most entities are self-explanatory CRUD; the ones below carry a deliberate decision worth recording.

**`UNAVAILABLE_DAY` is a child row per date, not a JSON array on the submission.**
*Rationale.* The individual red days are *queried* — the read model and the scheduler ask "is employee X blocked on day D?" Storing them as first-class indexed rows makes that a fast indexed lookup and lets the database enforce uniqueness per (submission, day). A JSON blob would force a scan/parse on every eligibility check. *Trade-off:* slightly more rows; negligible at this scale.

**`HOLIDAY_REQUEST` models one period (a `daterange`) per request, and the employee makes several.**
*Rationale.* The blueprint says holidays must be taken in *multiple separate periods* and bans one continuous 33-day block. Modelling each request as a single contiguous range, with the *14-day cap enforced per request* and the *33-day cap enforced as an annual aggregate across the employee's approved+pending requests*, expresses the rule directly and makes each period independently approvable (matching the activity diagram's single approve/reject). Using Postgres `daterange` unlocks the overlap-prevention constraint in §2.4. *Alternative considered:* one request holding many periods — rejected as harder to approve piecewise and harder to constrain. *Open policy flag:* whether "33 days" counts calendar or working days is genuinely ambiguous in the blueprint, so it is a `SCHEDULER_CONFIG` toggle (`holiday_counts_calendar_days`) rather than a hard-coded assumption.

**`SHIFT` is the single unit of assignment, and "open shift" is a *status*, not a separate table.**
*Rationale.* When someone goes sick, the blueprint says their shift *"is converted into an open shift."* Conversion, not creation, is the mental model — so the same row transitions `PUBLISHED → OPEN`, we clear `employee_id`, and we stash who left in `original_employee_id` for the audit trail and for "don't re-offer it to the sick person." This keeps the shift's identity and history intact through coverage. *Alternative:* a separate `OPEN_SHIFT` table duplicating date/time — rejected as it splits one concept across two tables and complicates "the schedule must always show the truth."

**`SHIFT.planned_hours` exists because the scheduler works in *days*, but contract targets are in *hours*.**
*Rationale.* This is the subtle chicken-and-egg of the domain: the auto-scheduler decides *who works which day* before exact times exist (the manager sets times later), yet it must balance everyone toward an *hours* target. The resolution is a **nominal shift length** from `SCHEDULER_CONFIG`: the scheduler assumes each assigned day is `nominal_shift_hours` long for the purpose of tracking progress toward the contract. `planned_hours` records that nominal value; once the manager finalises real `start_time`/`end_time`, the actual hours are known and may deviate slightly — which the blueprint explicitly permits ("minor real-world deviations"). Calling this out prevents a whole confused conversation during implementation.

**`SCHEDULE` and `SHIFT` carry a `version` column.**
*Rationale.* Directly serves "no lost updates." Two managers editing the same draft, or a stale tab publishing over newer edits, are caught by optimistic concurrency (§2.4.4).

**`NOTIFICATION.dedup_key` is `UNIQUE`.**
*Rationale.* "Notifications shall be deduplicated / no spam." A deterministic key such as `coverage:{shift_id}:{recipient_id}` makes a duplicate send a *database-level impossibility* — the second insert simply fails the unique constraint. The dedup policy is thereby enforced by the schema, not by hopeful application logic.

**`AUDIT_LOG` is append-only and written inside the same transaction as the action it records.**
*Rationale.* For dispute resolution, the log must be *trustworthy*: it cannot drift from reality. Writing it in the same transaction means "the approval happened" and "the approval was logged" commit or fail together — you can never have one without the other. No `UPDATE`/`DELETE` is ever issued against this table.

## 2.4 Data-integrity strategy — making illegal states impossible

The blueprint's reliability requirements are turned into four concrete, layered mechanisms. The philosophy: **push each invariant to the lowest layer that can enforce it** — the database first, the domain service second, the UI last (the UI only ever provides a nicer experience; it is never the guard of record).

### 2.4.1 Uniqueness constraints (one-of-a-kind facts)
- `UNIQUE (store_id, period_month)` on `SCHEDULE` — one schedule per store per month.
- `UNIQUE (schedule_id, employee_id, day)` on `SHIFT` — an employee cannot be assigned twice on the same day in a schedule (no double-booking within a month).
- `UNIQUE (employee_id, period_month)` on `AVAILABILITY_SUBMISSION` — one submission per employee per month (re-submission edits the draft rather than creating duplicates).
- `UNIQUE (submission_id, day)` on `UNAVAILABLE_DAY`.
- `UNIQUE (dedup_key)` on `NOTIFICATION` — see §2.3.
- `UNIQUE (shift_id, employee_id)` on `COVERAGE_VOLUNTEER` — "prevent duplicate volunteering for the same shift" (UC10) is enforced by the schema.

### 2.4.2 Exclusion constraints (no overlapping ranges) — Postgres doing the hard work
Using `EXCLUDE USING gist`, the database itself refuses overlaps:
```sql
-- An employee cannot have two approved holiday periods that overlap
ALTER TABLE holiday_request
  ADD CONSTRAINT no_overlapping_approved_holiday
  EXCLUDE USING gist (employee_id WITH =, period WITH &&)
  WHERE (status = 'APPROVED');

-- An employee cannot have two overlapping sick-leave periods
ALTER TABLE sick_leave
  ADD CONSTRAINT no_overlapping_sick
  EXCLUDE USING gist (employee_id WITH =, period WITH &&);
```
*Why this is worth it.* These are exactly the "conflicting states" the NFRs forbid, and they are enforced **without a single line of application code** — impossible to forget, impossible to race around. This is the concrete payoff of choosing PostgreSQL (§1.4.1).

### 2.4.3 Cross-table exclusivity ("not Green and Red on the same day")
This invariant spans four tables, so a single constraint cannot express it. It is enforced in two complementary places:
1. **Primary: transactional service-layer checks.** Any operation that would create a Green shift first asks the read model (§2.5) whether that (employee, day) is Yellow; if not, it is rejected. The check and the write happen in one transaction with the relevant rows locked, so the answer cannot go stale mid-operation. Symmetrically, approving a Red/Blue or recording Purple **vacates** any conflicting Green shift (the precedence rule in §2.6) rather than allowing coexistence.
2. **Defence-in-depth: a database trigger** on `SHIFT` insert/update that rejects an assignment when an approved unavailability, approved holiday, or sick leave exists for that (employee, day). This is a backstop in case a future code path forgets the service check.

*Rationale for two layers.* The trigger is the unbreakable floor (it catches bugs and bad migrations); the service check gives a clean, user-friendly error and does the *vacating* logic a raw trigger cannot. Belt and braces is appropriate precisely because disputes are on the line.

### 2.4.4 Optimistic concurrency (no lost updates)
`SCHEDULE` and `SHIFT` carry a `version` integer. Every update is `… WHERE id = ? AND version = ?` and increments `version`; zero rows affected means someone else won the race, and the caller is told to refetch. Publish and batch-approve run inside a transaction so the whole operation is all-or-nothing ("no partial publish" — UC7).
*Alternative considered:* pessimistic locking everywhere — rejected as overkill for a low-contention single store; optimistic locking is cheaper and surfaces conflicts only when they actually occur. Pessimistic `SELECT … FOR UPDATE` is used *narrowly* where genuine races exist — the volunteer-approval step (§3.7), where eligibility must be re-checked and the shift filled atomically.

## 2.5 The Schedule Read Model — one source of truth for "effective colour"

**Decision.** Provide a single derived view, `employee_day_status`, that flattens the four source tables into one row per (employee, day) with the effective colour and a detail payload. Start it as a **SQL view** (always correct, zero sync code); promote to a **materialized view / projection table refreshed transactionally** only if the 2-second grid budget is ever threatened.

```sql
CREATE VIEW employee_day_status AS
-- 🟪 Purple: sick (highest precedence — overrides everything)
SELECT employee_id, d::date AS day, 'PURPLE' AS status, NULL::uuid AS shift_id
FROM sick_leave, LATERAL generate_series(lower(period), upper(period) - 1, '1 day') d
UNION ALL
-- 🟦 Blue: approved holiday
SELECT employee_id, d::date, 'BLUE', NULL
FROM holiday_request, LATERAL generate_series(lower(period), upper(period) - 1, '1 day') d
WHERE status = 'APPROVED'
UNION ALL
-- 🟥 Red: approved unavailability
SELECT s.employee_id, u.day, 'RED', NULL
FROM availability_submission s JOIN unavailable_day u ON u.submission_id = s.id
WHERE s.status = 'APPROVED'
UNION ALL
-- 🟩 Green: an assigned, non-open shift
SELECT employee_id, day, 'GREEN', id
FROM shift WHERE employee_id IS NOT NULL AND status IN ('PUBLISHED','DRAFT','FILLED');
-- 🟨 Yellow is everything NOT returned here (computed at query time against the roster)
```

**Why this earns its own module (recap of §1.5).** Two unrelated consumers — grid rendering and coverage eligibility — need precisely this. Computing it once means the *precedence rules live in exactly one place*, the grid query is a single indexed read, and the eligibility query is a trivial `NOT EXISTS` against the same view. If this logic were duplicated across the Scheduling and Coverage modules, the two would inevitably disagree, and a disagreement here is a scheduling dispute.

**Eligibility for an open shift on day D in store S** then reads:
```sql
SELECT u.id
FROM "user" u
WHERE u.store_id = S AND u.role = 'EMPLOYEE' AND u.active
  AND NOT EXISTS (SELECT 1 FROM employee_day_status e
                  WHERE e.employee_id = u.id AND e.day = D);
-- i.e. employees whose effective colour on D is Yellow → the coverage pool
```

## 2.6 State machines (the lifecycles that must never skip a step)

Modelling each workflow as an explicit state machine means the service layer can reject any transition not drawn here — which is how "no approved constraints changed unintentionally" and "no partial publish" are kept true.

### Availability submission & Holiday request (same shape)
```mermaid
stateDiagram-v2
    [*] --> Draft: employee edits selection
    Draft --> Pending: submit
    Pending --> Approved: manager approves
    Pending --> Rejected: manager rejects
    Approved --> [*]: becomes 🟥 / 🟦 hard block
    Rejected --> [*]
    note right of Pending
      Partial approval (UC2 ext 4a):
      manager may approve a subset →
      approved days become 🟥,
      the rest are rejected
    end note
```
*(Holiday is identical, ending in 🟦 and additionally writing **global** blocks effective across all future months.)*

### Schedule
```mermaid
stateDiagram-v2
    [*] --> Draft: Generate Draft (UC6)
    Draft --> Draft: manager edits assignments / sets times (UC7)
    Draft --> Published: Publish (atomic, all-or-nothing)
    Published --> Published: ad-hoc edits & re-publish
```

### Shift (the richest lifecycle — note the OPEN excursion for sick cover)
```mermaid
stateDiagram-v2
    [*] --> Draft: created by generator
    Draft --> Published: schedule published
    Published --> Open: assignee goes sick → vacate (UC8)
    Open --> Filled: manager approves a volunteer (UC11)
    Filled --> Published: (treated as assigned again)
    Open --> Cancelled: manager cancels instead of filling
    Published --> Cancelled: manager removes shift
```

### Coverage volunteer
```mermaid
stateDiagram-v2
    [*] --> Applied: eligible employee volunteers (UC10)
    Applied --> Selected: manager approves this one (UC11)
    Applied --> NotSelected: another volunteer chosen
    Applied --> Withdrawn: employee withdraws / became ineligible
    Selected --> [*]
    NotSelected --> [*]
    Withdrawn --> [*]
```

**The precedence/vacate rule, stated once.** When two states would collide on a (employee, day), the *blocking* states win and any assignment is vacated: **Purple > Blue > Red > Green > Yellow**. Concretely, approving a holiday over an already-published shift (UC4 ext 3a) or reporting sick over one (UC8) transitions that `SHIFT` to `OPEN` (or `CANCELLED` by policy) rather than leaving an impossible Green+Blue/Purple day. This single rule, applied in the service layer and reflected in the read-model ordering, is what keeps the five colours mutually exclusive in practice.

---

# Part 3 — Detailed Design: Backend

## 3.1 Internal layering — hexagonal (ports & adapters)

**Decision.** Inside the monolith, every module is layered into **Domain → Application → Infrastructure → Interface**, with dependencies pointing *inward only*. The domain depends on nothing; infrastructure depends on the domain (via interfaces it implements), never the reverse.

**Rationale.** This is what operationalises "replaceable scheduler" and "modular, configurable rules". The business rules (eligibility, fairness, the precedence rule, holiday limits) live in the *domain* layer as plain code with no database or HTTP in sight, so they are unit-testable in isolation and unaffected by infrastructure changes. The scheduler, the email sender, and the database are all *adapters* behind *ports* (interfaces), so any of them can be swapped without touching domain logic.

```
com.rotahue
├─ scheduling/                        ← one package per bounded context (a Spring Modulith module)
│   ├─ domain/                        # POJOs/records, the precedence rule, value objects
│   │   ├─ Schedule.java  Shift.java
│   │   ├─ SchedulingEnginePort.java  # interface — the swap point
│   │   └─ ScheduleRepository.java    # port (interface)
│   ├─ application/                   # @Service @Transactional command/query handlers
│   │   ├─ GenerateDraftService.java
│   │   ├─ FinalizeShiftService.java
│   │   └─ PublishScheduleService.java
│   ├─ infrastructure/                # adapters that implement the ports
│   │   ├─ JpaScheduleRepository.java # Spring Data JPA adapter
│   │   └─ GreedySchedulingEngine.java# @Component implements SchedulingEnginePort
│   └─ web/                           # @RestController (or @Controller for Thymeleaf) + DTOs
│       └─ ScheduleController.java
├─ availability/   …                  ← same domain/application/infrastructure/web shape
├─ holiday/        …
├─ sickcoverage/   …
├─ notifications/  …
├─ identity/       …
├─ org/            …
├─ audit/          …
└─ shared/
    ├─ readmodel/                     # employee_day_status access (read-only @Entity on the VIEW)
    └─ time/  config/  error/  events/
src/main/resources/db/migration/      ← Flyway: V1__init.sql, V2__exclusion_constraints.sql, …
```
Each top-level package is a **Spring Modulith module**; a single `ApplicationModules.of(App.class).verify()` test then fails the build if, say, `holiday` imports a class from `scheduling.infrastructure`. That is how the §1.5 boundaries stop being a guideline and start being compiler-enforced.

**Why ports for the boring stuff too (repositories, email).** Uniformity. Once every external dependency is a port, testing a use case means injecting fakes — no database needed for the bulk of the test suite, which keeps the correctness-critical logic fast to verify. *Trade-off:* a little more interface boilerplate; cheap insurance given the correctness stakes.

### 3.1.1 Mapping this design onto Spring Boot — a learner's reference

Since you are learning Spring, here is every concept used in this document next to the concrete Spring feature that implements it. Treat this as your "what do I actually type?" index.

| Design concept (this doc) | Spring feature to use | Notes |
|---|---|---|
| Bounded-context module (§1.5) | a top-level **package** + **Spring Modulith** | `verify()` test enforces boundaries |
| Port (interface) → Adapter (§3.1) | a Java `interface` + a `@Component`/`@Service`/`@Repository` implementing it | DI wires the adapter in; tests inject a fake |
| Application command/query (§3.2) | `@Service` method annotated `@Transactional` | one transaction per command = atomicity |
| Repository port (§3.1) | **Spring Data JPA** `interface … extends JpaRepository<…>` | adapter is generated for you |
| Optimistic lock / no lost updates (§2.4.4) | `@Version` field on the `@Entity` | Hibernate throws `OptimisticLockException` on conflict → map to HTTP 409 |
| Pessimistic lock for coverage approval (§3.7) | `@Lock(PESSIMISTIC_WRITE)` on the query, inside `@Transactional` | the `SELECT … FOR UPDATE` |
| Exclusion constraints & triggers (§2.4.2–3) | **Flyway** migration SQL (`V…__.sql`) | JPA does not model these; write raw SQL |
| Read-model view (§2.5) | a read-only `@Entity` mapped to the SQL `VIEW`, or `JdbcTemplate` | `@Immutable`; never written through JPA |
| Cross-module side effects / domain events (§3.3) | `ApplicationEventPublisher` + `@TransactionalEventListener(AFTER_COMMIT)` | publish `OpenShiftCreated`; listener fills the outbox |
| Outbox worker (§3.6) | `@Scheduled(fixedDelay=…)` method (or **JobRunr**) | drains `PENDING` notifications, retries |
| Async send that must not block (§3.4) | `@Async` on the send method | enable with `@EnableAsync` |
| RBAC role + ownership guard (§3.9) | **Spring Security** + method-level `@PreAuthorize("hasRole('MANAGER') or #ownerId == authentication.name")` | the literal guard |
| Password hashing (§1.6) | `BCryptPasswordEncoder` (or Argon2) bean | never store plaintext |
| DTO/input validation (§1.6) | **Jakarta Bean Validation** (`@Valid`, `@NotNull`, `@Min`) on request records | 422 on failure |
| Uniform error shape (§1.6) | `@RestControllerAdvice` + `@ExceptionHandler` | one place maps exceptions → HTTP codes |
| Per-store config (§3.2.2) | a `@Entity`/`@ConfigurationProperties`-style typed object loaded per store | nominal shift hours, fairness, 33/14 limits |
| REST endpoints (§3.8) | `@RestController` + `@GetMapping`/`@PostMapping` | or `@Controller` returning Thymeleaf views under Path A |
| OpenAPI for the frontend (§1.4.2) | **springdoc-openapi** starter | auto-serves the spec the TS generator consumes |
| DB migrations / schema versioning | **Flyway** | the only way the exclusion constraints and the view get created |

A practical starting point: generate the project at **start.spring.io** with *Spring Web, Spring Data JPA, Spring Security, Validation, Flyway, PostgreSQL Driver*, then add `spring-modulith-starter-core` and `springdoc-openapi-starter-webmvc-ui`.

## 3.2 Module-by-module detail

Each module below lists its **responsibilities**, its **key application services** (the verbs), and the **rules it owns**. Operations are tagged with the use case they implement.

### 3.2.1 Identity & Access (IAM)
- **Responsibilities:** authentication, the `MANAGER`/`EMPLOYEE` role model, and the authorization guard used by every other module.
- **Services:** `AuthService.login/logout`; `AccessPolicy.canActOn(actor, resource)`.
- **Rules owned:** an employee may only read/edit *their own* availability, holiday, sick, and volunteer records; a manager may read the whole store and perform all approvals and schedule actions. The guard enforces both the **role** and the **ownership** check at the API edge (see §3.9).

### 3.2.2 Store & Staffing (Org)
- **Responsibilities:** stores, employee profiles & contract hours, daily staffing targets, and the per-store `SCHEDULER_CONFIG`.
- **Services:** `EmployeeService` (set contract hours), `StaffingTargetService` (set headcount per weekday pattern + date overrides — UC5), `ConfigService` (nominal shift length, fairness tolerance, holiday limits).
- **Rules owned:** target headcount must be a sane non-negative integer (UC5 ext 4a); weekday pattern + date overrides resolve to one effective headcount per date.

### 3.2.3 Availability
- **Responsibilities:** the monthly unavailability draft → approval lifecycle and the resulting 🟥 blocks.
- **Services:** `SubmitAvailabilityDraft` (UC1), `DecideAvailability` (approve/reject, incl. partial approval — UC2).
- **Rules owned:** submission only while the month's window is open (UC1 ext 4a); on approval, days become hard blocks; *non-selected days are never recorded as available* (the §2.1 neutral-state rule); approval that would conflict with an existing assignment is blocked or routed to conflict-resolution (UC2 ext 5a) via the precedence rule.

### 3.2.4 Holiday
- **Responsibilities:** annual leave requests, the 33-day / 14-day policy, approval, and 🟦 *global* blocks.
- **Services:** `RequestHoliday` (UC3), `DecideHoliday` (UC4).
- **Rules owned:** each request is one contiguous block ≤ `max_consecutive_holiday_days`; the annual sum of approved+pending days for the employee ≤ `max_holiday_days_per_year`; overlap with existing holiday/unavailability is rejected (UC3 ext 4a — also enforced by the §2.4.2 exclusion constraint); requests only inside the planning window (UC3 ext 4b); on approval, dates block **all future monthly schedules**, and the scheduler must treat them as hard (UC4).

### 3.2.5 Scheduling
- **Responsibilities:** the `SCHEDULE` and `SHIFT` aggregates, draft generation (delegated to the engine), manual finalisation of times, and publication.
- **Services:** `GenerateDraft` (UC6), `FinalizeShiftTimes` (UC7), `PublishSchedule` (UC7).
- **Rules owned:** generator output is **always a draft, never auto-published** (UC6 special req); time edits validated against hard constraints and overlaps (UC7 ext 4a); publish is atomic — clean or not at all (UC7 minimal guarantee); understaffed days are flagged, not silently filled (UC6 ext 4a).
- Full deep dive in §3.5.

### 3.2.6 Sick & Coverage
- **Responsibilities:** sick reporting (🟪), open-shift conversion, eligibility computation, volunteering, and manager approval of cover.
- **Services:** `ReportSick` (UC8), `ComputeEligibleForOpenShift` (UC9), `VolunteerForShift` (UC10), `ApproveCoverage` (UC11).
- **Rules owned:** sick status applied immediately and views updated promptly (UC8 special req); affected assigned shifts vacated to `OPEN` via the precedence rule; coverage offered **only** to 🟨 employees (UC9); duplicate volunteering blocked (schema, §2.4.1); eligibility re-checked at *both* volunteer time (UC10 ext 3a) and approval time (UC11 ext 3a), the latter under a row lock (§3.7).

### 3.2.7 Notifications
- **Responsibilities:** targeted, deduplicated delivery over email + in-app, with retries.
- Detail in §3.6.

### 3.2.8 Audit
- **Responsibilities:** the append-only `audit_log`. Exposes `record(actor, action, entity, details)`, called *within the caller's transaction* on every approval, finalisation, sick creation, and coverage decision (the four event classes the NFR names).

## 3.3 Inter-module communication

**Decision.** Modules call each other through **published service interfaces** (synchronous, in-process) for command flows, and emit **domain events** (in-process, e.g. `SickLeaveReported`, `SchedulePublished`) for fan-out side effects.

**Rationale.** Synchronous interface calls keep multi-step operations inside one transaction (correctness). Domain events decouple the *trigger* from the *reactions* where the reaction is a side effect that can be queued: e.g. `OpenShiftCreated` is consumed by Notifications, which enqueues outbox rows. This gives loose coupling without the complexity of a message broker — the "event bus" is just an in-process dispatcher at this scale. *Upgrade path:* if modules ever become services, these same events become the integration messages.

## 3.4 Worked example of a transactional command (sick → cover)

`ReportSick` is the most interesting command because it must be atomic across modules:

```
ReportSick(employeeId, dateRange):                      # UC8
  TRANSACTION:
    sick      = SickLeave.create(employeeId, dateRange) # 🟪, exclusion-constraint guarded
    affected  = Shifts.findAssigned(employeeId, within dateRange)
    for s in affected:                                   # precedence: Purple > Green
        s.vacateToOpen(reason = SICK)                    # status OPEN, original_employee_id = employeeId
        eligible = Eligibility.forOpenShift(s.day, s.storeId)   # §2.5 set-difference
        for r in eligible:
            Outbox.enqueueCoverageRequest(shift = s, recipient = r)  # dedup_key unique
        Audit.record(actor=employee, action='SICK_REPORTED', entity=sick, details=...)
        Audit.record(actor=system,   action='OPEN_SHIFT_CREATED', entity=s, ...)
  COMMIT
  # worker later drains the outbox and actually sends emails (§3.6)
```

**Why the send is outside the transaction but the *intent* is inside it.** If we sent emails inside the transaction, a slow/failed provider could roll back the (correct, important) sick-leave and open-shift state — violating UC9's minimal guarantee that "if notification fails, the open shift still exists." So we *commit the state and the outbox rows together*, then deliver asynchronously with retries. This is the transactional-outbox pattern and it is the reliability backbone of the notification feature.

## 3.5 Deep dive: the Scheduling Engine

### 3.5.1 The port (the swap point)
```java
public interface SchedulingEnginePort {
    SchedulingResult generate(SchedulingInput input);
}

public record SchedulingInput(
    YearMonth month,                          // the target month
    Map<LocalDate, Integer> dailyTargets,     // required headcount per day (UC5, resolved)
    List<EmployeeInput> employees,
    SchedulerConfig config                    // fairnessTolerancePct, etc.
) {
    public record EmployeeInput(
        UUID id,
        int targetShifts,                     // = round(contractHours / nominalShiftHours)
        Set<LocalDate> blockedDays            // 🟥 ∪ 🟦 ∪ existing 🟪
    ) {}
}

public record SchedulingResult(
    List<Assignment> assignments,             // who works which day
    List<UnderstaffedDay> understaffedDays,   // UC6 ext 4a
    List<Deviation> deviations                // UC6 ext 4b
) {
    public record Assignment(UUID employeeId, LocalDate day) {}
    public record UnderstaffedDay(LocalDate day, int shortBy) {}
    public record Deviation(UUID employeeId, int targetShifts, int assignedShifts) {}
}
```
The two implementations (`GreedySchedulingEngine` today, an OR-Tools-backed one later) are both `@Component`s; pick the active one with `@Primary` or a config-driven `@Qualifier`. Swapping the engine is swapping which bean is wired here — nothing else changes.
The Scheduling module's `GenerateDraft` handler builds this input from the read model and config, calls `engine.generate(...)`, then **persists the result as DRAFT shifts** and surfaces gaps/deviations to the manager. The handler — and the rest of the app — knows nothing about *how* the engine decides. That is the entire point: replacing the engine is replacing one class registered against this interface.

### 3.5.2 Reference implementation: a fairness-greedy heuristic
**Decision.** Ship a deterministic greedy algorithm first.
**Rationale.** It is simple to implement, trivial to reason about (essential when a manager asks "why did it give me Tuesday?"), and *vastly* within the performance budget (milliseconds for 31×50, versus a 10–30s allowance). It honours all hard constraints by construction and best-efforts the soft objective, which is exactly what the blueprint asks ("close to targets, minor deviations").

```
generate(input):
    assignedCount = {e: 0 for e in employees}
    assignments = []

    # Fill the *hardest* days first so constrained days aren't starved
    # by spending flexible employees on easy days.
    for day in sort(days, by = ascending count of eligible employees on that day):
        need = dailyTargets[day]
        candidates = [e for e in employees
                      if day not in e.blockedDays and not assigned(e, day)]

        # Priority: who is furthest below their fair share?
        sort candidates by:
            1) descending deficit = (e.targetShifts - assignedCount[e])
            2) ascending assignedCount[e]            # spread the load
            3) stable id                              # determinism

        chosen = candidates[0 : need]
        for e in chosen:
            assignments.add(e, day); assignedCount[e] += 1

        if len(candidates) < need:
            understaffedDays.add(day, short = need - len(candidates))

    # Optional local-improvement pass: while some over-target employee and some
    # under-target employee can swap a single day without breaking a hard
    # constraint, do the swap. Bounded iterations; improves fairness, never
    # violates constraints.

    deviations = [(e, e.targetShifts, assignedCount[e]) for e in employees]
    return { assignments, understaffedDays, deviations }
```
**Guarantees.** Never assigns on a blocked day; never double-books a day; emits explicit gaps and per-employee deviations instead of hiding them. **Limitation (accepted):** greedy is not globally optimal — the optional swap pass narrows the gap, and the port lets you upgrade later.

### 3.5.3 The nominal-shift-length bridge (recap)
`targetShifts = round(contractHours / nominalShiftHours)` is how an *hours* target becomes a *days* plan the engine can balance. Real hours are pinned down later by the manager during finalisation (UC7), within `[min_shift_hours, max_shift_hours]`. This is the deliberate seam between "who works which day" (engine) and "exact times" (human) that the blueprint draws.

### 3.5.4 Upgrade path: constraint solver (OR-Tools CP-SAT)
When fairness needs to be provably optimal or richer rules appear (max consecutive days, minimum rest between shifts, shift-type preferences), drop in a solver-backed adapter behind the *same* `SchedulingEnginePort`:
- **Decision variables:** `x[e,d] ∈ {0,1}` — employee `e` works day `d`.
- **Hard constraints:** `x[e,d] = 0` for blocked `(e,d)`; `sum_e x[e,d]` meets `dailyTargets[d]`; extensible rules (consecutive-day caps, rest windows) added as linear constraints.
- **Objective (soft):** minimise weighted `sum_e |sum_d x[e,d] − targetShifts[e]|` (contract adherence) plus fairness/spread terms; weights come from config.
- **Integration note:** OR-Tools ships **official Java bindings** (the `com.google.ortools:ortools-java` artifact), so the solver-backed `SchedulingEnginePort` can run **in-process** inside the same Spring app — no separate service needed. (If you ever prefer Python's larger pool of CP-SAT examples, the hexagonal boundary still lets you put the solver in a small external process the port calls out to.) Either way, the swap touches only this one adapter — confirming the §1.4.2 reasoning was safe.

## 3.6 Notifications: targeted, deduplicated, durable

**Pipeline.** Domain event (`OpenShiftCreated`) → Notifications computes recipients (already filtered to 🟨 by the eligibility query) → writes one `NOTIFICATION (status=PENDING, dedup_key=coverage:{shiftId}:{recipientId})` per recipient *in the originating transaction* (the outbox) → a worker polls `PENDING`, sends via the email/in-app adapter, marks `SENT`, or on failure increments `attempts` and retries with backoff, dead-lettering after N tries.

**How each notification NFR is met:**
- *Targeted / no spam* → recipients come straight from the §2.5 eligibility set (only Yellow); non-eligible employees are never enqueued (UC9). If the set is empty, only the manager is notified (UC9 ext 2a).
- *Deduplicated* → the `UNIQUE(dedup_key)` constraint makes a second identical enqueue impossible; the worker is idempotent.
- *Enough context* → the `payload` carries date, time, store, requirements, and the volunteer link (NFR 7).
- *Survives provider outage* → outbox + retry + dead-letter (UC9 ext 3a); the open shift is untouched by delivery failure.

## 3.7 Concurrency hot spot: approving coverage (UC11)

Two real races exist: a volunteer becoming ineligible between applying and approval, and two managers approving at once. Resolution:
```
ApproveCoverage(shiftId, volunteerId):                  # UC11
  TRANSACTION:
    shift = SELECT ... FROM shift WHERE id = shiftId FOR UPDATE   # lock the row
    assert shift.status == 'OPEN'                                  # else someone filled it
    assert Eligibility.isStillEligible(volunteerId, shift.day)     # UC11 ext 3a re-check
    shift.assign(volunteerId); shift.status = 'FILLED'             # 🟩
    volunteer.status = 'SELECTED'; otherVolunteers -> 'NOT_SELECTED'
    Outbox.enqueue(decision to chosen + others)                    # UC11 notify step
    Audit.record(actor=manager, action='COVERAGE_APPROVED', ...)   # who & when (NFR 5)
  COMMIT
```
The `FOR UPDATE` lock plus the in-transaction eligibility re-check make the "fill the open shift" operation atomic and race-free; everything else in the system uses the lighter optimistic `version` check (§2.4.4).

## 3.8 API design (representative, mapped to use cases)

**Decision.** Resource-oriented HTTPS endpoints, with state-changing actions expressed as workflow-transition sub-resources (e.g. `/approve`, `/publish`, `/generate`) because those map more honestly onto the use-case transitions than plain CRUD. With the Thymeleaf + HTMX frontend (§1.4.3), these endpoints are served by Spring MVC `@Controller`s that **return HTML** — a full page for a normal navigation, or just an HTML *fragment* for an HTMX request (§4.3). The URL/use-case contract below is identical regardless of representation; if a JSON REST API is later added for a React frontend, it is a parallel set of `@RestController`s over the *same* application services (§1.4.3 trade-off).

| Method & path | Role | Use case |
|---|---|---|
| `POST /auth/login` · `POST /auth/logout` | any | UC pre-reqs |
| `PUT /stores/{id}/staffing-targets` | manager | UC5 |
| `PUT /employees/{id}/contract` | manager | setup |
| `POST /availability-submissions` (draft) · `PUT …/{id}` (edit) · `POST …/{id}/submit` | employee | UC1 |
| `POST /availability-submissions/{id}/decision` `{approve|reject, days?}` | manager | UC2 |
| `POST /holiday-requests` · `POST /holiday-requests/{id}/decision` | emp / mgr | UC3 / UC4 |
| `POST /schedules/{month}/generate` | manager | UC6 |
| `PATCH /shifts/{id}` `{startTime,endTime,employeeId?}` | manager | UC7 |
| `POST /schedules/{id}/publish` | manager | UC7 |
| `POST /sick-leaves` `{range}` | employee | UC8 |
| `GET /open-shifts?eligibleFor=me` · `POST /open-shifts/{id}/volunteers` | employee | UC9/UC10 |
| `POST /open-shifts/{id}/approve` `{volunteerId}` | manager | UC11 |
| `GET /schedules/{month}/grid` | any (scoped) | weekly grid (read model) |
| `GET /employees/{id}/calendar?month=` | emp(self)/mgr | monthly view |

**Conventions (and why):** an action endpoint performs the transition, then returns the **re-rendered HTML fragment** for the part of the page that changed (the cell, the row, the badge), which HTMX swaps into place (§4.3). On an optimistic-lock conflict (`409`, from a stale `version`) the controller catches it and returns the fragment re-rendered from the *current* server state, so the user simply sees the truth rather than a stale value — the server-rendered model turns "no lost updates" into a clean re-render instead of a client-side rollback. Authorization failures surface as `403`; validation failures re-render the form fragment with inline error messages (Bean Validation → Thymeleaf). Reads of the grid/calendar hit the read model, not the source tables (§2.5), to meet the 2-second budget.

## 3.9 Authorization, concretely
A single guard runs at the controller boundary and does two checks in order: (1) **role** — is this endpoint allowed for `EMPLOYEE`/`MANAGER`? (2) **ownership** — for employee-scoped resources, does the resource's `employee_id` equal the caller's id? Managers bypass the ownership check within their own store; cross-store access is denied because every query is scoped by `store_id`. This is the literal implementation of the security NFR's two bullet points.

---

# Part 4 — Detailed Design (Frontend): Thymeleaf + HTMX

The mental model for the whole frontend: **the page is server-rendered HTML; an interaction fires an HTMX request to a Spring `@Controller`; the controller runs the application service and returns the re-rendered HTML *fragment* for just the part that changed; HTMX swaps that fragment into the page.** There is no client-side application and no client-side data store — the server is always the source of truth. The only hand-written JavaScript in the entire app is a tiny Alpine.js component for drag-to-select date ranges and a small keyboard-navigation helper for the grid (§4.5).

## 4.1 Page structure & routing

**Decision.** A small set of server-rendered pages sharing one Thymeleaf **layout** (the "shell": top nav, the always-visible colour legend, and a notification area). HTMX is loaded once in the shell's `<head>`. Pages are role-gated by Spring Security, and the same login lands a manager and an employee on different home pages.

```
/login
/                         → role redirect
EMPLOYEE pages:
  /me/schedule            → my monthly calendar
  /me/availability        → next month's unavailability editor (draft → submit)
  /me/holidays            → annual holiday planner (with the live 33/14 meter)
  /me/open-shifts         → open shifts I'm eligible for (→ volunteer)
MANAGER pages:
  /team/week              → the weekly team grid (flagship view)
  /team/schedule/{month}  → schedule build: generate · finalize times · publish
  /approvals              → approval queue (availability · holiday · coverage)
  /settings/staffing      → staffing targets + scheduler config
```

**Rationale.** Role-gating at the URL level (Spring Security request matchers + method-level `@PreAuthorize`) keeps each surface uncluttered and makes the RBAC story visible — an employee has no route to the approval queue at all. A single shared layout is what guarantees the colour legend is *always visible* (Usability NFR) without repeating it on every template.

## 4.2 Templates & fragments — the "component" model

**Decision.** The reusable unit is the Thymeleaf **fragment** (`th:fragment`), which plays the role React components would. A page is a layout that composes fragments; an HTMX action returns a *single* fragment. The fragments mirror the parts that carry real logic: the weekly grid, the **day-status cell**, the monthly calendar, the availability editor, the holiday planner, the approval queue and its rows, the schedule builder with its gaps/deviations panel, the open-shift board, the shift-time editor, and the coverage-review list.

**The key mechanism — one handler serves both a full page and a fragment.** A normal navigation needs the whole page (shell + content); an HTMX action needs only the changed fragment. HTMX marks its requests with an `HX-Request` header, so the controller can branch:

```java
@GetMapping("/team/week")
String weeklyGrid(@RequestParam YearMonth month, Model model,
                  @RequestHeader(value = "HX-Request", required = false) boolean htmx) {
    model.addAttribute("grid", gridQuery.forWeek(currentStore(), month)); // from the read model (§2.5)
    return htmx ? "team/week :: grid"   // just the <table id="grid"> fragment
                : "team/week";          // full page (shell + grid)
}
```
*(The optional `htmx-spring-boot` library lets you express this more cleanly with an `@HxRequest` handler variant and an `HtmxResponse` builder; the manual header check above needs no extra dependency.)*

**Fragment notes (the design decisions, reframed for Thymeleaf):**
- **The day-status cell is a single fragment** (`shared/_cell.html :: cell`), included by both the grid and the calendar. It is the *one* place the colour→meaning mapping is rendered, so the two views can never disagree about what 🟪 means — and it is the one fragment to get right for accessibility (§4.4).
- **The holiday planner's live "X of 33 used / this block Y of 14" meter** is driven by HTMX: as the employee adjusts the range, an `hx-get` to a *preview* endpoint returns the recomputed meter fragment (the server is authoritative on the limits). This turns the most surprising rules in the product into immediate, pre-submit guidance instead of a back-end rejection (UC3 ext 4a).
- **The schedule builder renders the engine's `understaffedDays` and `deviations` as a first-class panel fragment**, returned right after generation — making the gaps/deviations prominent so the manager stays in control (UC6 ext 4a/4b), exactly as the blueprint requires.
- **Draft vs Published is visually unmistakable** — a persistent "DRAFT" banner and muted styling, rendered server-side from `schedule.status` until publication (UC7 special requirement).

## 4.3 Interaction & state model (the HTMX core)

**Decision.** The **server holds all state**; there is no client store. Every interaction is an HTMX request → `@Controller` → application `@Service` (in a transaction) → re-rendered fragment, which HTMX places via `hx-target` + `hx-swap`. When one action must update a secondary region too (e.g. approving also decrements a "pending" badge), the response carries that extra fragment with `hx-swap-oob="true"` (out-of-band) so a single round-trip updates both.

**The canonical round-trip — "approve → repaint the row."** The button lives inside the row fragment and targets that same row:

```html
<!-- approvals/_row.html -->
<tr th:fragment="row(req)" th:id="${'request-' + req.id}"
    th:classappend="${req.approved} ? 'status-approved' : ''">
  <td th:text="${req.employeeName}">Alex</td>
  <td th:text="${req.period}">Mar 3–7</td>
  <td>
    <button th:attr="hx-post=@{/holiday-requests/{id}/decision(id=${req.id})},
                     hx-target=${'#request-' + req.id}"
            hx-vals='{"decision":"approve"}'
            hx-swap="outerHTML">Approve</button>
  </td>
</tr>
```
```java
@PostMapping("/holiday-requests/{id}/decision")
String decide(@PathVariable UUID id, @RequestParam String decision, Model model) {
    HolidayRequestView req = decideHolidayService.decide(id, decision, currentManager());
    model.addAttribute("req", req);
    return "approvals/_row :: row(${req})";  // re-render just this row, now approved/green
}
```
*(Static HTMX attributes like `hx-swap` are written as plain attributes; ones built from server data use `th:attr` so Thymeleaf can resolve the `@{...}` URL and `${...}` values. A Thymeleaf HTMX dialect can let you write `th:hx-post` directly if you prefer.)*

**No lost updates, the server-rendered way.** The `@Version` optimistic-lock check (§2.4.4) happens in the service. On a conflict, Hibernate throws `OptimisticLockException`; a `@RestControllerAdvice`/`@ExceptionHandler` catches it and returns the fragment **re-rendered from the current server state**, which HTMX swaps in. The user simply sees the up-to-date truth — no stale write lands, and there is no client-side rollback to coordinate. This is actually *cleaner* than an SPA's optimistic-update-then-reconcile dance, and is a genuine point in favour of server rendering for this correctness-critical app.

**Live-ish updates (UC8 "near real-time").** Start simple: the grid container polls with `hx-trigger="load, every 15s"`, so a sick report appears within the poll interval. If you want true push later, add the HTMX **SSE extension** and a Spring `SseEmitter` endpoint (`text/event-stream`) that nudges affected clients to refresh the grid fragment — a localized enhancement, no architectural change.

**CSRF (Spring Security is on by default).** Plain `<form th:action=...>` posts get the token injected automatically by Thymeleaf. For HTMX requests (which aren't forms), expose the token via meta tags and attach it to every HTMX request once:
```html
<meta name="_csrf" th:content="${_csrf.token}">
<meta name="_csrf_header" th:content="${_csrf.headerName}">
<script>
  document.body.addEventListener('htmx:configRequest', e => {
    e.detail.headers[document.querySelector('meta[name=_csrf_header]').content]
      = document.querySelector('meta[name=_csrf]').content;
  });
</script>
```

**Validation.** Request objects use Jakarta Bean Validation (`@NotNull`, `@Min`, the holiday 33/14 checks as custom constraints); on failure the controller re-renders the *form* fragment with inline messages via Thymeleaf `th:errors`, and HTMX swaps it back in place — the form shows its own errors without a page reload.

## 4.4 The colour + accessibility system (an NFR, not optional)

**Decision.** Every status is conveyed by **three redundant channels — colour + a distinct icon + a text label** (and a full `aria-label`); never colour alone. This is encoded once, in the day-cell fragment:

```html
<!-- shared/_cell.html -->
<td th:fragment="cell(day)" role="gridcell" tabindex="-1"
    th:classappend="${'status-' + day.status.name().toLowerCase()}"
    th:attr="aria-label=${day.ariaLabel}">     <!-- e.g. "Assigned 10:00–15:00" -->
  <span class="icon" aria-hidden="true" th:text="${day.icon}">○</span>
  <span class="label" th:text="${day.shortLabel}">—</span>
</td>
```

| Status | CSS token (class) | Icon | Label |
|---|---|---|---|
| 🟩 Assigned | `status-green` | ▮ + time | "Assigned 10:00–15:00" |
| 🟥 Unavailable | `status-red` | ✕ | "Unavailable" |
| 🟦 Holiday | `status-blue` | ✈ | "Holiday" |
| 🟪 Sick | `status-purple` | ✚ | "Sick" |
| 🟨 Not scheduled | `status-yellow` | ○ | "Not scheduled" |

**Rationale.** Encoding the redundancy in one fragment makes it impossible to forget on any screen — the grid and calendar both reuse it. Colours are CSS custom properties behind those class names, so a high-contrast theme is a token swap, not a template change. The `aria-label` carries the full status for screen readers. **One honest caveat:** keyboard *grid* navigation (arrow keys to move between cells, Enter to act) is the single accessibility feature that needs a little JavaScript — a server-rendered `<table>` doesn't get it for free — so it ships as a small roving-`tabindex` helper (see §4.5).

## 4.5 The grid on small screens, and the only real client-side JavaScript

**Decision.** Days are columns and employees are rows (per the blueprint). On narrow viewports the **employee-name column is frozen** (`position: sticky; left: 0`) while the day columns scroll horizontally, with day columns sized for a comfortable touch target. This is pure CSS over the server-rendered `<table>` — no framework.

**Rationale.** This is the explicit Usability NFR ("usable on laptops; responsive or horizontal scroll done *well*"). A frozen identity column keeps every row readable while scrolling through time — the standard, accessible solution for dense schedule grids, far better than reflowing the matrix into something unrecognisable.

**The one genuinely client-side interaction — drag-to-select date ranges** (availability and holiday pickers) — is handled by a small **Alpine.js** component. The division of labour is clean: **Alpine owns the ephemeral selection state in the browser** (which dates are currently highlighted as you drag); when the user confirms, **HTMX posts the selected set and the server re-renders** the editor with the saved state and (for holidays) the updated 33/14 meter. Conceptually:

```html
<div x-data="rangePicker()">
  <!-- day buttons call select(date) on pointer events; highlighted via x-bind:class -->
  <button type="button"
          th:attr="hx-post=@{/availability-submissions/{id}/days(id=${submissionId})}"
          x-bind:hx-vals="JSON.stringify({ days: selected })"
          hx-target="#availability-editor" hx-swap="outerHTML">Save selection</button>
</div>
```

That Alpine picker plus the small keyboard-navigation helper from §4.4 are essentially the *entire* hand-written JavaScript footprint of RotaHue — everything else is server-rendered HTML and HTMX attributes.

---

# Part 5 — Key End-to-End Flows

These two sequences are the hardest to get right; the diagrams below are the contract the implementation should satisfy.

## 5.1 Generate monthly draft schedule (UC6)

```mermaid
sequenceDiagram
    actor MGR as Manager
    participant API as ScheduleController
    participant APP as GenerateDraftHandler
    participant RM as Read Model
    participant CFG as Config/Org
    participant ENG as SchedulingEnginePort
    participant DB as PostgreSQL

    MGR->>API: POST /schedules/{month}/generate
    API->>APP: generate(month, store)
    APP->>RM: blocked days per employee (🟥∪🟦∪🟪)
    APP->>CFG: staffing targets + nominal shift hours + tolerance
    APP->>APP: build SchedulingInput (targetShifts = contract/nominal)
    APP->>ENG: generate(input)
    ENG-->>APP: assignments + understaffedDays + deviations
    APP->>DB: TX → upsert SCHEDULE(DRAFT) + DRAFT shifts (version++)
    APP->>DB: audit: SCHEDULE_DRAFT_GENERATED
    DB-->>APP: committed
    APP-->>API: draft + gaps + deviations
    API-->>MGR: weekly grid (DRAFT) + gaps/deviations panel
    Note over MGR,DB: Never auto-published — manager finalizes times then publishes (UC7)
```

## 5.2 Sick leave → targeted coverage → approval (UC8 → UC9 → UC10 → UC11)

```mermaid
sequenceDiagram
    actor EMP as Sick Employee
    actor COV as Eligible Employee
    actor MGR as Manager
    participant API as API
    participant SICK as Sick&Coverage
    participant RM as Read Model
    participant OUT as Outbox
    participant WK as Worker
    participant MAIL as Email
    participant DB as PostgreSQL

    EMP->>API: POST /sick-leaves {range}
    API->>SICK: reportSick(emp, range)
    SICK->>DB: TX begin
    SICK->>DB: SickLeave 🟪 (overlap-guarded)
    SICK->>DB: vacate overlapping shifts → OPEN (orig_employee saved)
    SICK->>RM: eligible = Yellow employees that day
    SICK->>OUT: enqueue coverage notif per eligible (dedup_key unique)
    SICK->>DB: audit SICK_REPORTED + OPEN_SHIFT_CREATED
    SICK->>DB: COMMIT
    Note over DB,OUT: state + intent commit together; send is async
    WK->>OUT: poll PENDING
    WK->>MAIL: send to eligible only
    MAIL-->>COV: "Open shift {date,time,store} — volunteer?"
    COV->>API: POST /open-shifts/{id}/volunteers
    API->>SICK: volunteer(cov, shift)  (re-check eligibility, UC10 ext 3a)
    SICK->>DB: COVERAGE_VOLUNTEER APPLIED (dup-blocked)
    MGR->>API: POST /open-shifts/{id}/approve {volunteerId}
    API->>SICK: approveCoverage(...)
    SICK->>DB: SELECT shift FOR UPDATE  (lock)
    SICK->>RM: re-check volunteer still eligible (UC11 ext 3a)
    SICK->>DB: assign 🟩, shift FILLED, others NOT_SELECTED
    SICK->>OUT: notify chosen + not-chosen
    SICK->>DB: audit COVERAGE_APPROVED (who & when)
    SICK->>DB: COMMIT
```

---

# Part 6 — How the design satisfies every non-functional requirement

This matrix is the traceability check: each NFR from the blueprint, and the specific decision that delivers it. If you change a decision later, scan this table to see what you might be breaking.

| NFR (blueprint) | Delivered by |
|---|---|
| **Usability** — legend always visible | AppShell hosts a persistent legend (§4.1) |
| Core actions ≤ 3 clicks | Each action is one control that performs the transition and swaps the result back in place — no extra confirm round-trip (§4.3) |
| Grid usable on laptops | Frozen name column + horizontal day scroll (§4.5) |
| **Performance** — grid < 2s | Reads served by the `employee_day_status` read model as a single indexed query, rendered as lightweight HTML server-side (§2.5, §4.3); materialize the view if ever needed |
| Draft gen < 10–30s | Greedy engine runs in milliseconds at 31×50, leaving large headroom; heavy work can also run on the worker (§3.5.2, §1.3) |
| **Reliability** — no Green+Red same day | Precedence/vacate rule + service check + DB trigger backstop (§2.4.3, §2.6) |
| Hard constraints enforced | Exclusion constraints + scheduler honours blocked days by construction (§2.4.2, §3.5.2) |
| No lost updates | Optimistic `version` on Schedule/Shift; transactional commands; `FOR UPDATE` on coverage approval (§2.4.4, §3.7) |
| **Security** — RBAC + ownership | Guard checks role then ownership at the edge; all queries scoped by `store_id` (§3.9) |
| In transit / at rest | HTTPS at the proxy; managed Postgres encryption-at-rest; Argon2/bcrypt password hashing (§1.7, §1.6) |
| **Auditability** — key actions logged | Append-only `audit_log` written *in-transaction* on approvals, finalisation, sick creation, coverage decision (§2.3, §3.2.8) |
| **Maintainability** — modular rules | Bounded-context modules; domain rules in a framework-free domain layer; per-store `SchedulerConfig` (§1.5, §3.1) |
| Replaceable scheduler | `SchedulingEnginePort`; greedy now, CP-SAT later, zero changes elsewhere (§3.5) |
| **Notification quality** — targeted & deduped | Recipients = eligibility set (Yellow only); `UNIQUE(dedup_key)`; context-rich payload; outbox + retry (§3.6) |
| **Accessibility** — not colour alone; keyboard | the day-cell fragment renders colour + icon + label + `aria-label`; arrow-key grid navigation (small JS helper); tokenised colours for high-contrast (§4.4) |

---

# Part 7 — Suggested implementation roadmap

The phases are ordered by **data dependency**: each one produces the state the next one consumes. Resist the temptation to start with the exciting scheduler — it needs availability, holidays, and targets to already exist, and it needs the read model and grid to make its output visible.

**Phase 0 — Foundations (the skeleton that everything hangs on).**
Repo + one-image/two-mode deployment; PostgreSQL with Flyway; the empty module scaffolding (§3.1) with Spring Modulith verification; IAM (login/logout, roles, the Spring Security guard); Store, EmployeeProfile, SchedulerConfig CRUD; the `employee_day_status` **view** and the **read-only** weekly grid page + day-cell fragment (with full accessibility from day one — retrofitting it is painful). *Done when* a manager can log in and see an (empty) colour-correct grid for their store.

**Phase 1 — Availability.** `AvailabilityEditor` (draft → submit), `ApprovalQueue` for availability, approval → 🟥 with the uniqueness/precedence rules. *Done when* approved unavailability paints Red on the grid via the read model — proving the read-model pipeline end to end on the simplest status.

**Phase 2 — Holiday.** `HolidayPlanner` with the live 33/14 meter, the annual-aggregate and consecutive-block validation, the overlap exclusion constraint, approval → 🟦 global blocks. *Done when* approved holiday paints Blue across future months.

**Phase 3 — Scheduling.** `StaffingTargets` UI (UC5); the `SchedulingEnginePort` + greedy implementation; `GenerateDraft` persisting DRAFT shifts; the gaps/deviations panel; `ShiftTimeEditor` + atomic `Publish`; the Draft/Published visual split. *Done when* a manager generates a constraint-respecting draft, finalises times, and publishes — and Green appears for everyone.

**Phase 4 — Sick & Coverage + Notifications.** `ReportSick` → 🟪 + vacate-to-OPEN; the eligibility query; the outbox + worker + email/in-app adapter; `OpenShiftBoard` (Volunteer) and `CoverageReview` (approve under lock). *Done when* a sick report emails only the Yellow pool, a volunteer can be approved race-free, and the shift turns Green again.

**Phase 5 — Harden.** Audit coverage on all four event classes verified; accessibility & keyboard-nav pass; load-test the grid and **materialize the read model only if** the 2s budget is at risk; backups/retention; dead-letter monitoring. *Done when* the NFR matrix in Part 6 is green across the board.

**Cross-cutting from the start (do not defer):** auditing, the RBAC guard, and the colour-redundancy in the day-cell fragment. These are cheap to build in and expensive to bolt on.

---

# Appendix — Decision log (one screen)

| # | Decision | Choice | Primary reason | Main alternative rejected |
|---|---|---|---|---|
| 1 | Architecture style | Modular monolith, hexagonal core | Small scale + strong consistency + replaceable scheduler | Microservices (needless distributed-systems tax) |
| 2 | Database | PostgreSQL | `daterange`/exclusion constraints & ACID = integrity for free | MongoDB (weak multi-doc txns, no range constraints) |
| 3 | Backend | **Java + Spring Boot 3** | Reliability NFRs become annotations (`@Version`, `@Transactional`); Modulith enforces boundaries; chosen learning goal | NestJS/TS (no type-share need; not the learning target) |
| 4 | Frontend | **Thymeleaf + HTMX** (+ Alpine.js) | Stay in Spring while learning; fragment-swap fits the grid's "act → repaint" pattern; no JS app/build | React SPA (more transferable but splits focus from the Spring goal) |
| 5 | "Yellow" state | Computed, never stored | Makes "no implicit availability" literally true | A stored status flag (staleness bugs) |
| 6 | Effective colour | One read-model view (CQRS-lite) | Single source for grid + eligibility; one place for precedence | Re-joining 4 tables in each consumer (drift) |
| 7 | Open shift | A *status* on Shift, not a new table | Conversion preserves identity/history | Separate OpenShift table (splits one concept) |
| 8 | Hours vs days | Nominal shift length bridges them | Engine plans days; manager sets exact times later | Forcing times into the generator (over-rigid) |
| 9 | Scheduler | Greedy behind a port; CP-SAT upgrade path | Simple, explainable, fast; swappable | Solver first (premature complexity) |
| 10 | Cross-table exclusivity | Service check + trigger backstop | User-friendly errors + unbreakable floor | Trigger only (no vacate logic / poor UX) |
| 11 | Lost-update prevention | Optimistic `version`; lock only for coverage | Cheap; surfaces conflicts only when real | Pessimistic locks everywhere (overkill) |
| 12 | Notifications | Transactional outbox + worker + `UNIQUE(dedup_key)` | Durable, targeted, deduped; open shift survives failure | Synchronous send (rolls back real state) |
| 13 | Audit | Append-only, in-transaction with the action | Trustworthy for disputes; can't drift | Best-effort async logging (can be lost) |

---

*End of design. Build Phase 0 first; let the read model and the grid prove themselves before the scheduler arrives.*
