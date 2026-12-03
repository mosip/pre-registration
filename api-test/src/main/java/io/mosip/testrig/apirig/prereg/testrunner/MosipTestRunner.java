package io.mosip.testrig.apirig.prereg.testrunner;

import java.io.File;
import java.io.FileInputStream;
import java.io.StringWriter;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.apache.log4j.Level;
import org.apache.log4j.Logger;
import org.apache.log4j.PropertyConfigurator;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.testng.TestListenerAdapter;
import org.testng.TestNG;

import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;

import io.mosip.testrig.apirig.dataprovider.BiometricDataProvider;
import io.mosip.testrig.apirig.dbaccess.DBManager;
import io.mosip.testrig.apirig.prereg.utils.PreRegConfigManager;
import io.mosip.testrig.apirig.prereg.utils.PreRegUtil;
import io.mosip.testrig.apirig.testrunner.BaseTestCase;
import io.mosip.testrig.apirig.testrunner.ExtractResource;
import io.mosip.testrig.apirig.testrunner.HealthChecker;
import io.mosip.testrig.apirig.testrunner.OTPListener;
import io.mosip.testrig.apirig.utils.AdminTestUtil;
import io.mosip.testrig.apirig.utils.AuthTestsUtil;
import io.mosip.testrig.apirig.utils.CertsUtil;
import io.mosip.testrig.apirig.utils.ConfigManager;
import io.mosip.testrig.apirig.utils.DependencyResolver;
import io.mosip.testrig.apirig.utils.GlobalConstants;
import io.mosip.testrig.apirig.utils.GlobalMethods;
import io.mosip.testrig.apirig.utils.JWKKeyUtil;
import io.mosip.testrig.apirig.utils.KernelAuthentication;
import io.mosip.testrig.apirig.utils.KeyCloakUserAndAPIKeyGeneration;
import io.mosip.testrig.apirig.utils.KeycloakUserManager;
import io.mosip.testrig.apirig.utils.MispPartnerAndLicenseKeyGeneration;
import io.mosip.testrig.apirig.utils.OutputValidationUtil;
import io.mosip.testrig.apirig.utils.PartnerRegistration;
import io.mosip.testrig.apirig.utils.SkipTestCaseHandler;

/**
 * Entry point of the Pre-Registration API test rig ({@code apitest-prereg}).
 * <p>
 * {@link #main(String[])} prepares the environment and then runs every TestNG suite file whose
 * name contains {@code mastertestsuite}. Steps, in order:
 * <ol>
 * <li>Extracts the common and prereg test resources (from the jar or the IDE classpath) into
 * {@code MosipTestResource/MosipTemporaryTestResource}.</li>
 * <li>Initialises configuration ({@code AdminTestUtil}, {@link PreRegConfigManager}), cleans leftover
 * {@code mosip_prereg} rows from the previous run, loads the known-issue skip list and starts the
 * health checker and OTP listener.</li>
 * <li>Against a real environment: creates Keycloak users. Locally (endpoint on
 * {@code localhost}/{@code 127.0.0.1}, or {@code -Dprereg.skipPartnerSetup=true}) that step is
 * skipped, because WireMock has no Keycloak Admin API.</li>
 * <li>Restricts the run to {@code testCasesToExecute} plus their dependencies, when that property
 * is set.</li>
 * <li>Always: removes Keycloak users (when they were created), then exits. Test data is left in
 * the DB after the run for inspection; the next run's setup deletes it.</li>
 * </ol>
 * Logs are written to {@code api-test/.local/logs}, or to {@code -Dapi.test.log.dir}.
 *
 * @author Vignesh
 */
public class MosipTestRunner {
	static {
		configureApiTestLogDir();
	}

	private static final Logger LOGGER = Logger.getLogger(MosipTestRunner.class);
	private static String cachedPath = null;

