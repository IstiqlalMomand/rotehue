/*
 * RotaHue — V16: optional HR profile fields on app_user (UI/UX redesign Step 3).
 *
 * The Employees redesign adds a per-person profile page. These columns back the optional fields
 * shown there. Every one is NULLABLE with no default, so existing rows, the demo seed, and the
 * invite/onboarding flow are completely unaffected — nothing becomes required and no current
 * behaviour changes. They live on app_user (rather than employee_profile) because a photo and a
 * date of birth apply to every account, including non-schedulable managers, who have no
 * employee_profile row.
 *
 *   photo_ref      — stored filename/key of an uploaded profile photo (self-service from My
 *                    Account, Step 3); NULL means "fall back to initials".
 *   date_of_birth  — optional personal field, shown on the profile page.
 *   contract_type  — short label, e.g. PERMANENT / FIXED_TERM / WERKSTUDENT (<= 32 chars).
 *   contract_start — employment start date.
 *   contract_end   — employment end date (only meaningful for a fixed-term contract).
 */
ALTER TABLE app_user
    ADD COLUMN photo_ref      varchar(255),
    ADD COLUMN date_of_birth  date,
    ADD COLUMN contract_type  varchar(32),
    ADD COLUMN contract_start date,
    ADD COLUMN contract_end   date;
