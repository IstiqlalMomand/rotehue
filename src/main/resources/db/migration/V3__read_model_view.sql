/*
 * RotaHue — V3: the employee_day_status read model (HLD §2.5).
 *
 * One row per (employee, day) that carries a blocking status, flattened from the
 * four source tables. This is the SINGLE source of "effective colour" that powers
 * BOTH the weekly grid and coverage eligibility, so the precedence rules live in
 * exactly one place rather than being re-derived (and disagreed upon) per consumer
 * (§1.5, §2.6). It is the most leveraged structural decision in the design.
 *
 * 🟨 Yellow ("not scheduled") is deliberately NOT emitted: it is the ABSENCE of any
 * row here for that (employee, day) — the §2.1 neutral-state insight. Eligibility for
 * an open shift is therefore a trivial NOT EXISTS against this view.
 *
 * When more than one status applies on a day, consumers select the lowest
 * `precedence` (Purple > Blue > Red > Green, per §2.6), e.g.:
 *   SELECT DISTINCT ON (employee_id, day) status, shift_id
 *   FROM employee_day_status
 *   WHERE day BETWEEN :from AND :to
 *   ORDER BY employee_id, day, precedence;
 *
 * Started as a plain VIEW (always correct, zero sync code); promote to a materialized
 * view only if the 2-second grid budget is ever threatened (§2.5).
 */
CREATE VIEW employee_day_status AS
-- 🟪 Purple: sick — highest precedence, overrides everything
SELECT sl.employee_id,
       d::date              AS day,
       'PURPLE'::varchar(8) AS status,
       1                    AS precedence,
       NULL::uuid           AS shift_id
FROM sick_leave sl,
     LATERAL generate_series(lower(sl.period), upper(sl.period) - 1, interval '1 day') d
UNION ALL
-- 🟦 Blue: approved annual holiday
SELECT hr.employee_id, d::date, 'BLUE', 2, NULL::uuid
FROM holiday_request hr,
     LATERAL generate_series(lower(hr.period), upper(hr.period) - 1, interval '1 day') d
WHERE hr.status = 'APPROVED'
UNION ALL
-- 🟥 Red: approved unavailability
SELECT s.employee_id, u.day, 'RED', 3, NULL::uuid
FROM availability_submission s
JOIN unavailable_day u ON u.submission_id = s.id
WHERE s.status = 'APPROVED'
UNION ALL
-- 🟩 Green: an assigned, non-open shift (a draft assignment already means "working")
SELECT sh.employee_id, sh.day, 'GREEN', 4, sh.id
FROM shift sh
WHERE sh.employee_id IS NOT NULL
  AND sh.status IN ('DRAFT', 'PUBLISHED', 'FILLED');
