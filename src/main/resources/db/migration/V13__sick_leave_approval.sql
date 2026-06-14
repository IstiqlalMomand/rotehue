/*
 * RotaHue — V13: sick-leave approval workflow (Option B — immediate effect + mandatory review).
 *
 * Reported sick leave now enters a review workflow like availability/holiday, but — unlike them —
 * it takes effect IMMEDIATELY on report (🟪, shift vacation, coverage) so emergency cover is never
 * delayed; a manager/assistant then confirms or rejects. The implicit ACTIVE/CANCELLED model is
 * replaced by an explicit lifecycle:
 *   • PENDING   — reported, effect live, awaiting review;
 *   • APPROVED  — confirmed, effect stays;
 *   • REJECTED  — manager rejected; effect reversed via the sick-undo revert rules;
 *   • CANCELLED — corrected/undone by the employee or a manager.
 *
 * "Effective" (shows 🟪, blocks overlaps, drives the shift guard) = {PENDING, APPROVED}. The three
 * places that derive "effective sick" — the overlap constraint, the read-model view, and the
 * assignment trigger — are updated together so the display and the enforcement can never diverge.
 * Existing ACTIVE rows are grandfathered to APPROVED (they were effective and were never reviewed,
 * so we treat them as already-confirmed rather than flooding the review queue).
 */

-- 1. Decision metadata (who reviewed, when) — like availability/holiday.
ALTER TABLE sick_leave ADD COLUMN decided_by uuid REFERENCES app_user(id);
ALTER TABLE sick_leave ADD COLUMN decided_at timestamptz;

-- 2. Swap the status CHECK (V11's ACTIVE/CANCELLED → the four-state lifecycle). Find the existing
--    check by definition so the drop is robust regardless of its auto-generated name.
DO $$
DECLARE status_check text;
BEGIN
    SELECT con.conname INTO status_check
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    WHERE rel.relname = 'sick_leave' AND con.contype = 'c'
      AND pg_get_constraintdef(con.oid) ILIKE '%status%';
    IF status_check IS NOT NULL THEN
        EXECUTE format('ALTER TABLE sick_leave DROP CONSTRAINT %I', status_check);
    END IF;
END $$;

-- 3. Grandfather existing effective leave, then re-state the default + CHECK.
UPDATE sick_leave SET status = 'APPROVED' WHERE status = 'ACTIVE';
ALTER TABLE sick_leave ALTER COLUMN status SET DEFAULT 'PENDING';
ALTER TABLE sick_leave ADD CONSTRAINT sick_leave_status_check
    CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'));

-- 4. Overlap constraint: only EFFECTIVE leave blocks a new overlapping report (Part 1 invariant).
ALTER TABLE sick_leave DROP CONSTRAINT no_overlapping_sick;
ALTER TABLE sick_leave
    ADD CONSTRAINT no_overlapping_sick
    EXCLUDE USING gist (employee_id WITH =, period WITH &&)
    WHERE (status IN ('PENDING', 'APPROVED'));

-- 5. Read model: 🟪 only for effective leave.
CREATE OR REPLACE VIEW employee_day_status AS
SELECT sl.employee_id,
       d::date              AS day,
       'PURPLE'::varchar(8) AS status,
       1                    AS precedence,
       NULL::uuid           AS shift_id,
       NULL::time           AS start_time,
       NULL::time           AS end_time
FROM sick_leave sl,
     LATERAL generate_series(lower(sl.period), upper(sl.period) - 1, interval '1 day') d
WHERE sl.status IN ('PENDING', 'APPROVED')
UNION ALL
SELECT hr.employee_id, d::date, 'BLUE', 2, NULL::uuid, NULL::time, NULL::time
FROM holiday_request hr,
     LATERAL generate_series(lower(hr.period), upper(hr.period) - 1, interval '1 day') d
WHERE hr.status = 'APPROVED'
UNION ALL
SELECT s.employee_id, u.day, 'RED', 3, NULL::uuid, NULL::time, NULL::time
FROM availability_submission s
JOIN unavailable_day u ON u.submission_id = s.id
WHERE s.status = 'APPROVED'
UNION ALL
SELECT sh.employee_id, sh.day, 'GREEN', 4, sh.id, sh.start_time, sh.end_time
FROM shift sh
WHERE sh.employee_id IS NOT NULL
  AND sh.status IN ('DRAFT', 'PUBLISHED', 'FILLED');

-- 6. Assignment guard: the 🟪 floor now keys off the same effective set (full body re-stated; only
--    the sick check changes — store-closed, holiday and unavailability are unchanged).
CREATE OR REPLACE FUNCTION enforce_shift_not_blocked() RETURNS trigger AS $$
BEGIN
    IF NEW.employee_id IS NULL THEN
        RETURN NEW;
    END IF;

    IF EXISTS (
        SELECT 1 FROM store_closure sc
        WHERE sc.store_id = (SELECT store_id FROM schedule WHERE id = NEW.schedule_id)
          AND (
              (sc.scope = 'DATE_OVERRIDE'   AND sc.specific_date = NEW.day)
              OR (sc.scope = 'WEEKDAY_PATTERN' AND sc.day_of_week = EXTRACT(ISODOW FROM NEW.day)::int - 1)
          )
    ) THEN
        RAISE EXCEPTION 'shift_blocked_store_closed: the store is closed on %', NEW.day
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    -- 🟪 EFFECTIVE sick leave (PENDING or APPROVED) covering this day?
    IF EXISTS (SELECT 1 FROM sick_leave sl
               WHERE sl.employee_id = NEW.employee_id
                 AND sl.status IN ('PENDING', 'APPROVED')
                 AND sl.period @> NEW.day) THEN
        RAISE EXCEPTION 'shift_blocked_sick: employee % is sick (PURPLE) on %', NEW.employee_id, NEW.day
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    IF EXISTS (SELECT 1 FROM holiday_request hr
               WHERE hr.employee_id = NEW.employee_id
                 AND hr.status = 'APPROVED'
                 AND hr.period @> NEW.day) THEN
        RAISE EXCEPTION 'shift_blocked_holiday: employee % is on approved holiday (BLUE) on %', NEW.employee_id, NEW.day
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    IF EXISTS (SELECT 1 FROM availability_submission s
               JOIN unavailable_day u ON u.submission_id = s.id
               WHERE s.employee_id = NEW.employee_id
                 AND s.status = 'APPROVED'
                 AND u.day = NEW.day) THEN
        RAISE EXCEPTION 'shift_blocked_unavailable: employee % is unavailable (RED) on %', NEW.employee_id, NEW.day
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
