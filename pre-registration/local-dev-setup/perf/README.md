# Pre-Registration local performance

HTTP load against the host JVM on `:9090`. Scenarios follow the 1.4.0 resident-portal mix (70% new application + book, 30% edit / rebook / cancel / discard) plus Registration Client sync.

Local captcha is off, so login uses `POST /login/sendOtp/langcode` (not `sendOtpWithCaptcha`). OTP is always `111111`. Each journey uses a unique email.

Book uses `POST /applications/appointment/{preRegistrationId}` (same as Postman). Kernel notification is the mock notifier on `:8083`.

## Prerequisites

- Host JVM running (`run-prereg-local.bat start` or `run`)
- **Python 3** on PATH (`py -3` or `python`)
- Optional: [k6](https://k6.io) for VU-based HTTP

Cellbox accepted time is under a second. Document upload and archive sync are slower on this laptop; default k6 p95 is 5s (`P95=1000` to match Cellbox).

## Mix (recommended)

```bat
cd ..
run-prereg-local.bat up
run-prereg-local.bat start
cd perf
run-perf.bat mix 40 8
```

```sh
./run-perf.sh mix 40 8
./run-perf.sh k6 mix 40 8
```

## Commands

| Command | Default | What |
|---------|---------|------|
| `mix [n] [workers]` | 40 / 8 | Weighted mix (table below) |
| `login` `create` `book` `edit` `rebook` `cancel` `discard` `sync` | 40 / 8 | One scenario |
| `k6 [scenario] [n] [vus]` | mix / 40 / 8 | Same journeys in k6 |

`sync` marks the PRID consumed (`POST /sync/consumedPreRegIds`).

## Mix weights

| Scenario | Weight | Priority |
|----------|--------|----------|
| Login | 5% | P1 |
| Create application | 28% | P1 |
| Book appointment | 28% | P1 |
| Edit application | 12% | P4 |
| Rebook | 12% | P4 |
| Cancel appointment | 3% | P4 |
| Discard application | 2% | P4 |
| Registration Client sync | 10% | P3 |

Create / book / edit / rebook / cancel / discard each log in first. Book and later scenarios create the application they need.

## Environment

| Variable | Default |
|----------|---------|
| `BASE` | `http://127.0.0.1:9090/preregistration/v1` |
| `IAM` | `http://127.0.0.1:8082` |
| `CENTER` | `10003` |
| `OTP` | `111111` |
| `P95` | `5000` (k6 only, milliseconds) |
