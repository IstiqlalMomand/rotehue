# RotaHue

A staff-scheduling web app for retail shops. Managers build the monthly rota; employees set their availability, book holidays, and call in sick — all in one place, instead of messy group chats and last-minute phone calls.

## Features

- **Rota planning:** managers build and publish the monthly schedule on a weekly grid
- **Availability:** employees submit the days they cannot work; managers approve or reject
- **Holidays:** holiday requests with allowance tracking and an approval flow
- **Sick leave and coverage:** reporting sick frees the shift so it can be covered by someone else
- **Roles and accounts:** manager, assistant manager and employee roles, password reset, login rate limiting, profile photos
- **Notifications and audit trail:** changes are recorded so scheduling disputes can be traced

## Tech stack

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 4, Spring Modulith, Spring Security, Spring Data JPA |
| Database | PostgreSQL, schema managed by Flyway migrations |
| Frontend | Thymeleaf templates, HTMX, Alpine.js |
| Testing | JUnit 5, Testcontainers (PostgreSQL) |
| Build | Maven (wrapper included) |

## Architecture

RotaHue is a **modular monolith**: one deployable application whose backend is split into strictly separated modules.

| Module | Responsibility |
|---|---|
| `identity` | Users, roles, login, password policy and reset |
| `org` | Store and organisation data |
| `scheduling` | Shifts, the rota grid and the scheduling engine |
| `availability` | Employee unavailability submissions and approvals |
| `holiday` | Holiday requests and allowances |
| `sickcoverage` | Sick leave and shift coverage |
| `notifications` | User notifications |
| `audit` | Audit trail of changes |

Scheduling rules that must never be broken (for example, an employee cannot be assigned to a shift on a day they are on approved holiday) are enforced in the database with constraints and triggers, not only in application code.

The full design, with the reasoning behind each decision, is in [`Docs/HLD.md`](Docs/HLD.md). The requirements are in [`Docs/Requirements_Definition.pdf`](Docs/Requirements_Definition.pdf).

## Getting started

### Prerequisites

- Java 21+
- Docker (used by Testcontainers to start PostgreSQL automatically)

### Run locally

```bash
git clone https://github.com/IstiqlalMomand/rotehue.git
cd rotehue
./mvnw spring-boot:test-run
```

This starts the app with a throwaway PostgreSQL container and demo data, so no local database setup is needed. The app is then available at <http://localhost:8080>.

To run against your own PostgreSQL instead, set `ROTAHUE_DB_URL` and `ROTAHUE_DB_USERNAME` (plus the matching password variable from `application.properties`) and start with `./mvnw spring-boot:run`.

### Run the tests

```bash
./mvnw test
```

## Project structure

```
src/main/java/com/rotahue/     Application modules (see table above)
src/main/resources/db/         Flyway migrations and dev seed data
src/main/resources/templates/  Thymeleaf views
src/main/resources/static/     CSS and JavaScript
src/test/                      Unit and integration tests
Docs/                          Requirements, design document, UI prototype
```

## Author

Istiqlal Momand