	public static String jarUrl = MosipTestRunner.class.getProtectionDomain().getCodeSource().getLocation().getPath();
	public static List<String> languageList = new ArrayList<>();

	/**
	 * Runs the whole API test rig: setup (including DB cleanup), every master TestNG suite, then
	 * {@code System.exit}. Test data is left in the DB after the run for inspection; the next
	 * run's setup deletes it.
	 * <p>
	 * Setup or run failure is logged and the JVM exits with status 1. Keycloak users are still
	 * removed when partner setup ran. HealthChecker/OTPListener threads otherwise keep the JVM
	 * alive, so this method always {@code System.exit}s.
	 *
	 * @param arg not used; configuration comes from system properties and the prereg properties
	 */
	public static void main(String[] arg) {

		int exitCode = 0;
		try {
			LOGGER.info("** ------------- API Test Rig Run Started --------------------------------------------- **");
			
			BaseTestCase.setRunContext(getRunType(), jarUrl);
			ExtractResource.removeOldMosipTestTestResource();
			if (getRunType().equalsIgnoreCase("JAR")) {
				ExtractResource.extractCommonResourceFromJar();
			} else {
				ExtractResource.copyCommonResources();
			}
			AdminTestUtil.init();
			PreRegConfigManager.init();
			suiteSetup(getRunType());
			SkipTestCaseHandler.loadTestcaseToBeSkippedList("testCaseSkippedList.txt");
			GlobalMethods.setModuleNameAndReCompilePattern(PreRegConfigManager.getproperty("moduleNamePattern"));
			setLogLevels();

			HealthChecker healthcheck = new HealthChecker();
			healthcheck.setCurrentRunningModule(GlobalConstants.PREREG);
			Thread trigger = new Thread(healthcheck);
			trigger.start();

			boolean skipPartnerSetup = shouldSkipPartnerSetup();
			if (skipPartnerSetup) {
				LOGGER.warn("Skipping KeycloakUserManager user create/remove "
						+ "(local IAM on WireMock has no Keycloak Admin API).");
			} else {
				KeycloakUserManager.removeUser();
				KeycloakUserManager.createUsers();
				KeycloakUserManager.closeKeycloakInstance();
			}
			AdminTestUtil.getRequiredField();
			
			String testCasesToExecuteString = PreRegConfigManager.getproperty("testCasesToExecute");

			DependencyResolver.loadDependencies(getGlobalResourcePath() + "/" + "config/testCaseInterDependency.json");
			if (!testCasesToExecuteString.isBlank()) {
				PreRegUtil.testCasesInRunScope = DependencyResolver.getDependencies(testCasesToExecuteString);
			}

			startTestRunner();
		} catch (Exception e) {
			LOGGER.error("Exception", e);
			exitCode = 1;
		} catch (Error e) {
			LOGGER.fatal("Fatal error during test run", e);
			exitCode = 1;
		} finally {
			OTPListener.bTerminate = true;
			HealthChecker.bTerminate = true;
			if (!shouldSkipPartnerSetup()) {
				try {
					KeycloakUserManager.removeUser();
				} catch (Exception cleanupEx) {
					LOGGER.error("Keycloak user removal failed", cleanupEx);
				} finally {
					try {
						KeycloakUserManager.closeKeycloakInstance();
					} catch (Exception closeEx) {
						LOGGER.error("Keycloak instance close failed", closeEx);
					}
				}
			}
		}

		// Used for generating the test case interdependency JSON file
		//AdminTestUtil.generateTestCaseInterDependencies(getGlobalResourcePath() + "/config/testCaseInterDependency.json");

		System.exit(exitCode);

	}
	
