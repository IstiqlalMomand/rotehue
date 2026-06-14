/*
 * RotaHue — V12: make the sick-overlap constraint status-aware (correction-feature bug fix).
 *
 * V11 gave sick_leave a status (ACTIVE | CANCELLED) and taught the read-model view and the
 * shift-assignment trigger to ignore CANCELLED rows. But the no_overlapping_sick exclusion
 * constraint (V2) was left WITHOUT a status filter, so a CANCELLED row — whose period is kept for
 * history — still blocked any overlapping new report. The result was an INVISIBLE block: the
 * calendar (which reads the view) showed no 🟪, yet reporting sick on those days failed with "that
 * overlaps an existing sick-leave period". The display and the constraint had diverged.
 *
 * Re-state the constraint with a partial WHERE so only EFFECTIVE leave blocks overlaps — exactly
 * mirroring no_overlapping_approved_holiday. Now the constraint and the view read the same
 * effective set: a day is blocked iff it shows 🟪. (If the sick approval workflow is adopted, this
 * WHERE widens to the effective statuses, e.g. status IN ('PENDING','APPROVED').)
 */
ALTER TABLE sick_leave DROP CONSTRAINT no_overlapping_sick;

ALTER TABLE sick_leave
    ADD CONSTRAINT no_overlapping_sick
    EXCLUDE USING gist (employee_id WITH =, period WITH &&)
    WHERE (status = 'ACTIVE');
