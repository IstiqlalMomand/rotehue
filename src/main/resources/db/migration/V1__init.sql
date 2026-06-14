/*
 * RotaHue — V1: core schema.
 *
 * Creates the 14 tables of the domain model (HLD §2.2) together with the
 * uniqueness and CHECK constraints that make illegal states unrepresentable
 * (§2.4.1). The philosophy (§2.4) is to push every invariant to the lowest layer
 * that can hold it — the database first. Two structural decisions echoed here:
 *
 *   • "Yellow" (not scheduled) is never stored: it is the ABSENCE of a blocking
 *     row, so there is no neutral-state table (§2.1). The read model (V3) makes
 *     that concrete.
 *   • Enums are stored as varchar + CHECK rather than native PG enum types, so
 *     they map cleanly to JPA @Enumerated(STRING) and evolve without ALTER TYPE.
 */

-- gen_random_uuid() (used for PK defaults) and crypt()/gen_salt() (used by the dev
-- seed) are core in PostgreSQL 13+, but pgcrypto is created explicitly so the schema
-- also works on older servers.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- =====================================================================
-- Store & Staffing (HLD §3.2.2)
-- =====================================================================

CREATE TABLE store (
    id       uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name     varchar(120) NOT NULL,
    timezone varchar(64)  NOT NULL   -- IANA zone, e.g. 'Europe/Madrid'; one zone per store (§1.6)
);

-- The application user. Named app_user because USER is a reserved word in
-- PostgreSQL; HLD models this as the USER entity.
CREATE TABLE app_user (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id      uuid NOT NULL REFERENCES store(id),
    email         varchar(255) NOT NULL UNIQUE,
    password_hash varchar(255) NOT NULL,        -- BCrypt/Argon2 hash, never plaintext (§1.6)
    role          varchar(16)  NOT NULL CHECK (role IN ('MANAGER', 'EMPLOYEE')),
    full_name     varchar(160) NOT NULL,
    active        boolean      NOT NULL DEFAULT true
);
CREATE INDEX idx_app_user_store ON app_user (store_id);

-- One-to-one extension of app_user for employees (managers carry no contract).
CREATE TABLE employee_profile (
    user_id                uuid PRIMARY KEY REFERENCES app_user(id),
    monthly_contract_hours integer NOT NULL CHECK (monthly_contract_hours > 0)  -- e.g. 60/85/120/140
);

-- Exactly one typed scheduler configuration per store (§2.3, §3.2.2). Defaults
-- mirror the Staffing screen in the UI prototype.
CREATE TABLE scheduler_config (
    store_id                     uuid PRIMARY KEY REFERENCES store(id),
    nominal_shift_hours          numeric(4,2) NOT NULL DEFAULT 8  CHECK (nominal_shift_hours > 0),  -- the hours↔days bridge (§3.5.3)
    min_shift_hours              numeric(4,2) NOT NULL DEFAULT 4  CHECK (min_shift_hours > 0),
    max_shift_hours              numeric(4,2) NOT NULL DEFAULT 10 CHECK (max_shift_hours > 0),
    fairness_tolerance_pct       numeric(5,2) NOT NULL DEFAULT 10 CHECK (fairness_tolerance_pct >= 0),  -- ±% deviation from contract
    max_holiday_days_per_year    integer NOT NULL DEFAULT 33 CHECK (max_holiday_days_per_year > 0),     -- UC3 limit
    max_consecutive_holiday_days integer NOT NULL DEFAULT 14 CHECK (max_consecutive_holiday_days > 0),  -- UC3 limit
    holiday_counts_calendar_days boolean NOT NULL DEFAULT true,  -- policy toggle for the ambiguous "33 days" rule (§2.3)
    CONSTRAINT shift_hours_ordered CHECK (min_shift_hours <= nominal_shift_hours
                                          AND nominal_shift_hours <= max_shift_hours),
    CONSTRAINT consecutive_within_annual CHECK (max_consecutive_holiday_days <= max_holiday_days_per_year)
);