	public static void suiteSetup(String runType) {
		if (ConfigManager.IsDebugEnabled())
			LOGGER.setLevel(Level.ALL);
		else
			LOGGER.info("Test Framework for Mosip api Initialized");
		BaseTestCase.initialize();
		configureApiTestLogDir();
		removeCommonsSrcLogs();
		LOGGER.info("Done with BeforeSuite and test case setup! su TEST EXECUTION!\n\n");

		if (!runType.equalsIgnoreCase("JAR")) {
			AuthTestsUtil.removeOldMosipTempTestResource();
		}
		BaseTestCase.currentModule = BaseTestCase.runContext + GlobalConstants.PREREG;
		PreRegUtil.dbCleanUp();

		AdminTestUtil.copyPreregTestResource();
		BaseTestCase.otpListener = new OTPListener();
		BaseTestCase.otpListener.run();
	}

	private static void setLogLevels() {
		AdminTestUtil.setLogLevel();
		OutputValidationUtil.setLogLevel();
		PartnerRegistration.setLogLevel();
		KeyCloakUserAndAPIKeyGeneration.setLogLevel();
		MispPartnerAndLicenseKeyGeneration.setLogLevel();
		JWKKeyUtil.setLogLevel();
		CertsUtil.setLogLevel();
		KernelAuthentication.setLogLevel();
		BaseTestCase.setLogLevel();
		PreRegUtil.setLogLevel();
		KeycloakUserManager.setLogLevel();
		DBManager.setLogLevel();
		BiometricDataProvider.setLogLevel();
	}

	/**
	 * Runs every TestNG suite file whose name contains {@code mastertestsuite}.
	 * Reports go to {@code testng-report}.
	 *
	 * @throws IllegalStateException if no master suite XML is found, TestNG reports
	 * failures, or zero tests were executed, so {@link #main} exits 1.
	 */
	public static void startTestRunner() {
		File homeDir = null;
		TestNG runner = new TestNG();
		TestListenerAdapter results = new TestListenerAdapter();
		runner.addListener(results);
		List<String> suitefiles = new ArrayList<>();
		String os = System.getProperty("os.name");
		LOGGER.info(os);
		if (getRunType().contains("IDE") || os.toLowerCase().contains("windows")) {
			homeDir = new File(System.getProperty("user.dir") + "/testNgXmlFiles");
			LOGGER.info("IDE :" + homeDir);
		} else {
			File dir = new File(System.getProperty("user.dir"));
			homeDir = new File(dir.getParent() + "/mosip/testNgXmlFiles");
			LOGGER.info("ELSE :" + homeDir);
		}
		File[] files = homeDir.listFiles();
		if (files != null) {
			for (File file : files) {
				if (file.getName().toLowerCase().contains("mastertestsuite")) {
					BaseTestCase.setReportName(GlobalConstants.PREREG);
					suitefiles.add(file.getAbsolutePath());
					runner.setTestSuites(suitefiles);
					System.getProperties().setProperty("testng.outpur.dir", "testng-report");
					runner.setOutputDirectory("testng-report");
					runner.run();
				}
			}
		}
		if (suitefiles.isEmpty()) {
			throw new IllegalStateException("No TestNG master suite XML found in " + homeDir);
		}
		int passed = results.getPassedTests().size();
		int failed = results.getFailedTests().size();
		int skipped = results.getSkippedTests().size();
		LOGGER.info("TestNG finished: passed=" + passed + " failed=" + failed + " skipped=" + skipped);
		if (failed > 0 || (passed + failed) == 0) {
			throw new IllegalStateException("TestNG reported failures or zero executed tests (passed="
					+ passed + ", failed=" + failed + ", skipped=" + skipped + ")");
		}
	}

	public static String getGlobalResourcePath() {
		if (cachedPath != null) {
			return cachedPath;
		}

		String path = null;
		if (getRunType().equalsIgnoreCase("JAR")) {
			path = new File(jarUrl).getParentFile().getAbsolutePath() + "/MosipTestResource/MosipTemporaryTestResource";
		} else if (getRunType().equalsIgnoreCase("IDE")) {
			path = new File(MosipTestRunner.class.getClassLoader().getResource("").getPath()).getAbsolutePath()
					+ "/MosipTestResource/MosipTemporaryTestResource";
			if (path.contains(GlobalConstants.TESTCLASSES))
				path = path.replace(GlobalConstants.TESTCLASSES, "classes");
		}

		if (path != null) {
			cachedPath = path;
			return path;
		} else {
			return "Global Resource File Path Not Found";
		}
	}

