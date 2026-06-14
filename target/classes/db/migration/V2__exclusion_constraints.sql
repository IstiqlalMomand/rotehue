/*
 * RotaHue — V2: range exclusion constraints (HLD §2.4.2).
 *
 * btree_gist lets a single GiST index combine equality on a scalar column
 * (employee_id WITH =) with range overlap (period WITH &&), so PostgreSQL itself
 * refuses to store two conflicting ranges for the same employee. These are exactly
 * the "conflicting states" the reliability NFR forbids — enforced with ZERO
 * application code, impossible to forget and impossible to race around. This is the
 * concrete payoff of choosing PostgreSQL (§1.4.1).
 */

CREATE EXTENSION IF NOT EXISTS btree_gist;

-- An employee cannot have two APPROVED holiday periods that overlap.
-- (Partial WHERE: drafts/pending/rejected requests are free to overlap until approved.)
ALTER TABLE holiday_request
    ADD CONSTRAINT no_overlapping_approved_holiday
    EXCLUDE USING gist (employee_id WITH =, period WITH &&)
    WHERE (status = 'APPROVED');

-- An employee cannot have two overlapping sick-leave periods.
ALTER TABLE sick_leave
    ADD CONSTRAINT no_overlapping_sick
    EXCLUDE USING gist (employee_id WITH =, period WITH &&);
