/*
 * RotaHue — V11: sick-leave correction trail + read-model filter (Sick-leave correction feature).
 *
 * Reported sick leave can be shortened (early recovery / wrong dates) or cancelled (reported in
 * error). To keep the correction traceable for disputes — never a silent hard delete — a leave
 * gains a STATUS:
 *   • ACTIVE    — in force; its days show 🟪 on the grid;
 *   • CANCELLED — fully retracted; retained for history, but no longer shows 🟪.
 * Shortening amends the period in place (the remaining days stay 🟪); a full cancellation flips the
 * status (the period is kept, since the sick_period_nonempty CHECK forbids emptying it).
 *
 * The employee_day_status read model derives 🟪 straight from sick_leave, so its sick branch must
 * now ignore CANCELLED rows. CREATE OR REPLACE re-states the whole view (V5's shape, all seven
 * columns unchanged) adding only `WHERE sl.status = 'ACTIVE'` — the one change Postgres permits in
 * a replace. Every existing row defaults to ACTIVE, so current behaviour is unchanged.
 */
ALTER TABLE sick_leave ADD COLUMN status varchar(16) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('ACTIVE', 'CANCELLED'));

CREATE OR REPLACE VIEW employee_day_status AS
-- 🟪 Purple: sick — only an ACTIVE leave blocks the day (a cancelled one leaves no mark)
SELECT sl.employee_id,
       d::date              AS day,
       'PURPLE'::varchar(8) AS status,
       1                    AS precedence,
       NULL::uuid           AS shift_id,
       NULL::time           AS start_time,
       NULL::time           AS end_time
FROM sick_leave sl,
     LATERAL generate_series(lower(sl.period), upper(sl.period) - 1, interval '1 day') d
WHERE sl.status = 'ACTIVE'
UNION ALL
-- 🟦 Blue: approved holiday
SELECT hr.employee_id, d::date, 'BLUE', 2, NULL::uuid, NULL::time, NULL::time
FROM holiday_request hr,
     LATERAL generate_series(lower(hr.period), upper(hr.period) - 1, interval '1 day') d
WHERE hr.status = 'APPROVED'
UNION ALL
-- 🟥 Red: approved unavailability
SELECT s.employee_id, u.day, 'RED', 3, NULL::uuid, NULL::time, NULL::time
FROM availability_submission s
JOIN unavailable_day u ON u.submission_id = s.id
WHERE s.status = 'APPROVED'
UNION ALL
-- 🟩 Green: an assigned, non-open shift — carrying its exact times
SELECT sh.employee_id, sh.day, 'GREEN', 4, sh.id, sh.start_time, sh.end_time
FROM shift sh
WHERE sh.employee_id IS NOT NULL
  AND sh.status IN ('DRAFT', 'PUBLISHED', 'FILLED');

/*
 * The shift-assignment guard (V4, extended in V7) also derives "sick" from sick_leave, so it must
 * respect the new status too — otherwise a CANCELLED leave (whose period is kept for history) would
 * still block handing the restored shift back to the recovered employee. Re-state V7's function
 * verbatim with the one change: the 🟪 check now requires status = 'ACTIVE'. The store-closed,
 * holiday and unavailability checks are unchanged. The trigger keeps using it by name.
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

    -- 🟪 ACTIVE sick leave covering this day? (a CANCELLED leave no longer blocks — sick correction)
    IF EXISTS (SELECT 1 FROM sick_leave sl
               WHERE sl.employee_id = NEW.employee_id
                 AND sl.status = 'ACTIVE'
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
