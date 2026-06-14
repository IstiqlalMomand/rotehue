/*
 * RotaHue — V7: extend the shift-assignment guard with store closures (Feature 2).
 *
 * Re-creates enforce_shift_not_blocked() (V4) with one extra, store-wide check: an employee
 * cannot be assigned on a day the whole store is closed (recurring weekday OR specific date).
 * Like the per-employee checks it is the FLOOR — the service layer zeroes demand on closed days
 * so the auto-scheduler never assigns one, and this trigger stops any other path (a manual
 * assignment, a stray code path, a bad migration) from doing so. The existing trigger keeps
 * using this function by name; only the body changes.
 *
 * Weekday mapping: Postgres ISODOW is 1=Mon..7=Sun, so day_of_week (0=Mon..6=Sun) = ISODOW - 1.
 */
CREATE OR REPLACE FUNCTION enforce_shift_not_blocked() RETURNS trigger AS $$
BEGIN
    -- An OPEN / unassigned shift carries no assignee, so there is nothing to guard.
    IF NEW.employee_id IS NULL THEN
        RETURN NEW;
    END IF;

    -- 🚫 store closed (store-wide) on this day? Recurring weekday or specific-date closure.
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

    -- 🟪 sick leave covering this day?
    IF EXISTS (SELECT 1 FROM sick_leave sl
               WHERE sl.employee_id = NEW.employee_id
                 AND sl.period @> NEW.day) THEN
        RAISE EXCEPTION 'shift_blocked_sick: employee % is sick (PURPLE) on %', NEW.employee_id, NEW.day
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    -- 🟦 approved holiday covering this day?
    IF EXISTS (SELECT 1 FROM holiday_request hr
               WHERE hr.employee_id = NEW.employee_id
                 AND hr.status = 'APPROVED'
                 AND hr.period @> NEW.day) THEN
        RAISE EXCEPTION 'shift_blocked_holiday: employee % is on approved holiday (BLUE) on %', NEW.employee_id, NEW.day
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    -- 🟥 approved unavailability on this day?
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
