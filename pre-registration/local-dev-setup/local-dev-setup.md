# Local development setup for Pre-Registration

Run the consolidated Pre-Registration HTTP service on a development machine and verify the APIs with smoke checks, Postman, or the API test rig. The host JVM serves applications, documents, login, notifications, proxy, captcha, datasync, and booking under `/preregistration/v1`. Docker Compose starts the dependencies.

## Choose a setup path

| Setup path | Suitable for | Environment | Instructions |
|---|---|---|---|
| Launcher scripts | Building and running the service locally | Windows Command Prompt with Git Bash installed, or macOS/Linux with Bash | [Quick start](#quick-start) |
| IDE | Debugging the service and setting breakpoints | IntelliJ IDEA or Eclipse with JDK 21 and the same Docker dependencies | [Run from an IDE](#run-from-an-ide) |

Both paths use the same Docker startup and smoke checks.

## System requirements and prerequisites

| Requirement | Check |
|---|---|
| JDK 21 | `java -version` |
| Maven 3.9.6 or later | `mvn -v` should also show JDK 21 |
| Docker Compose v2 | `docker compose version`. Use Docker Desktop in Linux containers mode on Windows/macOS, or Docker Engine with Compose v2 on Linux. |
| Git and Bash | `git --version` and `bash --version`. Install Git Bash on Windows for dependency preparation and use Command Prompt to start the JVM. |
| Disk and memory | Allow about 5 GB for container images plus the Maven cache. At least 8 GB RAM is recommended. |
| Network access | First-time setup needs GitHub, Docker Hub, and the Maven repositories configured in MOSIP's Maven settings. |

### Container architecture

All image tags used by this stack have a Linux AMD64 variant for Intel and AMD x86-64 hosts. On Apple Silicon and other ARM64 hosts, the Config Server and mock SMTP services use AMD64 emulation. Docker Desktop can run AMD64 Linux containers under emulation. Linux ARM64 requires an x86-64 emulator registered with the Docker host.

| Image or build-stage base | Linux AMD64 | Linux ARM64 |
|---|---|---|
| `postgres:16-bookworm` | Native | Native |
| `mosipid/config-server:1.1.2` | Native | AMD64 emulation |
| `wiremock/wiremock:3.13.2` | Native | Native |
| `eclipse-temurin:21-jre-alpine` | Native | Native |
| `pgsty/minio:RELEASE.2026-08-04T00-00-00Z` | Native | Native |
| `pgsty/mc:RELEASE.2026-11-12T00-00-00Z` | Native | Native |
| `mosipid/kernel-keymanager-service:1.3.0` | Native | Native |
| `mosipid/mock-smtp:1.0.0` | Native | AMD64 emulation |
| `node:20-alpine` | Native | Native |

The Keymanager release image will be `mosipid/kernel-keymanager-service:1.5.0`.

If Docker reports `exec format error` on an ARM64 host, check that AMD64 emulation is available. See [Docker's multi-platform documentation](https://docs.docker.com/build/building/multi-platform/).

## Repository and service access

Use the [MOSIP Maven settings](https://github.com/mosip/mosip-functional-tests/blob/master/settings.xml) at `~/.m2/settings.xml` on macOS/Linux or `%USERPROFILE%\.m2\settings.xml` on Windows. Local IAM uses WireMock JWTs and JWKS. Local OTP is `111111`.

## Get the source

**macOS / Linux Bash**

```sh
git clone https://github.com/mosip/pre-registration.git
cd pre-registration/pre-registration/local-dev-setup
```

**Windows Command Prompt**

```bat
git clone https://github.com/mosip/pre-registration.git
cd pre-registration\pre-registration\local-dev-setup
```

If you already cloned the project, enter `pre-registration/local-dev-setup` from the repository root. Run the stack commands below from this directory. Run Maven goals from the Maven parent one directory up.

## Configure the development environment

### Configuration and secrets

The host uses Spring profiles `default,local` and config documents `application,pre-registration`. The bundled [Compose configuration](deps/mosip-config/) and the service's [local profile](../pre-registration-service/src/main/resources/application-local.properties) point to the local services. The launchers accept `SPRING_CLOUD_CONFIG_URI` (default `http://localhost:51100/config`) and `PORT` (default `9090`). Keep real credentials and private keys out of commits.

### What runs where

| Process | Where | Port |
|---|---|---|
| Postgres `mosip_prereg`, `mosip_keymgr`, `mosip_audit` | Docker | 5455 |
| Config server (native, bundled files) | Docker | 51100 |
| WireMock (IAM, masterdata, audit) | Docker | 8082 |
| Keymanager (`PRE_REGISTRATION` / `INDIVIDUAL`) | Docker | 8088 |
| [mock-smtp-sms](https://github.com/mosip/mock-smtp-sms/tree/develop) | Docker | 8080 UI/SMS, 8025 SMTP, 8081 WS |
| notifier (forwards `/v1/notifier` to mock-smtp) | Docker | 8083 |
| MinIO (document object store) | Docker | 9000 / console 9001 |
| `pre-registration-service` (application + datasync + captcha + booking) | **Host JVM** | 9090 |
| `pre-registration-batchjob` | Host JVM (optional) | 9097 |
| `pridgenerator-service` | Host JVM (optional) | 8100 |

## Quick start

### 1. Prepare and start Docker dependencies

**Windows cmd:**

```bat
run-prereg-local.bat up
```

**Linux / macOS / Git Bash:**

```sh
bash run-local-stack.sh up
```

`up` also runs `prep` (clones mosip-ref-impl and builds the two `loader.path` jars — needs network the first time). It does **not** pass `--build`. Rebuild images only when you change a Dockerfile:

```bat
run-prereg-local.bat build
```

**Linux / macOS / Git Bash**

```sh
bash run-prereg-local.sh build
```

If an ID Repository local stack is running, stop it before starting the Pre-Registration dependencies. Both stacks use several of the same host ports.

#### Verify dependencies

| Service | Check |
|---------|--------|
| Postgres | `localhost:5455` user `postgres` / `mosip123` |
| Config server | http://localhost:51100/config/application/default |
| WireMock | http://localhost:8082/__admin/health |
| MinIO | http://localhost:9000  console :9001  bucket `prereg` |
| Keymanager | http://localhost:8088/v1/keymanager/actuator/health |
| mock-smtp | http://localhost:8080 |
| notifier | http://localhost:8083 |

### 2. Build and start the host app

**Windows Command Prompt**

```bat
run-prereg-local.bat run
```

**macOS / Linux Bash**

```sh
bash run-prereg-local.sh run
```

`run` = Maven package + start. It does **not** start Docker. Use `start` only after a finished `rebuild` / `run`.

### 3. Verify the setup

**Windows Command Prompt**

```bat
run-prereg-local.bat smoke
```

**macOS / Linux Bash**

```sh
bash run-prereg-local.sh smoke
```

Expect HTTP 200 from:

- http://localhost:9090/preregistration/v1/actuator/health
- http://localhost:9090/preregistration/v1/swagger-ui/index.html

On startup, look for `Started PreRegistrationBootApplication` in the IDE console or in `.local/logs/prereg-service.log`. The Windows launcher also writes `prereg-service.err.log`.

## Run from an IDE

1. Start the Docker dependencies as described in [Quick start](#quick-start). The startup command also prepares the two runtime JARs in `deps/additional_jars/`.
2. Import `pre-registration/pom.xml` relative to the repository root as a Maven project. Select JDK 21 for both the project and the run configuration.
3. In IntelliJ IDEA, create an **Application** run configuration. In Eclipse, use **Run Configurations → Java Application**. Set the main class to `io.mosip.preregistration.PreRegistrationBootApplication`, use the `pre-registration-service` module classpath, and set the working directory to that module.
4. Add `kernel-ref-idobjectvalidator.jar` and `kernel-virusscanner-clamav.jar` from `local-dev-setup/deps/additional_jars/` to the run configuration's runtime classpath. When running the main class directly, the IDE supplies the classpath. The packaged Spring Boot launcher uses `loader.path` for these JARs.
5. Set the VM options below. Stop any existing service on port 9090, then run or debug the configuration and [verify the setup](#3-verify-the-setup).

```text
-Dspring.profiles.active=default,local
-Dspring.cloud.config.uri=http://localhost:51100/config
-Dserver.port=9090
--enable-preview
--add-modules=ALL-SYSTEM
--add-opens=java.xml/jdk.xml.internal=ALL-UNNAMED
--add-opens=java.base/java.lang.reflect=ALL-UNNAMED
--add-opens=java.base/java.lang.stream=ALL-UNNAMED
--add-opens=java.base/java.time=ALL-UNNAMED
```

On Windows, if startup fails at `Selector.open()` or reports a Unix-domain socket error, set `-Djdk.net.unixdomain.tmpdir=<absolute path to an existing writable directory>`.

## Make a change and run checks

After changing service code, restart the IDE run configuration. If you use a launcher, stop the running JVM first, then run the launcher with `run` to rebuild and start the service. Use `test` to run the service Maven tests.

| Check | Windows Command Prompt | macOS / Linux Bash |
|---|---|---|
| Rebuild and start | `run-prereg-local.bat stop`, then `run-prereg-local.bat run` | `bash run-prereg-local.sh stop`, then `bash run-prereg-local.sh run` |
| Service tests | `run-prereg-local.bat test` | `bash run-prereg-local.sh test` |
| Readiness smoke check | `run-prereg-local.bat smoke` | `bash run-prereg-local.sh smoke` |

For the API test rig, follow the local overrides in the [API test rig guide](../../api-test/README.md), then run the smoke suite from `api-test/`. Review the TestNG report for failures.

**Windows Command Prompt**

```bat
run-local-smoke.bat smoke
```

**macOS / Linux Bash**

```sh
bash run-local-smoke.sh smoke
```

## Daily use and stopping services

| Task | Windows Command Prompt | macOS / Linux Bash |
|---|---|---|
| Prepare runtime JARs | `run-prereg-local.bat prep` | `bash run-local-stack.sh prep` |
| Start with the existing JAR | `run-prereg-local.bat start` | `bash run-prereg-local.sh start` |
| Stop the host JVM | `run-prereg-local.bat stop` | `bash run-prereg-local.sh stop` |
| Stop Docker and keep the existing containers and data | `docker compose --project-directory deps stop` | `docker compose --project-directory deps stop` |
| Show Docker service status | `docker compose --project-directory deps ps` | `bash run-local-stack.sh status` |
| Follow Docker logs | `docker compose --project-directory deps logs -f` | `bash run-local-stack.sh logs` |

To resume after stopping Docker, repeat the Docker dependency startup step. Stop an IDE-launched JVM from the IDE. Before using the Windows launcher to stop the service, check that Pre-Registration owns port 9090 because the launcher also stops the process listening on that port.

### Optional processes

| Process | Port | Windows Command Prompt | macOS / Linux Bash |
|---|---|---|---|
| Batchjob | 9097 | `..\pre-registration-batchjob\run-local.bat init`, then run it with `start` | `bash ../pre-registration-batchjob/run-local.sh init`, then run it with `start` |
| PRID generator | 8100 | `..\pridgenerator-service\run-local.bat init`, then run it with `start` | `bash ../pridgenerator-service/run-local.sh init`, then run it with `start` |

## Data management and reset

PostgreSQL runs `deps/init.sql` when it initializes an empty data volume. The script creates the schemas, seeds Keymanager data, and adds appointment slots for centre `10003` starting two days after initialization.

To reseed, run `wipe` from `pre-registration/local-dev-setup`. This stops the host Pre-Registration app, removes the Docker dependencies and their volumes, and starts the dependencies again. **This deletes local PostgreSQL and MinIO data in Compose volumes. Back up anything you need before running it.** PostgreSQL then runs `deps/init.sql` on the fresh volume. Start the host app separately after the dependencies are ready.

**Windows Command Prompt**

```bat
run-prereg-local.bat wipe
```

**Linux / macOS / Git Bash**

```sh
bash run-prereg-local.sh wipe
```

## Service details

### Database and audit

Init SQL is one file, `deps/init.sql`: create `mosip_prereg` (includes `prereg.prid`), `mosip_audit` (`app_audit_log`), and `mosip_keymgr`, `\i` this branch's [`db_scripts`](../../db_scripts) DDL (`reg_appointment`, `reg_available_slot`, `prid`, …) plus `deps/keymanager/ddl`, then inline the local slot rows (centre `10003`) and the key seed. Users `prereguser`, `audituser`, and `keymgruser`, password `mosip123`. Wipe volumes to re-apply it. Host `pridgenerator-service` (`local` profile) uses in-memory H2.

Audit HTTP is WireMock on `:8082` (`POST /v1/auditmanager/audits` in `deps/wiremock/mappings/prereg.json`). Host `audit.url` is `http://localhost:8082/v1/auditmanager/audits`. WireMock does not write Postgres; the host `local` profile inserts into `mosip_audit.audit.app_audit_log` from `application-local.properties` (`preregistration.audit.jdbc.url`). api-test `db:mosip_audit` uses `postgres` / `mosip123` against `localhost:5455/mosip_audit`. Recreate `mock-service` after editing that stub.

### Booking and WireMock

Booking runs in the host HTTP JVM. Source was imported from [mosip-ref-impl `pre-registration-booking-service`](https://github.com/mosip/mosip-ref-impl/tree/develop/pre-registration-booking-service) into `pre-registration-service` (`io.mosip.preregistration.booking`) with `issue-1633` git history. Frozen prefixes stay `/preregistration/v1/appointment/**` on `:9090`. Batchjob still HTTP-calls that URL. WireMock does not stub `/appointment/**`. After changing `init.sql`, wipe so it re-runs.

`deps/wiremock/mappings/prereg.json` also stubs api-test health (`/v1/*/actuator/health|info`), signed IAM tokens (`mosip-admin-client`, `mosip-prereg-client`, `mosip-regproc-client`, `mosip-testrig-client`, `mosip-resident-client`), JWKS, `validateToken` (includes `INDIVIDUAL` / `REGISTRATION_*` / `PRE_REGISTRATION_ADMIN`), PRID, OTP generate, `POST /v1/auditmanager/audits`, `GET /v1/masterdata/documenttypes/{cat}/{lang}`, `GET /v1/masterdata/uispec/all`, and `GET /v1/syncdata/tpm/publickey/{machineId}`. Recreate `mock-service` after editing that file.

### MinIO, Keymanager, and notifications

| Dependency | Boot | Create application / documents | This compose |
|---|---|---|---|
| MinIO (`localhost:9000`, bucket `prereg`) | No | Documents (`S3Adapter`) | Yes |
| Keymanager (`localhost:8088`) | No | Encrypt/decrypt demographics and files; datasync `jwtSign` | Yes |

`CryptoUtil` calls `PRE_REGISTRATION` / `INDIVIDUAL`. Those aliases (plus `KERNEL` / `SIGN` and the other keymgr rows) are inlined in `deps/init.sql`. `keys-generator` is not in Compose. The PKCS12 is `keys/mosip-prereg-ks.p12` (password `1234`) and must stay paired with that seed. Key Manager can update it during startup, so it may appear as modified in `git status`. Leave the local keystore change out of commits. Do not add a dummy `/v1/keymanager/encrypt` stub. Host config sets `mosip.kernel.keymanager.url=http://localhost:8088`. After changing `init.sql`, `wipe` Postgres so it re-runs.

Mailbox UI: http://localhost:8080/. `GET /sendsms` is on the same port. Compose `notifier` (`:8083`) POSTs `/v1/notifier/email/send` into mock-smtp SMTP. api-test `mockSmtpWebSocketUrl=ws://localhost:8081`.

### Runtime JARs

`prep` clones [mosip-ref-impl `issue-1633`](https://github.com/mosip/mosip-ref-impl/tree/issue-1633) and copies `kernel-ref-idobjectvalidator.jar` plus `kernel-virusscanner-clamav.jar` into `deps/additional_jars/` (`-Dloader.path`). Booking is in the host HTTP JVM (`io.mosip.preregistration.booking`). `kernel-auth-adapter` is a Maven dependency. Transliteration lives in `kernel-core`. Cluster images wget the two SPIs in `configure_start.sh`.

The virus-scanner jar is required so Spring can create `VirusScannerImpl`. It does not scan files by itself; it calls a ClamAV daemon. Local compose has no ClamAV, so `deps/mosip-config/pre-registration-default.properties` sets `mosip.preregistration.document.scan=false`. With scan true, upload fails `PRG_PAM_DOC_010` (`Document virus scan failed`) because `clamav.clamav:3310` is unreachable.

## Troubleshooting

| Symptom | Fix |
|---------|-----|
| `minio/minio` pull denied | This compose uses `pgsty/minio` / `pgsty/mc`. `git pull` this branch. |
| keymanager `set: pipefail: invalid option name` | CRLF on `bootstrap.sh`. This repo has `.gitattributes` (`*.sh eol=lf`); compose also strips CR. Re-clone or `git add --renormalize .` |
| `Port 9090 was already in use` | Check which process owns it. If it is a previous Pre-Registration instance, stop it and start the service again. |
| Git Bash `Selector.open()` / UnixDomainSockets | Start the JVM from **cmd** or PowerShell, or keep `-Djdk.net.unixdomain.tmpdir` (set by `run-local.sh` / `run-local.bat`) |
| Document upload hangs ~2.5 min | MinIO is down. Check `:9000`. Local profile sets `object.store.connection.max.retry=1` |
| `PRG_PAM_DOC_010` virus scan | Local config has `mosip.preregistration.document.scan=false` (no ClamAV container) |
| `up` fails offline at `--build` | `up` no longer passes `--build`. Use cached images. |
| `.bat` ignores `docker-compose.override.yml` | `run-prereg-local.bat` now `cd`s into `deps` so Compose auto-loads the override |
| `Permission denied` on `./run-*.sh` | Use `bash run-….sh …`, or `git update-index --chmod=+x` on the launcher |

## Next steps

### Swagger and Postman

Use the `Authorization` header in grouped OpenAPI.

- http://localhost:9090/preregistration/v1/application-service/swagger-ui.html
- `/v3/api-docs/application` `/v3/api-docs/datasync` `/v3/api-docs/captcha` `/v3/api-docs/booking`
- Committed copies (checked by `OpenApiSpecDriftTest`): [`docs/openapi/`](../../docs/openapi/README.md)

For Postman, import [`postman/Pre-Registration-Local.postman_collection.json`](postman/Pre-Registration-Local.postman_collection.json) and [`postman/Pre-Registration-Local.postman_environment.json`](postman/Pre-Registration-Local.postman_environment.json). Follow the [Postman guide](postman/README.md) to run Auth → Login (OTP `111111`) → Create → Upload `postman/sample/IDProof.pdf` → Update status → Availability → Book.

Load against `:9090`: [`perf/README.md`](perf/README.md) (`run-perf.bat mix` or `k6`).

See the [repository overview](../../README.md) for service architecture and deployment links. Report problems in [GitHub Issues](https://github.com/mosip/pre-registration/issues).

## Verification and limitations

Image architectures were checked against Docker Hub manifests for the exact tags above. Windows, Linux, and macOS startup and IDE debugging require runtime verification. ARM64 hosts require emulation for the two AMD64-only images.

## License

[Mozilla Public License 2.0](../../LICENSE)
