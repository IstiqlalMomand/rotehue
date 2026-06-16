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

-- =====================================================================
-- DEMO ACTIVITY — so every screen is populated on a fresh start instead of
-- empty. All dates are computed from CURRENT_DATE, so the data always lands
-- in "this week"/"this month" no matter when the app is run. Idempotent
-- (fixed or deterministic ids + ON CONFLICT DO NOTHING). Time-off rows are
-- inserted AFTER the shifts, and never collide with a working day, so the
-- shift-assignment guard (enforce_shift_not_blocked) never trips on reload.
-- =====================================================================

-- A schedule for the current month, already published (live to staff).
INSERT INTO schedule (id, store_id, period_month, status, generated_at, published_at, sent_to_grid_at)
VALUES ('dd000000-0000-0000-0000-000000000001', '11111111-1111-1111-1111-111111111111',
        date_trunc('month', CURRENT_DATE)::date, 'PUBLISHED', now(), now(), now())
ON CONFLICT DO NOTHING;

-- This week's shifts (Monday-anchored): most PUBLISHED (live), two DRAFT (the weekend) so the
-- manager grid shows the Live/Draft distinction. Deterministic md5 ids keep this idempotent.
INSERT INTO shift (id, schedule_id, employee_id, day, start_time, end_time, planned_hours, status)
SELECT md5('demo-shift-' || v.emp || '-' || (w.mon + v.off))::uuid,
       (SELECT id FROM schedule WHERE store_id = '11111111-1111-1111-1111-111111111111'
                                  AND period_month = date_trunc('month', CURRENT_DATE)::date),
       v.emp::uuid, (w.mon + v.off),
       v.st::time, v.et::time,
       (EXTRACT(EPOCH FROM (v.et::time - v.st::time)) / 3600)::numeric(5,2), v.status
FROM (SELECT date_trunc('week', CURRENT_DATE)::date AS mon) w,
     (VALUES
        ('33333333-3333-3333-3333-333333333333', 0, '09:00', '17:00', 'PUBLISHED'),
        ('44444444-4444-4444-4444-444444444444', 0, '12:00', '20:00', 'PUBLISHED'),
        ('55555555-5555-5555-5555-555555555555', 0, '09:00', '17:00', 'PUBLISHED'),
        ('33333333-3333-3333-3333-333333333333', 1, '09:00', '17:00', 'PUBLISHED'),
        ('55555555-5555-5555-5555-555555555555', 1, '12:00', '20:00', 'PUBLISHED'),
        ('66666666-6666-6666-6666-666666666666', 1, '10:00', '14:00', 'PUBLISHED'),
        ('44444444-4444-4444-4444-444444444444', 2, '09:00', '17:00', 'PUBLISHED'),
        ('55555555-5555-5555-5555-555555555555', 2, '09:00', '17:00', 'PUBLISHED'),
        ('33333333-3333-3333-3333-333333333333', 3, '12:00', '20:00', 'PUBLISHED'),
        ('66666666-6666-6666-6666-666666666666', 3, '10:00', '14:00', 'PUBLISHED'),
        ('77777777-7777-7777-7777-777777777777', 3, '09:00', '17:00', 'PUBLISHED'),
        ('44444444-4444-4444-4444-444444444444', 4, '09:00', '17:00', 'PUBLISHED'),
        ('55555555-5555-5555-5555-555555555555', 4, '12:00', '20:00', 'PUBLISHED'),
        ('33333333-3333-3333-3333-333333333333', 4, '09:00', '17:00', 'PUBLISHED'),
        ('33333333-3333-3333-3333-333333333333', 5, '09:00', '17:00', 'DRAFT'),
        ('55555555-5555-5555-5555-555555555555', 6, '12:00', '20:00', 'DRAFT')
     ) AS v(emp, off, st, et, status)
ON CONFLICT DO NOTHING;

-- An OPEN shift (Sam is out on Wednesday) awaiting coverage, with Dana volunteering — so the
-- Coverage approvals tab and the Open shifts board both have something to act on.
INSERT INTO shift (id, schedule_id, employee_id, day, start_time, end_time, planned_hours, status, original_employee_id)
SELECT 'ee000000-0000-0000-0000-000000000002',
       (SELECT id FROM schedule WHERE store_id = '11111111-1111-1111-1111-111111111111'
                                  AND period_month = date_trunc('month', CURRENT_DATE)::date),
       NULL, (date_trunc('week', CURRENT_DATE)::date + 2), '09:00'::time, '17:00'::time, 8.00, 'OPEN',
       '77777777-7777-7777-7777-777777777777'
ON CONFLICT DO NOTHING;

INSERT INTO coverage_volunteer (id, shift_id, employee_id, status)
VALUES ('cc000000-0000-0000-0000-000000000001', 'ee000000-0000-0000-0000-000000000002',
        '66666666-6666-6666-6666-666666666666', 'APPLIED')
ON CONFLICT DO NOTHING;

-- One pending item in each approval queue ------------------------------------------------------
-- Sick: Sam reported sick next week — PENDING (effect already live; awaiting the mandatory review).
INSERT INTO sick_leave (id, employee_id, period, status)
VALUES ('aa000000-0000-0000-0000-000000000001', '77777777-7777-7777-7777-777777777777',
        daterange((CURRENT_DATE + 8), (CURRENT_DATE + 10)), 'PENDING')
ON CONFLICT DO NOTHING;

-- Availability: Priya submitted next month's unavailability — PENDING.
INSERT INTO availability_submission (id, employee_id, period_month, status, submitted_at)
VALUES ('bb000000-0000-0000-0000-000000000001', '44444444-4444-4444-4444-444444444444',
        date_trunc('month', CURRENT_DATE + INTERVAL '1 month')::date, 'PENDING', now())
ON CONFLICT DO NOTHING;
INSERT INTO unavailable_day (id, submission_id, day) VALUES
    ('b0000000-0000-0000-0000-000000000001', 'bb000000-0000-0000-0000-000000000001',
     date_trunc('month', CURRENT_DATE + INTERVAL '1 month')::date + 9),
    ('b0000000-0000-0000-0000-000000000002', 'bb000000-0000-0000-0000-000000000001',
     date_trunc('month', CURRENT_DATE + INTERVAL '1 month')::date + 10)
ON CONFLICT DO NOTHING;

-- Holiday: Dana requested a few days off — PENDING. Seeded directly (the November request-window
-- guard lives in the service, not the schema), so the Holiday approvals tab has an item to act on.
INSERT INTO holiday_request (id, employee_id, year, period, status, submitted_at)
VALUES ('ff000000-0000-0000-0000-000000000001', '66666666-6666-6666-6666-666666666666',
        EXTRACT(year FROM (CURRENT_DATE + 20))::int,
        daterange((CURRENT_DATE + 20), (CURRENT_DATE + 25)), 'PENDING', now())
ON CONFLICT DO NOTHING;
