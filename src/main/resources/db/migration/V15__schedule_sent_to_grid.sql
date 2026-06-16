/*
 * RotaHue — V15: the "Send to Weekly Grid" commit gate (Build & Publish Flow spec, decision #2).
 *
 * Splits the one overloaded "publish" into two tracked steps with a manager-internal hand-off
 * in between, so the build workspace and the live-but-internal grid are distinguishable:
 *   • DRAFT (build workspace)       — being generated/edited on the Build & Publish page;
 *   • ON GRID (sent_to_grid_at set) — committed to the weekly grid, still manager-internal;
 *   • PUBLISHED (per range)         — released to employees from the grid.
 *
 * This column records the "Send to Weekly Grid" moment (no employee release, no notification);
 * "Publish to Employees" remains the only step that flips status → PUBLISHED and notifies staff.
 */
ALTER TABLE schedule ADD COLUMN sent_to_grid_at timestamptz;

-- Any already-released schedule is, by definition, past the grid hand-off — backfill so it never
-- reads as "still in the build workspace".
UPDATE schedule SET sent_to_grid_at = published_at WHERE published_at IS NOT NULL;
