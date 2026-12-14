# Pre-Registration API Test Rig

Functional API tests (REST Assured + TestNG) for **external** Pre-Registration HTTP APIs under `/preregistration/v1` (applications, documents, login, sync, captcha, booking).

| Level | `env.testLevel` | What runs |
|-------|-----------------|-----------|
| Smoke | `smoke` | Positive cases only |
| Full | `smokeAndRegression` | Positive + negative |

---

## Prerequisites

- JDK **21** and Maven **3.9.6 or later**. Check both with `java -version` and `mvn -v`.
- [MOSIP Maven settings](https://github.com/mosip/mosip-functional-tests/blob/master/settings.xml) at `~/.m2/settings.xml` or `%USERPROFILE%\.m2\settings.xml` on Windows.
- For local runs on Windows, install Git Bash and make it available on `PATH` so the setup script can prepare the Docker dependencies. Use Windows Command Prompt for the `.bat` examples.
- For local runs on macOS or Linux, use **Bash 4 or later** on `PATH` for the API test launcher. Check with `bash --version`. The Bash shipped with macOS is commonly 3.2, so install a newer Bash if needed.
- For local runs, start Docker with Compose v2 available. See the [local development setup guide](../pre-registration/local-dev-setup/local-dev-setup.md).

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

See the [local development setup guide](../pre-registration/local-dev-setup/local-dev-setup.md) for the full stack.

### Step A — Start Docker dependencies and the host app

**Windows Command Prompt**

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

**Windows Command Prompt**

```bat
curl.exe -fsS http://localhost:9090/preregistration/v1/actuator/health
curl.exe -fsS http://localhost:8082/__admin/health
```

**macOS / Linux Bash**

```sh
curl -fsS http://localhost:9090/preregistration/v1/actuator/health
curl -fsS http://localhost:8082/__admin/health
```

Both requests should succeed. The Pre-Registration health response should report `"status":"UP"`.

### Step C — Run api-test

From the clone root, enter `api-test`. If you are still in the directory from Step A, run `cd ../..` in Bash or `cd ..\..` in Windows Command Prompt first.

Secrets default to local-dev values (`mosip123`, `local-dev-testrig-secret`, …). Optional override: copy `api-test/run-local.env.example` to gitignored `api-test/.env.local`.

#### Temporary local override

The runner loads `prereg.properties`, which contains QA addresses. In `src/main/java/io/mosip/testrig/apirig/prereg/utils/PreRegConfigManager.java`, add the following block immediately before `init(moduleSpecificPropertiesMap);`. **Do not commit the override.**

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

Run one of the following commands for your platform from `api-test`.

**Windows Command Prompt**

```bat
run-local-smoke.bat smoke
run-local-smoke.bat smokeAndRegression
```

**macOS / Linux Bash**

```sh
bash run-local-smoke.sh smoke
bash run-local-smoke.sh smokeAndRegression
```

Both launchers default to `smokeAndRegression` when called without arguments. They check Pre-Registration and WireMock before running, rebuild the fat JAR when it is missing or Java sources, resources, or `pom.xml` are newer, and write the logs and TestNG report described below.

After local testing, remove the override block you added to `PreRegConfigManager.java` before running against QA.

---

## 2. Run against a server / QA environment

Use this for a deployed MOSIP environment. Run the direct JAR commands below with the QA properties.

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

From the clone root, enter `api-test`. Then run this command in Bash or PowerShell.

```text
mvn clean install "-Dgpg.skip=true" "-Dmaven.gitcommitid.skip=true" "-Dmaven.javadoc.skip=true"
```

### Step C — Run the JAR

Stay in `api-test`. Replace the example environment name `qa-java21` with the environment you intend to test.

**macOS / Linux Bash**

```sh
qa_env=qa-java21
java -Dmodules=prereg \
  "-Denv.user=api-internal.${qa_env}" \
  "-Denv.endpoint=https://api-internal.${qa_env}.mosip.net" \
  -Denv.testLevel=smokeAndRegression \
  -jar target/apitest-prereg-*-jar-with-dependencies.jar
```

**Windows PowerShell**

```powershell
$qaEnv = 'qa-java21'
$jar = Get-ChildItem -Path target -Filter 'apitest-prereg-*-jar-with-dependencies.jar' |
  Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $jar) { throw 'API test JAR not found. Complete Step B first.' }
java '-Dmodules=prereg' "-Denv.user=api-internal.$qaEnv" "-Denv.endpoint=https://api-internal.$qaEnv.mosip.net" '-Denv.testLevel=smokeAndRegression' -jar "$($jar.FullName)"
```

| Flag | Server example | Meaning |
|------|----------------|---------|
| `env.user` | `api-internal.qa-java21` | Report / run-context prefix |
| `env.endpoint` | `https://api-internal.<env>.mosip.net` | MOSIP internal gateway |
| `env.testLevel` | `smoke` or `smokeAndRegression` | Suite size |

The runner loads `prereg.properties`.

### Eclipse (server)

1. Import `api-test` as an existing Maven project.
2. **Run → Run Configurations → Java Application**, main class `io.mosip.testrig.apirig.prereg.testrunner.MosipTestRunner`.
3. Set the working directory to the `api-test` module. Enter the VM arguments below and replace `qa-java21` with your environment name.

```text
-Dmodules=prereg -Denv.user=api-internal.qa-java21 -Denv.endpoint=https://api-internal.qa-java21.mosip.net -Denv.testLevel=smokeAndRegression
```

---

## Reports

| Output | Path |
|--------|------|
| HTML TestNG report | `api-test/testng-report/` |
| Script console log | `api-test/.local/logs/run-local-<level>-<timestamp>.log` |
| Log4j | `api-test/.local/logs/mosip-api-test.log` |

Report counts: **T** total, **P** passed, **F** failed, **S** skipped (missing dependency), **I** ignored (schema / feature not supported), **KI** known issues.

On `smoke`, many cases are skipped. Use `smokeAndRegression` to include negative cases. Check the TestNG report for failures even when the runner exits with status `0`. Setup errors and runs that execute zero tests exit with status `1`.

---

## Local troubleshooting

| Symptom | Fix |
|---------|-----|
| Preflight: `:9090` down | From `pre-registration/local-dev-setup`, run `run-prereg-local.bat run` on Windows or `bash run-prereg-local.sh run` on macOS/Linux. |
| Preflight: `:8082` down | From `pre-registration/local-dev-setup`, run `run-prereg-local.bat up` on Windows or `bash run-local-stack.sh up` on macOS/Linux. |
| `Unknown lifecycle phase ".skip=true"` | PowerShell split `-D`; quote `"-Dgpg.skip=true"` or use `run-local-smoke.bat` |
| `bad substitution` on macOS | Use Bash 4 or later. Check the selected interpreter with `bash --version`. |
| `No TestNG master suite XML found` | Verify that `api-test/testNgXmlFiles/preregMasterTestSuite.xml` exists and that the JAR was built from the current checkout. |
| Runner hits QA hosts or the OTP WebSocket fails | Check the temporary local overrides in Step C. |
| YAML change not picked up | `run-local-smoke.bat` and `.sh` rebuild when `src/main/java`, `src/main/resources`, or the pom is newer than the jar |
| Auth / token failures | Recreate WireMock; testrig secret is `local-dev-testrig-secret` |
| Slack / `/home/mosip/testrig/report` errors | Cluster-only; ignore on a laptop |

---

## License

[Mozilla Public License 2.0](../LICENSE)
