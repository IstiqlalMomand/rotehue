/*
 * RotaHue — V9: per-user `schedulable` opt-in (rotahue-roles-final Part A).
 *
 * "Schedulable" — has contract hours, appears in the roster/grid, can be assigned, and is
 * eligible for open-shift coverage — becomes a per-user flag INDEPENDENT of role, default OFF.
 * So any role (employee, assistant manager, manager) can be a working staff member, and a
 * non-working manager behaves exactly as before. Existing EMPLOYEE rows are backfilled to true
 * to preserve current behaviour; managers/assistants stay off until opted in.
 *
 * (On a fresh dev database the table is empty at migration time and the demo seed sets the flag
 * directly; this backfill is what preserves behaviour on an existing/production database.)
 */
ALTER TABLE app_user ADD COLUMN schedulable boolean NOT NULL DEFAULT false;

UPDATE app_user SET schedulable = true WHERE role = 'EMPLOYEE';

-- Fast roster lookup: active, schedulable staff per store.
CREATE INDEX idx_app_user_schedulable ON app_user (store_id, schedulable) WHERE active = true;
