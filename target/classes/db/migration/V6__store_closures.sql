/*
 * RotaHue — V6: store-wide closures (Feature 2).
 *
 * A closed day is a STORE-level non-working day — not a per-employee block. It comes in the
 * same two shapes as a staffing target (§3.2.2), so this table deliberately mirrors
 * staffing_target: a recurring WEEKDAY_PATTERN ("closed every Sunday") or a one-off
 * DATE_OVERRIDE ("closed on this public holiday / Feiertag", with an optional label).
 *
 * On a closed day the scheduler treats demand as zero (it never assigns), and the shift
 * assignment guard (V7) rejects any manual assignment — belt and braces, like the per-employee
 * block guard (§2.4.3). Closures are additive: a day is closed if a pattern OR an override says so.
 */
CREATE TABLE store_closure (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id      uuid NOT NULL REFERENCES store(id),
    scope         varchar(16) NOT NULL CHECK (scope IN ('WEEKDAY_PATTERN', 'DATE_OVERRIDE')),
    day_of_week   integer CHECK (day_of_week BETWEEN 0 AND 6),   -- 0=Mon..6=Sun, for a weekday pattern
    specific_date date,                                          -- the date, for a one-off closure
    label         varchar(80),                                   -- optional, e.g. 'Feiertag' (date overrides)
    -- The same XOR shape staffing_target enforces: a row is a pattern OR an override, never both.
    CONSTRAINT store_closure_shape CHECK (
        (scope = 'WEEKDAY_PATTERN' AND day_of_week IS NOT NULL AND specific_date IS NULL)
        OR (scope = 'DATE_OVERRIDE' AND specific_date IS NOT NULL AND day_of_week IS NULL)
    )
);

-- At most one closure row per weekday, and per specific date, per store.
CREATE UNIQUE INDEX uq_closure_pattern  ON store_closure (store_id, day_of_week)   WHERE scope = 'WEEKDAY_PATTERN';
CREATE UNIQUE INDEX uq_closure_override ON store_closure (store_id, specific_date) WHERE scope = 'DATE_OVERRIDE';
