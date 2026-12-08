package io.mosip.preregistration.config;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Collaborators of every controller and controller advice, mocked so
 * {@link OpenApiSpecDriftTest} can start the web slice without a database or config server.
 */
abstract class OpenApiSpecDriftMocks {

	@MockitoBean
	private io.mosip.preregistration.application.service.ApplicationServiceIntf applicationServiceIntf;

	@MockitoBean
	private io.mosip.preregistration.application.service.AppointmentService appointmentService;

	@MockitoBean
	private io.mosip.preregistration.application.service.DemographicServiceIntf demographicServiceIntf;

	@MockitoBean
	private io.mosip.preregistration.application.service.DocumentServiceIntf documentServiceIntf;

	@MockitoBean
	private io.mosip.preregistration.application.service.GenerateQRcodeService generateQRcodeService;

	@MockitoBean
	private io.mosip.preregistration.application.service.LoginService loginService;

	@MockitoBean
	private io.mosip.preregistration.application.service.NotificationService notificationService;

	@MockitoBean
	private io.mosip.preregistration.application.service.ProxyMasterDataService proxyMasterDataService;

	@MockitoBean
	private io.mosip.preregistration.application.service.TransliterationService transliterationService;

	@MockitoBean
	private io.mosip.preregistration.application.service.UISpecService uISpecService;

	@MockitoBean
	private io.mosip.preregistration.booking.service.BookingServiceIntf bookingServiceIntf;

	@MockitoBean
	private io.mosip.preregistration.captcha.service.CaptchaService captchaService;

	@MockitoBean
	private io.mosip.preregistration.core.util.RequestValidator requestValidator;

	@MockitoBean
	private io.mosip.preregistration.datasync.service.DataSyncService dataSyncService;

	@MockitoBean
	private io.mosip.preregistration.datasync.service.util.DataSyncServiceUtil dataSyncServiceUtil;


	/**
	 * Web-slice root: scans production controllers/advice only (the {@code @WebMvcTest}
	 * {@link TypeExcludeFilter}), never test configuration classes.
	 */
	@SpringBootConfiguration
	@ComponentScan(basePackages = "io.mosip.preregistration", excludeFilters = {
			@ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
			@ComponentScan.Filter(type = FilterType.REGEX, pattern = { "io\\.mosip\\.preregistration\\..*\\.test\\..*",
					"io\\.mosip\\.preregistration\\..*Test(\\$.*)?" }) })
	static class WebSlice {

		/** Request-id maps injected by name ({@code @Resource}) into the exception handlers. */
		@org.springframework.context.annotation.Bean
		java.util.Map<String, String> id() {
			return new java.util.HashMap<>();
		}

		@org.springframework.context.annotation.Bean
		java.util.Map<String, String> bookingId() {
			return new java.util.HashMap<>();
		}
	}
}
