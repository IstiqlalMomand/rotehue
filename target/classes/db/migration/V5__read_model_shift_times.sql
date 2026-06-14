/*
 * RotaHue — V5: surface finalised shift times on the read model.
 *
 * Now that shifts carry exact times (UC7), the grid and calendar should show them on 🟩 Green
 * cells (e.g. "10–15"). This recreates the employee_day_status view (§2.5) with start_time /
 * end_time appended — sourced from the shift on the Green branch, NULL on the blocking branches.
 * CREATE OR REPLACE keeps the first five columns identical and only appends the two new ones
 * (the only shape change Postgres permits for a replace).
 */
CREATE OR REPLACE VIEW employee_day_status AS
-- 🟪 Purple: sick
SELECT sl.employee_id,
       d::date              AS day,
       'PURPLE'::varchar(8) AS status,
       1                    AS precedence,
       NULL::uuid           AS shift_id,
       NULL::time           AS start_time,
       NULL::time           AS end_time
FROM sick_leave sl,
     LATERAL generate_series(lower(sl.period), upper(sl.period) - 1, interval '1 day') d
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
-- 🟩 Green: an assigned, non-open shift — now carrying its exact times
SELECT sh.employee_id, sh.day, 'GREEN', 4, sh.id, sh.start_time, sh.end_time
FROM shift sh
WHERE sh.employee_id IS NOT NULL
  AND sh.status IN ('DRAFT', 'PUBLISHED', 'FILLED');
