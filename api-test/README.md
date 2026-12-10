# Pre-Registration API Test Rig

Functional API tests (REST Assured + TestNG) for **external** Pre-Registration HTTP APIs under `/preregistration/v1` (applications, documents, login, sync, captcha, booking).

| Level | `env.testLevel` | What runs |
|-------|-----------------|-----------|
| Smoke | `smoke` | Positive cases only |
| Full | `smokeAndRegression` | Positive + negative |

---

## Prerequisites

- JDK **21**
- Maven **3.9.6 or later**
- Lombok
- MOSIP Maven `settings.xml` in `~/.m2` ([copy](https://github.com/mosip/mosip-functional-tests/blob/master/settings.xml))

Windows: Git Bash optional. Linux: also put `settings.xml` under Maven `/conf` if you install Maven system-wide.

Clone:

```sh
git clone https://github.com/mosip/pre-registration.git
cd pre-registration
```

Paths below are from that **git clone root**. Nested Java/Maven lives in `pre-registration/`; this rig lives in `api-test/`.

---

## 1. Run locally (laptop)

Local testing uses the Docker dependencies and the host `pre-registration-service` on `:9090`. Apply the temporary overrides in Step C before running the suite.

| Piece | URL | Role |
|-------|-----|------|
| Pre-Registration | `http://localhost:9090/preregistration/v1` | Service under test (host JVM) |
| WireMock | `http://localhost:8082` | Local IAM, masterdata, audit |
| Booking | `http://localhost:9090` | native `/preregistration/v1/appointment/**` on the HTTP JVM |
| mock-smtp-sms | `http://localhost:8080` | Mailbox UI + `/sendsms`; SMTP `:8025`; WS `:8081` |
| notifier | `http://localhost:8083` | Forwards `/v1/notifier` into mock-smtp |
| PostgreSQL | `localhost:5455` | `mosip_prereg`, `mosip_audit`, `mosip_keymgr` |

There is **no Keycloak**. Tokens come from WireMock.

Full stack notes: [`pre-registration/local-dev-setup/README.md`](../pre-registration/local-dev-setup/README.md) (detail: [`LOCAL-DEV-SETUP.md`](../pre-registration/local-dev-setup/LOCAL-DEV-SETUP.md)).

### Step A — Start Docker deps and the host app

**Windows:**

```bat
cd pre-registration\local-dev-setup
run-prereg-local.bat up
run-prereg-local.bat run
```

**Linux / macOS / Git Bash:**

```sh
cd pre-registration/local-dev-setup
bash run-local-stack.sh up
bash run-prereg-local.sh run
```

Wait until the host app is up on `:9090`.

### Step B — Check the stack

```bat
curl.exe -s http://localhost:9090/preregistration/v1/actuator/health
curl.exe -s http://localhost:8082/__admin/health
```

### Step C — Run api-test

Secrets default to local-dev values (`mosip123`, `local-dev-testrig-secret`, …). Optional override: copy `api-test/run-local.env.example` to gitignored `api-test/.env.local`.

#### Temporary local overrides

The runner loads `prereg.properties`, which contains QA addresses. For a local run, make these edits in your working copy only. **Do not commit them.** Leave `prereg.properties` unchanged.

1. `src/main/java/io/mosip/testrig/apirig/prereg/utils/PreRegConfigManager.java`: add this block immediately before `init(moduleSpecificPropertiesMap);`.

   ```java
   if ("api-internal.local".equals(System.getProperty("env.user"))) {
       moduleSpecificPropertiesMap.put("keycloak-external-url", System.getProperty("env.keycloak"));
       moduleSpecificPropertiesMap.put("mockSmtpWebSocketUrl", "ws://localhost:8081");
       moduleSpecificPropertiesMap.put("mockNotificationChannel", "email,phone");
       moduleSpecificPropertiesMap.put("usePreConfiguredOtp", "false");
       moduleSpecificPropertiesMap.put("preconfiguredOtp", "111111");
       moduleSpecificPropertiesMap.put("db-server", "localhost");
       moduleSpecificPropertiesMap.put("db-port", "5455");
       moduleSpecificPropertiesMap.put("audit_url", "jdbc:postgresql://localhost:5455/mosip_audit");
       moduleSpecificPropertiesMap.put("partner_url", "jdbc:postgresql://localhost:5455/mosip_prereg");
       moduleSpecificPropertiesMap.put("mosip_components_base_urls",
               "preregistration=localhost:9090;booking=localhost:9090;authmanager=localhost:8082;"
               + "masterdata=localhost:8082;auditmanager=localhost:8082;notifier=localhost:8083;"
               + "pridgenerator=localhost:8082;keymanager=localhost:8088");
   }
   ```

2. `src/main/java/io/mosip/testrig/apirig/prereg/testrunner/MosipTestRunner.java` (macOS / Linux only): in `startTestRunner()`, change the suite path. Rancher needs the original path.

   ```java
   // original
   homeDir = new File(dir.getParent() + "/mosip/testNgXmlFiles");
   // local run
   homeDir = new File(dir.getParent() + "/api-test/testNgXmlFiles");
   ```

3. `run-local-smoke.sh` or `run-local-smoke.bat` (optional): remove the `-Dprereg.propertiesFile=prereg-local.properties` Java argument. `prereg-local.properties` no longer exists and the config loader ignores the flag.

Run the suite with the commands below and check that TestNG reports executed cases. Then, from `api-test`, discard the edits. This removes **all** uncommitted changes in these files:

```sh
git restore run-local-smoke.sh run-local-smoke.bat src/main/java/io/mosip/testrig/apirig/prereg/utils/PreRegConfigManager.java src/main/java/io/mosip/testrig/apirig/prereg/testrunner/MosipTestRunner.java
```

**Windows:**

```bat
cd api-test
run-local-smoke.bat smoke
run-local-smoke.bat
```

**Linux / macOS / Git Bash:**

```sh
cd api-test
./run-local-smoke.sh smoke                 # positives only
./run-local-smoke.sh                       # smokeAndRegression (default)
```

The script:

- Preflights `:9090` and `:8082` (skip with `SKIP_PREFLIGHT=1`)
- Rebuilds the fat jar if `src/main/resources` is newer than the jar
- Writes console + `api-test/.local/logs/run-local-<level>-<timestamp>.log`
- Writes HTML reports to `api-test/testng-report/`

---

## 2. Run against a server / QA environment

Use this for a deployed MOSIP env (not localhost). Edit **server** properties; do **not** use `run-local-smoke.*` or `prereg-local.properties`.

The rig reads `mosip.prereg.pii.backward.compatibility` from
`/preregistration/v1/actuator/env` on the internal gateway to select the
`PiiCompatOn` or `PiiCompatOff` cases. It falls back to `true` if the value
is unavailable. The PII environment check expects an explicit `true` or
`false`.

### Step A — Fill server properties

Edit `api-test/src/main/resources/config/prereg.properties`:

- `keycloak-external-url`, `db-server`, JDBC URLs
- Client secrets and DB passwords for that environment

Do not commit real secrets.

### Step B — Build

```sh
cd api-test
mvn clean install -Dgpg.skip=true -Dmaven.gitcommitid.skip=true
```

On Windows PowerShell, quote `-D` flags:

```bat
mvn clean install "-Dgpg.skip=true" "-Dmaven.gitcommitid.skip=true"
```

### Step C — Run the jar

```sh
cd api-test/target
java -Dmodules=prereg \
  -Denv.user=api-internal.<env> \
  -Denv.endpoint=https://api-internal.<env>.mosip.net \
  -Denv.testLevel=smokeAndRegression \
  -jar apitest-prereg-*-jar-with-dependencies.jar
```

Windows PowerShell:

```powershell
Set-Location api-test/target
$jar = Get-ChildItem apitest-prereg-*-jar-with-dependencies.jar |
  Sort-Object LastWriteTime -Descending | Select-Object -First 1
java -Dmodules=prereg -Denv.user=api-internal.<env> -Denv.endpoint=https://api-internal.<env>.mosip.net -Denv.testLevel=smokeAndRegression -jar $jar.FullName
```

| Flag | Server example | Meaning |
|------|----------------|---------|
| `env.user` | `api-internal.qa-java21` | Report / run-context prefix |
| `env.endpoint` | `https://api-internal.<env>.mosip.net` | MOSIP internal gateway |
| `env.testLevel` | `smoke` or `smokeAndRegression` | Suite size |

Omit `-Dprereg.propertiesFile` so the runner loads `prereg.properties`.

### Eclipse (server)

1. Import `api-test` as an existing Maven project.
2. **Run → Run Configurations → Java Application**, main class `io.mosip.testrig.apirig.prereg.testrunner.MosipTestRunner`.
3. VM arguments (server):

```
-Dmodules=prereg -Denv.user=api-internal.<env> -Denv.endpoint=https://api-internal.<env>.mosip.net -Denv.testLevel=smokeAndRegression
```

---

## Reports

| Output | Path |
|--------|------|
| HTML TestNG report | `api-test/testng-report/` |
| Script console log | `api-test/.local/logs/run-local-<level>-<timestamp>.log` |
| Log4j | `api-test/.local/logs/mosip-api-test.log` |

Report counts: **T** total, **P** passed, **F** failed, **S** skipped (missing dependency), **I** ignored (schema / feature not supported), **KI** known issues.

On `smoke`, most YAML cases are skipped (not failed). A large skip count with a few passes is expected. Use `smokeAndRegression` for negatives.

---

## Local troubleshooting

| Symptom | Fix |
|---------|-----|
| Preflight: `:9090` down | Start `run-prereg-local.bat start` |
| Preflight: `:8082` down | `run-prereg-local.bat up` (WireMock) |
| `Unknown lifecycle phase ".skip=true"` | PowerShell split `-D`; quote `"-Dgpg.skip=true"` or use `run-local-smoke.bat` |
| `No TestNG master suite XML found` on macOS or Linux | For local testing, temporarily replace `mosip/testNgXmlFiles` with `api-test/testNgXmlFiles` in `MosipTestRunner.java`. Restore the Rancher path after the run and before committing. |
| Runner hits QA hosts or the OTP WebSocket fails | Check the temporary local overrides in Step C. |
| YAML change not picked up | `run-local-smoke.bat` and `.sh` rebuild when `src/main/java`, `src/main/resources`, or the pom is newer than the jar |
| Auth / token failures | Recreate WireMock; testrig secret is `local-dev-testrig-secret` |
| Slack / `/home/mosip/testrig/report` errors | Cluster-only; ignore on a laptop |

---

## License

[Mozilla Public License 2.0](../LICENSE)
