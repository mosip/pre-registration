# Pre-Registration local performance

HTTP load against the host JVM on **`:9090`**. Journeys match the 1.4.0 resident-portal sheet: 70% new application + book, 30% edit / rebook / cancel / discard, plus Registration Client sync.

This is for the **local stack**, not Cellbox. Captcha is off, so login uses `POST /login/sendOtp/langcode` (not `sendOtpWithCaptcha`). OTP is always `111111`. Each journey uses a unique email. Book uses `POST /applications/appointment/{preRegistrationId}` (same as Postman). Notifications go to the mock notifier on `:8083`.

## What you need

| Requirement | Check |
|-------------|--------|
| Docker Compose v2 | `docker compose version`. `run-prereg-local.bat up` must already have started Postgres, config, WireMock, keymanager, MinIO, mock-smtp, notifier. |
| JDK 21 + Maven | Used only to start the host app (`run-prereg-local.bat run`). |
| Host Pre-Registration on `:9090` | `curl http://127.0.0.1:9090/preregistration/v1/actuator/health` → HTTP 200. The HTTP app is **not** in Compose. |
| Python 3 | `py -3 --version` or `python --version`. Needed for `run-perf.bat mix` / `login` / `create` / … |
| k6 (optional) | [k6.io](https://k6.io) on PATH. Needed only for `run-perf.bat k6`. |

Not required: UI on `:4200`, batchjob `:9097`, pridgenerator `:8100` (WireMock issues PRIDs). Do not set `mosip.auth.filter_disable=true`.

| Dependency | Why the load hits it |
|------------|----------------------|
| `:9090` host JVM | All `/preregistration/v1` APIs (application, documents, login, booking, sync, proxy, captcha). |
| `:5455` Postgres | Applications, slots (centre `10003`), documents metadata. |
| `:8082` WireMock | IAM client token (sync), masterdata proxy, PRID. |
| `:8088` keymanager | Encrypt demographic / document crypto. |
| `:9000` MinIO | Document upload. If MinIO is down, upload hangs. |
| `:8083` notifier + `:8080` mock-smtp | OTP send and acknowledgement email/SMS. |

## Start the stack, then test

From `pre-registration/local-dev-setup` (one directory up from this folder).

**Windows cmd**

```bat
run-prereg-local.bat up
run-prereg-local.bat run
run-prereg-local.bat smoke
cd perf
run-perf.bat mix 40 8
```

**macOS / Linux / Git Bash**

```sh
bash run-prereg-local.sh up
bash run-prereg-local.sh run
bash run-prereg-local.sh smoke
cd perf
./run-perf.sh mix 40 8
```

`up` starts Docker only. `run` packages and starts `:9090`. Use `start` instead of `run` if the JAR is already built. `smoke` must pass before load.

If `:9090` is already up:

```bat
cd pre-registration\local-dev-setup\perf
run-perf.bat mix 40 8
```

## How to run tests

`count` is completed **journeys** (a full login, or login+create, or login+create+book, …), not raw HTTP calls. `workers` / `vus` is parallelism.

| Command | Default | What it exercises |
|---------|---------|-------------------|
| `mix [count] [workers]` | 40 / 8 | Weighted mix (table below). Start here. |
| `login [count] [workers]` | 40 / 8 | Login only (config, send OTP, validate OTP, UI spec, dashboard, logout). |
| `create` | 40 / 8 | Login + create application + upload POA + `Pending_Appointment`. |
| `book` | 40 / 8 | Create, then book centre `10003`, QR, notification. |
| `edit` | 40 / 8 | Create, then update demographic and replace the document. |
| `rebook` | 40 / 8 | Book, then book again on another slot. |
| `cancel` | 40 / 8 | Book, then `PUT /applications/appointment/{id}`. |
| `discard` | 40 / 8 | Create, then `DELETE /applications/prereg/{id}`. |
| `sync` | 40 / 8 | Book, then officer sync + archive + **consumed**. |
| `k6 [scenario] [count] [vus]` | mix / 40 / 8 | Same journeys in k6. |

Examples:

```bat
run-perf.bat mix 40 8
run-perf.bat login 100 16
run-perf.bat create 20 4
run-perf.bat book 20 4
run-perf.bat sync 10 2
run-perf.bat k6 mix 40 8
run-perf.bat k6 login 100 16
```

```sh
./run-perf.sh mix 40 8
./run-perf.sh k6 book 20 4
```

Python prints `ok` / `fail` per journey and journeys/s. Exit code 0 only if every journey succeeded.

k6 prints `http_req_duration` and checks named by scenario. Default p95 is **5s** (`P95=1000` to match the Cellbox “less than a second” target). Document upload and `GET /sync/{id}/{machineId}` are often slower than 1s on a laptop.

```bat
set P95=1000
run-perf.bat k6 mix 40 8
```

## Mix weights

| Scenario | Weight | Priority | Built into each iteration |
|----------|--------|----------|---------------------------|
| Login | 5% | P1 | config → send OTP → validate OTP → UI spec → dashboard → logout |
| Create application | 28% | P1 | login + demographic + POA + status `Pending_Appointment` |
| Book appointment | 28% | P1 | create + slots + book + QR + notification |
| Edit application | 12% | P4 | create + PUT demographic + replace document |
| Rebook | 12% | P4 | book + book again |
| Cancel appointment | 3% | P4 | book + cancel + notify |
| Discard application | 2% | P4 | create + DELETE application |
| Registration Client sync | 10% | P3 | book + `POST /sync` + `GET /sync/{id}/1001` + consumed |

`sync` calls `POST /sync/consumedPreRegIds` and marks that PRID consumed.

## Environment

Set in the same shell before `run-perf`.

| Variable | Default | Use |
|----------|---------|-----|
| `BASE` | `http://127.0.0.1:9090/preregistration/v1` | Host API prefix |
| `IAM` | `http://127.0.0.1:8082` | WireMock client token for sync |
| `CENTER` | `10003` | Local slot seed in `init.sql` |
| `OTP` | `111111` | Local OTP (not mailbox) |
| `LANG` | `eng` | Demographic / proxy language |
| `MACHINE` | `1001` | Archive path `/sync/{id}/{machineId}` |
| `P95` | `5000` | k6 threshold in milliseconds |

```bat
set BASE=http://127.0.0.1:9090/preregistration/v1
run-perf.bat login 10 2
```

## If it fails

| Symptom | Likely cause |
|---------|----------------|
| Connection refused `:9090` | Host JVM not started (`run` / `start`). |
| OTP / sendOtp errors | notifier `:8083` or mock-smtp `:8025` down. |
| Document upload hang or fail | MinIO `:9000` down. |
| No bookable slot | Postgres volume missing `10003` slots — wipe volumes and `up` again, or run batchjob. |
| Sync 401 | WireMock `:8082` down (client token). |
| Create fails on PRID | WireMock prid mapping down, or host `:8100` up but empty H2 / empty `prereg.prid`. |
| k6 `p(95)` failed at 1000ms | Expected locally on documents/sync; use default `P95=5000` or fewer VUs. |
