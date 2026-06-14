/*
 * RotaHue — V4: shift-assignment guard trigger (HLD §2.4.3, defence-in-depth).
 *
 * The "not Green and Red on the same day" invariant spans four tables, so no single
 * constraint can express it. It is enforced in two complementary places:
 *
 *   1. PRIMARY — transactional service-layer checks that also run the *vacate* logic
 *      and return friendly errors (added with each module in later steps).
 *   2. FLOOR — this trigger, the unbreakable backstop: even a future code path or a
 *      bad migration cannot assign an employee to a day blocked by approved
 *      unavailability (🟥), approved holiday (🟦) or sick leave (🟪).
 *
 * Belt and braces is appropriate precisely because scheduling disputes are on the
 * line (§2.4.3). The trigger never fires for OPEN/unassigned shifts.
 */
CREATE OR REPLACE FUNCTION enforce_shift_not_blocked() RETURNS trigger AS $$
BEGIN
    -- An OPEN / unassigned shift carries no assignee, so there is nothing to guard.
    IF NEW.employee_id IS NULL THEN
        RETURN NEW;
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

-- Fires only when the assignment actually changes (employee_id / day / status), so
-- a times-only or version-only update does not pay for the check.
CREATE TRIGGER shift_assignment_guard
    BEFORE INSERT OR UPDATE OF employee_id, day, status ON shift
    FOR EACH ROW
    EXECUTE FUNCTION enforce_shift_not_blocked();