-- Daily staffing targets: a weekday pattern plus optional one-off date overrides (UC5).
CREATE TABLE staffing_target (
    id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id           uuid NOT NULL REFERENCES store(id),
    scope              varchar(16) NOT NULL CHECK (scope IN ('WEEKDAY_PATTERN', 'DATE_OVERRIDE')),
    day_of_week        integer CHECK (day_of_week BETWEEN 0 AND 6),  -- 0=Monday..6=Sunday (= java.time DayOfWeek.getValue() - 1)
    specific_date      date,
    required_headcount integer NOT NULL CHECK (required_headcount >= 0),  -- UC5 ext 4a: non-negative
    -- A row is EITHER a weekday pattern OR a date override, never both — keeps
    -- "weekday pattern + overrides resolve to one effective headcount/day" clean (§3.2.2).
    CONSTRAINT staffing_target_shape CHECK (
        (scope = 'WEEKDAY_PATTERN' AND day_of_week IS NOT NULL AND specific_date IS NULL)
        OR (scope = 'DATE_OVERRIDE' AND specific_date IS NOT NULL AND day_of_week IS NULL)
    )
);
-- At most one pattern per weekday, and one override per date, per store.
CREATE UNIQUE INDEX uq_staffing_pattern ON staffing_target (store_id, day_of_week) WHERE scope = 'WEEKDAY_PATTERN';
CREATE UNIQUE INDEX uq_staffing_override ON staffing_target (store_id, specific_date) WHERE scope = 'DATE_OVERRIDE';

-- =====================================================================
-- Availability → 🟥 Red (HLD §3.2.3)
-- =====================================================================

CREATE TABLE availability_submission (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id  uuid NOT NULL REFERENCES app_user(id),
    period_month date NOT NULL,   -- first day of the target month
    status       varchar(16) NOT NULL DEFAULT 'DRAFT'
                 CHECK (status IN ('DRAFT', 'PENDING', 'APPROVED', 'REJECTED')),
    decided_by   uuid REFERENCES app_user(id),
    submitted_at timestamptz,
    decided_at   timestamptz,
    -- One submission per employee per month; re-submission edits the draft (§2.4.1).
    CONSTRAINT uq_submission_per_month UNIQUE (employee_id, period_month),
    CONSTRAINT submission_month_first_day CHECK (EXTRACT(DAY FROM period_month) = 1)
);
CREATE INDEX idx_submission_employee ON availability_submission (employee_id);
CREATE INDEX idx_submission_status ON availability_submission (status);

-- Each Red day is a first-class, indexed row (not a JSON array on the submission)
-- so the read model and scheduler can look it up fast (§2.3).
CREATE TABLE unavailable_day (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    submission_id uuid NOT NULL REFERENCES availability_submission(id) ON DELETE CASCADE,
    day           date NOT NULL,
    CONSTRAINT uq_unavailable_day UNIQUE (submission_id, day)  -- §2.4.1
);
CREATE INDEX idx_unavailable_day_day ON unavailable_day (day);

-- =====================================================================
-- Holiday → 🟦 Blue (HLD §3.2.4)
-- =====================================================================

CREATE TABLE holiday_request (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id  uuid NOT NULL REFERENCES app_user(id),
    year         integer NOT NULL,
    -- One contiguous block as a half-open [start, end) daterange (Postgres canonical
    -- form). The last holiday day is upper(period) - 1 (see the V3 read-model view).
    period       daterange NOT NULL,
    status       varchar(16) NOT NULL DEFAULT 'DRAFT'
                 CHECK (status IN ('DRAFT', 'PENDING', 'APPROVED', 'REJECTED')),
    decided_by   uuid REFERENCES app_user(id),
    submitted_at timestamptz,
    decided_at   timestamptz,
    CONSTRAINT holiday_period_nonempty CHECK (NOT isempty(period))
);
CREATE INDEX idx_holiday_employee ON holiday_request (employee_id);
CREATE INDEX idx_holiday_status ON holiday_request (status);
-- The overlap exclusion constraint is added in V2 (it needs the btree_gist extension).

-- =====================================================================
-- Scheduling → 🟩 Green (HLD §3.2.5)
-- =====================================================================

CREATE TABLE schedule (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id     uuid NOT NULL REFERENCES store(id),
    period_month date NOT NULL,
    status       varchar(16) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PUBLISHED')),
    version      integer NOT NULL DEFAULT 0,   -- optimistic lock — "no lost updates" (§2.4.4)
    generated_at timestamptz,
    published_at timestamptz,
    CONSTRAINT uq_schedule_per_month UNIQUE (store_id, period_month),  -- §2.4.1
    CONSTRAINT schedule_month_first_day CHECK (EXTRACT(DAY FROM period_month) = 1)
);

