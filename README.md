# SoloRecord Backend

The API behind **SoloRecord**, a medical records and outbreak detection platform. Health facilities register and onboard their staff, doctors and lab technicians record care and test results, patients decide who may see their record, and the system raises an alert when positive lab results for a disease cluster in one area.

The web client lives in [solorecord-frontend](https://github.com/David-282/solorecord-frontend).

## Tech stack

- Java 21, Spring Boot (Web MVC, Data JPA, Validation, Security)
- PostgreSQL for data, Redis for one-time codes and rate limiting
- JWT for stateless authentication
- Brevo for transactional email
- springdoc OpenAPI (Swagger UI)
- Docker Compose for local Postgres and Redis

## Architecture

SoloRecord is a **modular monolith**: one deployable application split into modules with clear boundaries.

| Module | Responsibility |
| --- | --- |
| `identity` | Accounts, login, activation by emailed code, roles, JWT |
| `facility` | Facility applications and review, staff, states and LGAs |
| `patient` | Patient profiles, lookup, and access grants (consent) |
| `clinical` | Diagnoses, allergies, medications and other record entries |
| `lab` | Test orders, results, routing results to a reviewing doctor |
| `notification` | Emails, with retries |
| `audit` | Append-only log of who did what |
| `outbreak` | Threshold rules, alert detection and the alert lifecycle |
| `events` | Event classes and the publisher modules use to talk to each other |

Rules the modules follow:
- Modules refer to each other's data by **ID only**, never by sharing entities, and call each other through service interfaces.
- Side effects happen through **in-process events**. Audit entries are written synchronously inside the action's transaction. Emails and outbreak detection run after commit on a separate thread, so they can never block or roll back the main action.
- Authorization is enforced on the server with `@PreAuthorize` role checks. The server takes the acting user and facility from the token, never from the request body.

## Roles

`PATIENT`, `DOCTOR`, `LAB_TECHNICIAN`, `FACILITY_ADMIN`, `SUPER_ADMIN`.

## Key rules

**Consent.** A doctor can only read a patient's record while the patient has an active access grant for that doctor at that facility. Clinical entries are immutable once written.

**Lab results.** A result is entered pending, can be edited while pending, and is immutable once completed. Every result carries a `positive` flag, required at entry. Test types are a fixed list (for example malaria, cholera, Lassa fever). `OTHER` takes a free-text name and is never monitored.

**Outbreak detection.**
1. A case is a completed positive lab result.
2. When one completes, the system counts positive results of that test type in the rule's time window across approved facilities in the same LGA (or state, per rule).
3. When the count reaches the rule's minimum, one alert is raised for that condition and area. New cases while the alert is running update its count.
4. Every facility admin in that area sees the alert and can escalate it or dismiss it with a reason. A dismissal goes to the super admin, who confirms it or reopens it.
5. Admins in the area are emailed when an alert is raised. The email contains counts only, never patient details.

Alert statuses: `OPEN`, `ESCALATED`, `DISMISSED`, `REOPENED`. Only the super admin manages rules.

**Seeded rules.** Lassa fever (1 case), cholera (1 case) and meningitis (5 cases in 7 days) come from Nigeria's national IDSR technical guidelines (NCDC). Malaria, typhoid, COVID-19, tuberculosis, HIV and hepatitis B are **placeholders** because no fixed numbers were found. The super admin should set real values. Seeding never overwrites a rule that already exists.

**Audit.** Sensitive actions (record views, access changes, staff changes, lab entries, outbreak alert actions, denied access attempts) are logged without clinical content. Patients, facility admins and the super admin can read the parts they are allowed to see.

## Getting started

Prerequisites: Java 21 and Docker.

1. Start Postgres and Redis:
   ```bash
   docker compose up -d
   ```
2. Copy `.env.example` to `.env` (it is git-ignored, never commit it) and fill in the values. The variables are:

   | Variable | Purpose |
   | --- | --- |
   | `DB_NAME`, `DB_USER`, `DB_PASSWORD` | PostgreSQL connection. Match the values in `docker-compose.yml` for local development |
   | `REDIS_HOST`, `REDIS_PORT` | Redis connection |
   | `JWT_SECRET`, `JWT_EXPIRATION` | Token signing key (use a long random value) and lifetime in milliseconds |
   | `SUPER_ADMIN_EMAIL`, `SUPER_ADMIN_NAME`, `SUPER_ADMIN_PASSWORD`, `SUPER_ADMIN_PHONE` | The super admin account created on first start |
   | `BREVO_API_KEY`, `NOTIFICATION_SENDER_EMAIL`, `NOTIFICATION_SENDER_NAME` | Email sending. Leave the key and sender blank to only log emails locally |
   | `NOTIFICATION_RETRY_ATTEMPTS`, `NOTIFICATION_RETRY_DELAY_MS` | Email retry settings (defaults: 3 attempts, 5000 ms) |

3. Run the app:
   ```bash
   ./mvnw spring-boot:run
   ```
   The API is at http://localhost:8080. On first start it seeds Nigeria's states and LGAs, the super admin account from your `.env`, and the starter outbreak rules.

Swagger UI is available at http://localhost:8080/swagger-ui.html.

## Email

Emails go out through Brevo behind a `NotificationSender` interface, so another channel such as SMS can be added without touching the modules that send notifications. Each send is retried with a growing delay (default 3 attempts, starting at 5 seconds) and every failed attempt is logged with the address masked. If `BREVO_API_KEY` or `NOTIFICATION_SENDER_EMAIL` is blank, emails are only written to the log, which is what you want for local development. Brevo requires the sender address to be verified.

## API overview

All routes are under `/api/v1`. Open the Swagger UI for request and response details.

| Area | Base path |
| --- | --- |
| Auth, activation | `/auth` |
| Users and staff | `/users` |
| Facilities and review | `/facilities`, `/admin/facilities` |
| Locations (states, LGAs) | `/location/states` |
| Patients | `/patients` |
| Access grants (consent) | `/access-grants` |
| Clinical records | `/clinical` |
| Lab orders and results | `/lab` |
| Audit | `/audit` |
| Outbreak rules and alerts | `/outbreak` |

Public routes: `/auth/**`, `GET /location/**`, `POST /facilities/apply`. Everything else needs a bearer token, and `/admin/**` is super admin only.

## Testing

```bash
./mvnw test
```

The suite contains unit tests (Mockito) for the service layer plus a context-load test. CI runs them against Postgres and Redis containers on every pull request.

## Known limitations

- There are no endpoint, database or security integration tests yet.
- Two positive results completing at the same instant could raise two alerts for the same area.
- Outbreak rules for malaria, typhoid, COVID-19, TB, HIV and hepatitis B are placeholders.
- Email is the only notification channel. SMS is not implemented.
- The schema is managed by Hibernate `ddl-auto=update`. A migration tool such as Flyway should replace it before any production use.

## Documentation

The product requirements, use cases and class diagram are in the `docs/` folder.