	public static String getResourcePath() {
		return getGlobalResourcePath();
	}

	public static String generatePulicKey() {
		String publicKey = null;
		try {
			KeyPairGenerator keyGenerator = KeyPairGenerator.getInstance("RSA");
			keyGenerator.initialize(2048, BaseTestCase.secureRandom);
			final KeyPair keypair = keyGenerator.generateKeyPair();
			publicKey = java.util.Base64.getEncoder().encodeToString(keypair.getPublic().getEncoded());
		} catch (NoSuchAlgorithmException e) {
			LOGGER.error(e.getMessage());
		}
		return publicKey;
	}

	public static KeyPairGenerator keyPairGen = null;

	public static KeyPairGenerator getKeyPairGeneratorInstance() {
		if (keyPairGen != null)
			return keyPairGen;
		try {
			keyPairGen = KeyPairGenerator.getInstance("RSA");
			keyPairGen.initialize(2048);

		} catch (NoSuchAlgorithmException e) {
			LOGGER.error(e.getMessage());
		}

		return keyPairGen;
	}

	public static String generatePublicKeyForMimoto() {

		String vcString = "";
		try {
			KeyPairGenerator keyPairGenerator = getKeyPairGeneratorInstance();
			KeyPair keyPair = keyPairGenerator.generateKeyPair();
			PublicKey publicKey = keyPair.getPublic();
			StringWriter stringWriter = new StringWriter();
			try (JcaPEMWriter pemWriter = new JcaPEMWriter(stringWriter)) {
				pemWriter.writeObject(publicKey);
				pemWriter.flush();
				vcString = stringWriter.toString();
				if (System.getProperty("os.name").toLowerCase().contains("windows")) {
					vcString = vcString.replaceAll("\r\n", "\\\\n");
				} else {
					vcString = vcString.replaceAll("\n", "\\\\n");
				}
			} catch (Exception e) {
				throw e;
			}
		} catch (Exception e) {
			LOGGER.error(e.getMessage());
		}
		return vcString;
	}

	public static String generateJWKPublicKey() {
		try {
			KeyPairGenerator keyGenerator = KeyPairGenerator.getInstance("RSA");
			keyGenerator.initialize(2048, BaseTestCase.secureRandom);
			final KeyPair keypair = keyGenerator.generateKeyPair();
			RSAKey jwk = new RSAKey.Builder((RSAPublicKey) keypair.getPublic()).keyID("RSAKeyID")
					.keyUse(KeyUse.SIGNATURE).privateKey(keypair.getPrivate()).build();

			return jwk.toJSONString();
		} catch (NoSuchAlgorithmException e) {
			LOGGER.error(e.getMessage());
			return null;
		}
	}

	public static Properties getproperty(String path) {
		Properties prop = new Properties();
		FileInputStream inputStream = null;
		try {
			File file = new File(path);
			inputStream = new FileInputStream(file);
			prop.load(inputStream);
		} catch (Exception e) {
			LOGGER.error(GlobalConstants.EXCEPTION_STRING_2 + e.getMessage());
		} finally {
			AdminTestUtil.closeInputStream(inputStream);
		}
		return prop;
	}

	/**
	 * Whether to skip Keycloak user management. Local WireMock IAM has no Admin API.
	 *
	 * @return the value of {@code -Dprereg.skipPartnerSetup} when set, otherwise
	 *         {@link #isLocalEndpoint()}
	 */
	static boolean shouldSkipPartnerSetup() {
		String flag = System.getProperty("prereg.skipPartnerSetup");
		if (flag != null && !flag.isBlank()) {
			return Boolean.parseBoolean(flag);
		}
		return isLocalEndpoint();
	}