-- A shift is the single unit of assignment; "open shift" is a STATUS, not a separate
-- table — conversion (PUBLISHED → OPEN) preserves the row's identity and history (§2.3).
CREATE TABLE shift (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    schedule_id          uuid NOT NULL REFERENCES schedule(id) ON DELETE CASCADE,
    employee_id          uuid REFERENCES app_user(id),   -- NULL while OPEN (vacated)
    day                  date NOT NULL,
    start_time           time,           -- NULL until the manager finalises times (§3.5.3)
    end_time             time,
    planned_hours        numeric(5,2),   -- nominal until exact times are set
    status               varchar(16) NOT NULL DEFAULT 'DRAFT'
                         CHECK (status IN ('DRAFT', 'PUBLISHED', 'OPEN', 'FILLED', 'CANCELLED')),
    original_employee_id uuid REFERENCES app_user(id),   -- who vacated; for audit + "don't re-offer to the sick person"
    version              integer NOT NULL DEFAULT 0,
    -- No double-booking: one shift per employee per day in a schedule (§2.4.1).
    -- NULL employee_id values are distinct, so multiple OPEN shifts per day are allowed.
    CONSTRAINT uq_shift_employee_day UNIQUE (schedule_id, employee_id, day),
    -- An OPEN shift has no assignee; assigned states must have one (§2.6 state machine).
    CONSTRAINT shift_assignee_matches_status CHECK (
        (status = 'OPEN' AND employee_id IS NULL)
        OR (status IN ('DRAFT', 'PUBLISHED', 'FILLED') AND employee_id IS NOT NULL)
        OR (status = 'CANCELLED')
    ),
    -- Times are set together and end after start (retail shifts do not cross midnight).
    CONSTRAINT shift_times_paired CHECK ((start_time IS NULL) = (end_time IS NULL)),
    CONSTRAINT shift_times_ordered CHECK (start_time IS NULL OR end_time > start_time)
);
CREATE INDEX idx_shift_schedule ON shift (schedule_id);
-- Powers the read-model GREEN branch and the coverage eligibility query (§2.5).
CREATE INDEX idx_shift_employee_day ON shift (employee_id, day) WHERE employee_id IS NOT NULL;
-- Powers the open-shifts board (§3.2.6).
CREATE INDEX idx_shift_day_status ON shift (day, status);

-- =====================================================================
-- Sick & Coverage → 🟪 Purple (HLD §3.2.6)
-- =====================================================================

CREATE TABLE sick_leave (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id uuid NOT NULL REFERENCES app_user(id),
    period      daterange NOT NULL,
    reported_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT sick_period_nonempty CHECK (NOT isempty(period))
);
CREATE INDEX idx_sick_employee ON sick_leave (employee_id);
-- The overlap exclusion constraint is added in V2.

CREATE TABLE coverage_volunteer (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    shift_id    uuid NOT NULL REFERENCES shift(id) ON DELETE CASCADE,
    employee_id uuid NOT NULL REFERENCES app_user(id),
    status      varchar(16) NOT NULL DEFAULT 'APPLIED'
                CHECK (status IN ('APPLIED', 'SELECTED', 'NOT_SELECTED', 'WITHDRAWN')),
    applied_at  timestamptz NOT NULL DEFAULT now(),
    decided_at  timestamptz,
    CONSTRAINT uq_volunteer_per_shift UNIQUE (shift_id, employee_id)  -- no duplicate volunteering (UC10, §2.4.1)
);
CREATE INDEX idx_volunteer_shift ON coverage_volunteer (shift_id);

-- =====================================================================
-- Notifications (HLD §3.6)
-- =====================================================================

CREATE TABLE notification (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient_id     uuid NOT NULL REFERENCES app_user(id),
    -- type is an open vocabulary (HLD lists "..."), so it is intentionally NOT
    -- CHECK-constrained; channel and status are closed sets.
    type             varchar(48) NOT NULL,
    channel          varchar(16) NOT NULL CHECK (channel IN ('EMAIL', 'IN_APP')),
    related_shift_id uuid REFERENCES shift(id),
    -- A deterministic key (e.g. 'coverage:{shiftId}:{recipientId}') makes a duplicate
    -- send a database-level impossibility (§2.3, §3.6).
    dedup_key        varchar(255) NOT NULL UNIQUE,
    payload          jsonb NOT NULL,   -- date, time, store, how-to-volunteer (NFR 7)
    status           varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    attempts         integer NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now(),
    sent_at          timestamptz
);
-- The outbox worker polls PENDING rows oldest-first (§3.6).
CREATE INDEX idx_notification_pending ON notification (status, created_at) WHERE status = 'PENDING';

-- =====================================================================
-- Audit (HLD §2.3, §3.2.8)
-- =====================================================================

-- Append-only by convention: the service layer issues only INSERTs, in the SAME
-- transaction as the action being recorded, so the log can never drift (§2.3).
CREATE TABLE audit_log (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id    uuid REFERENCES app_user(id),   -- NULL = system actor (e.g. auto open-shift creation, §3.4)
    action      varchar(64) NOT NULL,           -- e.g. 'AVAILABILITY_APPROVED'
    entity_type varchar(64) NOT NULL,
    entity_id   uuid NOT NULL,
    details     jsonb NOT NULL DEFAULT '{}'::jsonb,  -- before/after snapshot
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_entity ON audit_log (entity_type, entity_id);
CREATE INDEX idx_audit_actor ON audit_log (actor_id);
