# Flyway migrations

This directory is the single source of truth for the RotaHue database schema
(HLD §2.4–§2.5). Hibernate runs in `validate` mode, so the JPA entities must
always match what these migrations produce — never the other way around.

## Schema migrations (`classpath:db/migration`, run in every environment)

| Script | Purpose |
|--------|---------|
| `V1__init.sql` | All 14 core tables + uniqueness / CHECK constraints (§2.2, §2.4.1) |
| `V2__exclusion_constraints.sql` | `btree_gist` overlap guards for holiday & sick `daterange`s (§2.4.2) |
| `V3__read_model_view.sql` | The `employee_day_status` read-model view (§2.5) |
| `V4__shift_trigger.sql` | Defence-in-depth shift-assignment guard trigger (§2.4.3) |

**Conventions:** versioned scripts are `V{n}__{snake_case}.sql` and are immutable
once applied. Repeatable scripts use the `R__` prefix and re-run whenever their
checksum changes.

## Dev seed (`classpath:db/seed`, **dev profile only**)

`db/seed/R__dev_seed.sql` loads the demo "Maple St." store, a manager, and five
employees. It is **not** on the classpath location list for the default/production
profile — only `application-dev.properties` adds `classpath:db/seed`, so demo data
never reaches a real database. Being a repeatable, idempotent script (fixed UUIDs +
`ON CONFLICT DO NOTHING`), it always runs after the versioned schema and is safe to
re-run. Demo login password is `demo1234`.

> Files that do not match Flyway's naming pattern (like this README) are ignored.
