/*
 * RotaHue — V8: add the ASSISTANT_MANAGER role (rotahue-roles-final §B).
 *
 * A deputy with the manager's OPERATIONAL powers but no personnel administration. This only
 * widens the app_user.role CHECK to admit the third value; existing rows are untouched, and the
 * authority mapping (ROLE_ + role.name()) already handles a new role generically. The constraint
 * is looked up by definition rather than by a hard-coded name, so the drop is robust regardless
 * of how Postgres auto-named the original inline CHECK.
 *
 * The column itself must also widen: "ASSISTANT_MANAGER" is 17 chars and the original column was
 * varchar(16). Widen to varchar(32) (covers any future role name) before re-stating the CHECK.
 */
ALTER TABLE app_user ALTER COLUMN role TYPE varchar(32);

DO $$
DECLARE role_check text;
BEGIN
    SELECT con.conname INTO role_check
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    WHERE rel.relname = 'app_user' AND con.contype = 'c'
      AND pg_get_constraintdef(con.oid) ILIKE '%role%';
    IF role_check IS NOT NULL THEN
        EXECUTE format('ALTER TABLE app_user DROP CONSTRAINT %I', role_check);
    END IF;
END $$;

ALTER TABLE app_user ADD CONSTRAINT app_user_role_check
    CHECK (role IN ('MANAGER', 'ASSISTANT_MANAGER', 'EMPLOYEE'));
