# Postman — Pre-Registration local APIs

Import into Postman:

1. [`Pre-Registration-Local.postman_collection.json`](Pre-Registration-Local.postman_collection.json)
2. [`Pre-Registration-Local.postman_environment.json`](Pre-Registration-Local.postman_environment.json)

Select environment **Pre-Registration-Local**.

## Prerequisites

```bash
cd pre-registration/local-dev-setup
bash run-prereg-local.sh up      # or run-prereg-local.bat up
bash run-prereg-local.sh run     # rebuild the JAR, then start :9090
```

Optional: PRID generator on `:8100` for folder **11 - PRID generator**.

Swagger (same APIs): http://localhost:9090/preregistration/v1/application-service/swagger-ui.html — Authorize uses header `Authorization`.

## Suggested order (Collection Runner)

1. **00 - Auth** → Health, then Client token (`serviceToken` for datasync)
2. **01 - Login** → Send OTP (langcode) → set env `otp` to `111111` → Validate OTP (`accessToken`)
3. **03 - Demographic** → Create Pre-Registration (`preRegistrationId` / `applicationId`)
4. **02 - Applications** — after create, not before
5. **04 - Documents** → Upload POA, then Update status to `Pending_Appointment`
6. **05 - Appointment** → Get slot availability, then Book (do not cancel yet)
7. **10 - Data sync** → archive while the appointment is still booked (`GET /sync/{id}/1001`)
8. **99 - Cleanup** last — Cancel appointment, then Delete, then Invalidate token

Skip **01b - Optional OTP variants** (captcha send OTP returns `PRE-REG-OTP-408` after a successful Send OTP). Skip **07** and **11** unless you need those APIs. Folder **11** needs the PRID generator on `:8100`. **Copy document** needs `Create Pre-Registration (copy destination)` first.

## Variables

| Variable | Default | Role |
|----------|---------|------|
| `preregBaseUrl` | `http://localhost:9090` | Host pre-registration-service |
| `bookingBaseUrl` | `http://localhost:9090` | Frozen `/preregistration/v1/appointment/**` |
| `wiremockBaseUrl` | `http://localhost:8082` | IAM |
| `pridBaseUrl` | `http://localhost:8100` | PRID generator (separate JVM) |
| `accessToken` | _(empty)_ | Applicant OTP JWT (cookie) |
| `serviceToken` | _(empty)_ | `mosip-prereg-client` (no INDIVIDUAL) |
| `loginUser` / `otp` | email / blank | Login |
| `preRegistrationId` / `documentId` | _(empty)_ | Filled by tests |
| `registrationCenterId` | `10003` | Local slot seed |

Applicant APIs send both `Authorization` and `Cookie: Authorization=…` (login cookie). Datasync uses `serviceToken`.

## Sources

- Controllers under `pre-registration-service` (`/preregistration/v1`)
- Frozen booking prefixes `/preregistration/v1/appointment/**` on `:9090`
- `api-test` YAML happy-path bodies