	/** @return true when {@code -Denv.endpoint} points to {@code localhost} or {@code 127.0.0.1} */
	static boolean isLocalEndpoint() {
		String endpoint = System.getProperty("env.endpoint", "");
		return endpoint.contains("localhost") || endpoint.contains("127.0.0.1");
	}

	/**
	 * Point Log4j at {@code api-test/.local/logs} before the first logger is created.
	 * Relative {@code logs/} or {@code src/logs/} follows {@code user.dir}, which is
	 * the repo root when launching from the IDE.
	 */
	private static void configureApiTestLogDir() {
		File moduleDir = resolveApiTestModuleDir();
		File logDir;
		String override = System.getProperty("api.test.log.dir");
		if (override != null && !override.isBlank()) {
			logDir = new File(override);
		} else {
			logDir = new File(moduleDir, ".local/logs");
		}
		if (!logDir.exists()) {
			logDir.mkdirs();
		}
		System.setProperty("api.test.log.dir", logDir.getAbsolutePath().replace('\\', '/'));
		File log4j = new File(moduleDir, "src/main/resources/log4j.properties");
		if (log4j.isFile()) {
			PropertyConfigurator.configure(log4j.getAbsolutePath());
		}
	}

	/**
	 * Deletes the {@code src/logs} file and folder that {@code BaseTestCase.initialize()} creates
	 * under {@code user.dir}. Call only after {@link #configureApiTestLogDir()} has closed that appender.
	 */
	private static void removeCommonsSrcLogs() {
		File srcLogDir = new File(System.getProperty("user.dir"), "src/logs");
		File srcLog = new File(srcLogDir, "mosip-api-test.log");
		if (srcLog.isFile() && !srcLog.delete()) {
			LOGGER.warn("Could not delete " + srcLog.getAbsolutePath());
		}
		String[] remaining = srcLogDir.list();
		if (remaining != null && remaining.length == 0) {
			srcLogDir.delete();
		}
	}

	/**
	 * Locates the {@code api-test} module folder. It is derived from the code source
	 * ({@code target/classes} or {@code target/*.jar}, then two levels up). Otherwise
	 * {@code user.dir} is used when it is the module, or {@code user.dir/api-test} when launched from
	 * the repository root, with plain {@code user.dir} as the last resort.
	 */
	private static File resolveApiTestModuleDir() {
		try {
			java.net.URL location = MosipTestRunner.class.getProtectionDomain().getCodeSource().getLocation();
			if (location != null) {
				File locFile;
				try {
					locFile = new File(location.toURI());
				} catch (Exception uriEx) {
					String decoded = URLDecoder.decode(location.getPath(), StandardCharsets.UTF_8);
					locFile = new File(decoded);
				}
				File dir = locFile.isFile() ? locFile.getParentFile() : locFile;
				if (dir != null && "classes".equalsIgnoreCase(dir.getName())) {
					dir = dir.getParentFile();
				}
				if (dir != null && "target".equalsIgnoreCase(dir.getName()) && dir.getParentFile() != null) {
					return dir.getParentFile();
				}
			}
		} catch (Exception ignored) {
		}
		File cwd = new File(System.getProperty("user.dir", "."));
		if (new File(cwd, "src/main/resources/log4j.properties").isFile()) {
			return cwd;
		}
		File nested = new File(cwd, "api-test");
		if (new File(nested, "pom.xml").isFile()) {
			return nested;
		}
		return cwd;
	}

	/**
	 * Detects how the rig was launched.
	 *
	 * @return {@code JAR} when this class was loaded from a jar, otherwise {@code IDE}
	 */
	public static String getRunType() {
		if (MosipTestRunner.class.getResource("MosipTestRunner.class").getPath().contains(".jar"))
			return "JAR";
		else
			return "IDE";
	}

}
