/*
 * RotaHue — repeatable DEV seed (NEVER applied in production).
 *
 * Loaded only when the 'dev' Spring profile is active: application-dev.properties
 * adds classpath:db/seed to spring.flyway.locations, whereas the default and
 * production profiles run the schema migrations alone — so this demo "Maple St."
 * data can never reach a real database.
 *
 * It is a REPEATABLE migration (R__ prefix) so it always runs AFTER the versioned
 * schema and never collides with future V… versions, and it is fully idempotent
 * (fixed UUIDs + ON CONFLICT DO NOTHING) so re-runs are safe.
 *
 * Mirrors the staff in the UI prototype. Demo login password for every account is
 * "demo1234" — hashed here with pgcrypto's bcrypt, which Spring Security's
 * BCryptPasswordEncoder verifies directly.
 */

-- Store + its scheduler config (defaults match the Staffing screen in the prototype).
INSERT INTO store (id, name, timezone) VALUES
    ('11111111-1111-1111-1111-111111111111', 'Maple St. Store', 'Europe/Madrid')
ON CONFLICT (id) DO NOTHING;

INSERT INTO scheduler_config (store_id, nominal_shift_hours, min_shift_hours, max_shift_hours,
                              fairness_tolerance_pct, max_holiday_days_per_year,
                              max_consecutive_holiday_days, holiday_counts_calendar_days) VALUES
    ('11111111-1111-1111-1111-111111111111', 8, 4, 10, 10, 33, 14, true)
ON CONFLICT (store_id) DO NOTHING;

-- Manager + employees. Password = 'demo1234' for all (bcrypt, strength 10).
INSERT INTO app_user (id, store_id, email, password_hash, role, full_name, active) VALUES
    ('22222222-2222-2222-2222-222222222222', '11111111-1111-1111-1111-111111111111', 'jordan@maple.example', crypt('demo1234', gen_salt('bf', 10)), 'MANAGER',  'Jordan Diaz', true),
    ('33333333-3333-3333-3333-333333333333', '11111111-1111-1111-1111-111111111111', 'alex@maple.example',   crypt('demo1234', gen_salt('bf', 10)), 'EMPLOYEE', 'Alex Rivera', true),
    ('44444444-4444-4444-4444-444444444444', '11111111-1111-1111-1111-111111111111', 'priya@maple.example',  crypt('demo1234', gen_salt('bf', 10)), 'EMPLOYEE', 'Priya Shah',  true),
    ('55555555-5555-5555-5555-555555555555', '11111111-1111-1111-1111-111111111111', 'marcus@maple.example', crypt('demo1234', gen_salt('bf', 10)), 'EMPLOYEE', 'Marcus Lee',  true),
    ('66666666-6666-6666-6666-666666666666', '11111111-1111-1111-1111-111111111111', 'dana@maple.example',   crypt('demo1234', gen_salt('bf', 10)), 'EMPLOYEE', 'Dana Okoro',  true),
    ('77777777-7777-7777-7777-777777777777', '11111111-1111-1111-1111-111111111111', 'sam@maple.example',    crypt('demo1234', gen_salt('bf', 10)), 'EMPLOYEE', 'Sam Bauer',   true),
    ('88888888-8888-8888-8888-888888888888', '11111111-1111-1111-1111-111111111111', 'casey@maple.example',  crypt('demo1234', gen_salt('bf', 10)), 'ASSISTANT_MANAGER', 'Casey Brooks', true)
ON CONFLICT (id) DO NOTHING;

INSERT INTO employee_profile (user_id, monthly_contract_hours) VALUES
    ('33333333-3333-3333-3333-333333333333', 120),
    ('44444444-4444-4444-4444-444444444444', 85),
    ('55555555-5555-5555-5555-555555555555', 140),
    ('66666666-6666-6666-6666-666666666666', 60),
    ('77777777-7777-7777-7777-777777777777', 85)
ON CONFLICT (user_id) DO NOTHING;

-- Schedulable opt-in (Part A): the demo employees work shifts; the manager and the assistant
-- manager are admin-only by default (a manager can opt them in from the People screen, Step 4).
UPDATE app_user SET schedulable = true
WHERE store_id = '11111111-1111-1111-1111-111111111111' AND role = 'EMPLOYEE';

-- Weekly headcount pattern (0=Mon..6=Sun): Mon 4, Tue 4, Wed 5, Thu 5, Fri 6, Sat 6, Sun 5.
INSERT INTO staffing_target (id, store_id, scope, day_of_week, required_headcount) VALUES
    ('a1000000-0000-0000-0000-000000000000', '11111111-1111-1111-1111-111111111111', 'WEEKDAY_PATTERN', 0, 4),
    ('a1000000-0000-0000-0000-000000000001', '11111111-1111-1111-1111-111111111111', 'WEEKDAY_PATTERN', 1, 4),
    ('a1000000-0000-0000-0000-000000000002', '11111111-1111-1111-1111-111111111111', 'WEEKDAY_PATTERN', 2, 5),
    ('a1000000-0000-0000-0000-000000000003', '11111111-1111-1111-1111-111111111111', 'WEEKDAY_PATTERN', 3, 5),
    ('a1000000-0000-0000-0000-000000000004', '11111111-1111-1111-1111-111111111111', 'WEEKDAY_PATTERN', 4, 6),
    ('a1000000-0000-0000-0000-000000000005', '11111111-1111-1111-1111-111111111111', 'WEEKDAY_PATTERN', 5, 6),
    ('a1000000-0000-0000-0000-000000000006', '11111111-1111-1111-1111-111111111111', 'WEEKDAY_PATTERN', 6, 5)
ON CONFLICT (id) DO NOTHING;

-- One-off date overrides (summer sale) — take precedence over the weekday pattern.
INSERT INTO staffing_target (id, store_id, scope, specific_date, required_headcount) VALUES
    ('a2000000-0000-0000-0000-000000000000', '11111111-1111-1111-1111-111111111111', 'DATE_OVERRIDE', DATE '2026-06-20', 7),
    ('a2000000-0000-0000-0000-000000000001', '11111111-1111-1111-1111-111111111111', 'DATE_OVERRIDE', DATE '2026-06-21', 7)
ON CONFLICT (id) DO NOTHING;
