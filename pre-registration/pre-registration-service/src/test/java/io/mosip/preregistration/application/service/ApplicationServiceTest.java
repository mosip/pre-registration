package io.mosip.preregistration.application.service;

import static org.junit.Assert.assertNotNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import io.mosip.preregistration.core.common.service.UserDetailsService;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpServerErrorException;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.preregistration.application.dto.ApplicationDetailResponseDTO;
import io.mosip.preregistration.application.dto.ApplicationRequestDTO;
import io.mosip.preregistration.application.dto.ApplicationResponseDTO;
import io.mosip.preregistration.application.dto.ApplicationsListDTO;
import io.mosip.preregistration.application.dto.UIAuditRequest;
import io.mosip.preregistration.application.errorcodes.ApplicationErrorCodes;
import io.mosip.preregistration.application.errorcodes.ApplicationErrorMessages;
import io.mosip.preregistration.application.exception.AuditFailedException;
import io.mosip.preregistration.application.exception.DemographicServiceException;
import io.mosip.preregistration.application.exception.InvalidDateFormatException;
import io.mosip.preregistration.application.exception.RecordNotFoundException;
import io.mosip.preregistration.core.common.repository.ApplicationRepostiory;
import io.mosip.preregistration.application.service.util.DemographicServiceUtil;
import io.mosip.preregistration.core.code.BookingTypeCodes;
import io.mosip.preregistration.core.code.StatusCodes;
import io.mosip.preregistration.core.common.dto.AuditRequestDto;
import io.mosip.preregistration.core.common.dto.DeleteBookingDTO;
import io.mosip.preregistration.core.common.dto.DemographicResponseDTO;
import io.mosip.preregistration.core.common.dto.DocumentsMetaData;
import io.mosip.preregistration.core.common.dto.MainRequestDTO;
import io.mosip.preregistration.core.common.dto.MainResponseDTO;
import io.mosip.preregistration.core.common.entity.ApplicationEntity;
import io.mosip.preregistration.core.exception.InvalidRequestParameterException;
import io.mosip.preregistration.core.exception.PreIdInvalidForUserIdException;
import io.mosip.preregistration.core.exception.PreRegistrationException;
import io.mosip.preregistration.core.util.AuditLogUtil;
import io.mosip.preregistration.core.util.ValidationUtil;

@RunWith(JUnit4.class)
@SpringBootTest
@ContextConfiguration(classes = { ApplicationService.class })
public class ApplicationServiceTest {

	@InjectMocks
	private ApplicationService applicationService;

	@Mock
	AuditLogUtil auditUtil;

	@Mock
	private DemographicServiceUtil serviceUtil;

	@Mock
	ApplicationResponseDTO applicationResponseDTO;

	@Mock
	DemographicResponseDTO demographicResponse;

	@Mock
	ApplicationRepostiory applicationRepository;

	@Mock
	DocumentServiceIntf documentService;

	@Mock
	ValidationUtil validationUtil;

	@Mock
	UserDetailsService userDetailsService;

	@Mock
	DemographicServiceIntf demographicService;

	@Mock
	DocumentsMetaData documentsMetaData;

	@Value("${mosip.utc-datetime-pattern:yyyy-MM-dd'T'hh:mm:ss.SSS'Z'}")
	private String mosipDateTimeFormat;

	@Value("${mosip.preregistration.applications.all.get}")
	private String allApplicationsId;

	@Before
	public void setUp() {
		MockitoAnnotations.initMocks(this);
		Mockito.when(userDetailsService.createInternalUser(Mockito.anyString(), Mockito.anyString(), Mockito.anyString())).thenAnswer(invocation -> {
			String id = invocation.getArgument(0);
			io.mosip.preregistration.core.common.entity.UserDetails ud = new io.mosip.preregistration.core.common.entity.UserDetails();
			ud.setUserId(UUID.nameUUIDFromBytes(id.getBytes()));
			return ud;
		});
		Mockito.when(userDetailsService.matchesUser(Mockito.anyString(), Mockito.anyString(), Mockito.anyBoolean()))
				.thenAnswer(invocation -> {
					String authUserId = invocation.getArgument(0);
					String expectedCrBy = invocation.getArgument(1);
					Boolean compatibility = invocation.getArgument(2);
					String canonicalUserId = getCanonicalUserIdString(authUserId);
					return canonicalUserId.equals(expectedCrBy)
							|| (Boolean.TRUE.equals(compatibility) && authUserId.equals(expectedCrBy));
				});
		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).thenReturn(applicationUser);
		ReflectionTestUtils.setField(applicationService, "mosipDateTimeFormat", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
		ReflectionTestUtils.setField(applicationService, "allApplicationsId", "preReg");
	}

	private String getCanonicalUserIdString(String identifier) {
		return UUID.nameUUIDFromBytes(identifier.getBytes()).toString();
	}

	@Test(expected = AuditFailedException.class)
	public void testsaveUIEventAuditAuditFailedException() {
		UIAuditRequest auditRequest = new UIAuditRequest();
		auditRequest.setActionTimeStamp(LocalDateTime.now(ZoneId.of("UTC")).toString());
		auditRequest.setDescription("{\"template\":\"\",\"description\":\"\",\"url\":\"\"}");
		Mockito.doThrow(new RuntimeException("audit sink failed")).when(auditUtil)
				.saveAuditDetails(Mockito.any(AuditRequestDto.class));
		applicationService.saveUIEventAudit(auditRequest);
	}

	@Test
	public void testsaveUIEventAuditEmptyRequestSucceeds() {
		UIAuditRequest auditRequest = new UIAuditRequest();
		MainResponseDTO<String> response = applicationService.saveUIEventAudit(auditRequest);
		Assert.assertEquals("Audit Logged Successfully", response.getResponse());
		ArgumentCaptor<AuditRequestDto> captor = ArgumentCaptor.forClass(AuditRequestDto.class);
		Mockito.verify(auditUtil).saveAuditDetails(captor.capture());
		Assert.assertNotNull(captor.getValue().getActionTimeStamp());
	}

	// @Test
	// public void testgetApplicationInfoSuccess() {
	// ApplicationEntity applicationEntity1 = new ApplicationEntity();
	// applicationEntity1.setCrBy("");
	// Mockito.when(applicationRepository.findByApplicationId(Mockito.any())).thenReturn(applicationEntity1);
	// Mockito.when((AuthUserDetails)
	// SecurityContextHolder.getContext().getAuthentication()
	// .getPrincipal().getUserId()).thenReturn(null);
	// Mockito.when(applicationRepository.findBookingStatusCodeById(Mockito.any())).thenReturn("123456789");
	// MainResponseDTO<ApplicationEntity> response =
	// applicationService.getApplicationInfo("987654321");
	// ApplicationEntity applicationEntity = response.getResponse();
	// Assert.assertEquals(applicationEntity.getApplicationStatusCode(),
	// "123456789");
	//
	// }

	@Test
	public void testsaveUIEventAuditSuccess() {
		UIAuditRequest auditRequest = new UIAuditRequest();
		auditRequest.setActionTimeStamp(LocalDateTime.now(ZoneId.of("UTC")).toString());
		auditRequest.setDescription("{\"template\":\"\",\"description\":\"\",\"url\":\"\"}");
		MainResponseDTO<String> response = applicationService.saveUIEventAudit(auditRequest);
		Assert.assertEquals("Audit Logged Successfully", response.getResponse());
	}

	@Test
	public void testsaveUIEventAuditConvertsOffsetTimestampToUtc() {
		UIAuditRequest auditRequest = new UIAuditRequest();
		auditRequest.setActionTimeStamp("2026-11-01T10:00:00+05:30");
		auditRequest.setDescription("{\"template\":\"\",\"description\":\"\",\"url\":\"\"}");
		MainResponseDTO<String> response = applicationService.saveUIEventAudit(auditRequest);
		Assert.assertEquals("Audit Logged Successfully", response.getResponse());
		ArgumentCaptor<AuditRequestDto> captor = ArgumentCaptor.forClass(AuditRequestDto.class);
		Mockito.verify(auditUtil).saveAuditDetails(captor.capture());
		Assert.assertEquals(LocalDateTime.of(2026, 11, 1, 4, 30), captor.getValue().getActionTimeStamp());
	}

	@Test
	public void testAddLostOrUpdateApplicationSuccess() {
		MainRequestDTO<ApplicationRequestDTO> request = new MainRequestDTO<ApplicationRequestDTO>();
		ApplicationRequestDTO applicationRequestDTO = new ApplicationRequestDTO();
		applicationRequestDTO.setLangCode("eng");
		request.setRequest(applicationRequestDTO);
		String bookingType = null;
		ApplicationEntity applicationEntity = new ApplicationEntity();
		LocalDate localDate = LocalDate.now();
		LocalDateTime localDateTime = LocalDateTime.now();
		LocalTime localTime = LocalTime.now();
		applicationEntity.setApplicationId("");
		applicationEntity.setApplicationStatusCode("");
		applicationEntity.setAppointmentDate(localDate);
		applicationEntity.setBookingDate(localDate);
		applicationEntity.setBookingStatusCode("");
		applicationEntity.setBookingType("");
		applicationEntity.setContactInfo("");
		applicationEntity.setCrBy("");
		applicationEntity.setCrDtime(localDateTime);
		applicationEntity.setRegistrationCenterId("");
		applicationEntity.setSlotFromTime(localTime);
		applicationEntity.setSlotToTime(localTime);
		applicationEntity.setUpdBy("");
		applicationEntity.setUpdDtime(localDateTime);
		Mockito.when(serviceUtil.saveAndUpdateApplicationEntity(Mockito.any(), Mockito.any(), Mockito.any(),
				Mockito.any(), Mockito.any())).thenReturn(applicationEntity);
		MainResponseDTO<ApplicationResponseDTO> mainResponseDTO = new MainResponseDTO<ApplicationResponseDTO>();
		applicationResponseDTO = new ApplicationResponseDTO();
		applicationResponseDTO.setApplicationStatusCode("success");
		mainResponseDTO.setResponse(applicationResponseDTO);
		Mockito.when((MainResponseDTO<ApplicationResponseDTO>) serviceUtil.getMainResponseDto(request))
				.thenReturn(mainResponseDTO);
		MainResponseDTO<ApplicationResponseDTO> response = applicationService.addLostOrUpdateApplication(request,
				bookingType);
		Assert.assertEquals(response.getResponse().getApplicationId(), applicationEntity.getApplicationId());
	}

	@Test(expected = DemographicServiceException.class)
	public void testAddLostOrUpdateHttpServerErrorException() {
		MainRequestDTO<ApplicationRequestDTO> request = new MainRequestDTO<ApplicationRequestDTO>();
		Mockito.when((MainResponseDTO<ApplicationResponseDTO>) serviceUtil.getMainResponseDto(request))
				.thenThrow(new HttpServerErrorException(HttpStatus.ACCEPTED));
		String bookingType = null;
		applicationService.addLostOrUpdateApplication(request, bookingType);
	}

	@Test(expected = InvalidDateFormatException.class)
	public void testAddLostOrUpdateHttpServerErrorException2() {
		MainResponseDTO<ApplicationResponseDTO> mainResponseDTO = new MainResponseDTO<ApplicationResponseDTO>();
		MainRequestDTO<ApplicationRequestDTO> request = new MainRequestDTO<ApplicationRequestDTO>();
		Mockito.when((MainResponseDTO<ApplicationResponseDTO>) serviceUtil.getMainResponseDto(request))
				.thenThrow(new InvalidDateFormatException(ApplicationErrorCodes.PRG_APP_013.getCode(),
						ApplicationErrorMessages.INVAILD_REQUEST_ARGUMENT.getMessage(), mainResponseDTO));
		String bookingType = null;
		applicationService.addLostOrUpdateApplication(request, bookingType);
	}

	// @Test(expected = InvalidDateFormatException.class)
	// public void testgetApplicationsForApplicationIdInvalidDateFormatException() {
	// applicationService.getApplicationsForApplicationId("","");
	// }
	//
	// @Test(expected = RecordNotFoundException.class)
	// public void testgetApplicationsForApplicationIdRecordNotFoundException() {
	// Mockito.when(applicationRepository
	// .findByRegistrationCenterIdAndAppointmentDate(Mockito.any(),
	// Mockito.any())).thenReturn(null);
	// applicationService.getApplicationsForApplicationId("",LocalDate.now().toString());
	// }

	// @Test
	// public void testgetApplicationsForApplicationIdSuccess() {
	// List<ApplicationEntity> entity=new ArrayList<ApplicationEntity>();
	// ApplicationEntity applicationEntity=new ApplicationEntity();
	// applicationEntity.setApplicationId("");
	// applicationEntity.setApplicationStatusCode("");
	// applicationEntity.setAppointmentDate(LocalDate.now());
	// applicationEntity.setBookingDate(LocalDate.now());
	// applicationEntity.setBookingStatusCode("");
	// applicationEntity.setBookingType("");
	// applicationEntity.setContactInfo("");
	// applicationEntity.setCrBy("");
	// applicationEntity.setCrDtime(LocalDateTime.now());
	// applicationEntity.setRegistrationCenterId("");
	// applicationEntity.setSlotFromTime(LocalTime.now());
	// applicationEntity.setSlotToTime(LocalTime.now());
	// applicationEntity.setUpdBy("");
	// applicationEntity.setUpdDtime(LocalDateTime.now());
	// entity.add(applicationEntity);
	// Mockito.when(applicationRepository
	// .findByRegistrationCenterIdAndAppointmentDate(Mockito.any(),
	// Mockito.any())).thenReturn(entity);
	// MainResponseDTO<List<ApplicationDetailResponseDTO>> response =
	// applicationService.getApplicationsForApplicationId("",LocalDate.now().toString());
	// Assert.assertEquals(response.getResponse().get(0).getApplicationId(),
	// applicationEntity.getApplicationId());
	// }
	//

	@Test
	public void getApplicationInfoTest() {
		String applicationId = "9876543210";
		String id = "23465";
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId(applicationId);
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setRegistrationCenterId(id);
		Mockito.when(applicationRepository.findByApplicationId(applicationId)).thenReturn(applicationEntity);
		MainResponseDTO<ApplicationEntity> response = applicationService.getApplicationInfo(applicationId);
		assertNotNull(response.getResponse());
	}

	/**
	 * The endpoint serialises the entity itself, so an unmigrated row would otherwise publish the
	 * applicant's own email in cr_by/upd_by/contact_info. The stored entity must be left untouched —
	 * it is attached under open-in-view, so mutating it would be flushed as an UPDATE.
	 */
	@Test
	public void getApplicationInfoOmitsRawOwnershipColumnsWithoutMutatingTheStoredEntity() {
		String applicationId = "9876543210";
		ApplicationEntity storedEntity = new ApplicationEntity();
		storedEntity.setApplicationId(applicationId);
		storedEntity.setAppointmentDate(LocalDate.now());
		storedEntity.setRegistrationCenterId("23465");
		storedEntity.setCrBy("applicant@example.com");
		storedEntity.setUpdBy("applicant@example.com");
		storedEntity.setContactInfo("applicant@example.com");
		Mockito.when(applicationRepository.findByApplicationId(applicationId)).thenReturn(storedEntity);
		Mockito.when(userDetailsService.findExistingUserId("applicant@example.com")).thenReturn(null);

		MainResponseDTO<ApplicationEntity> response = applicationService.getApplicationInfo(applicationId);

		Assert.assertNull(response.getResponse().getCrBy());
		Assert.assertNull(response.getResponse().getUpdBy());
		Assert.assertNull(response.getResponse().getContactInfo());
		Assert.assertEquals(applicationId, response.getResponse().getApplicationId());
		Assert.assertEquals("23465", response.getResponse().getRegistrationCenterId());
		// The managed entity must be untouched, otherwise open-in-view flushes the blanking to the DB.
		Assert.assertEquals("applicant@example.com", storedEntity.getCrBy());
		Assert.assertEquals("applicant@example.com", storedEntity.getContactInfo());
	}

	/** Notification recovery needs the stored contact_info, so the internal variant must not strip it. */
	@Test
	public void getApplicationInfoInternalKeepsStoredOwnershipColumns() {
		String applicationId = "9876543210";
		ApplicationEntity storedEntity = new ApplicationEntity();
		storedEntity.setApplicationId(applicationId);
		storedEntity.setAppointmentDate(LocalDate.now());
		storedEntity.setRegistrationCenterId("23465");
		storedEntity.setCrBy("applicant@example.com");
		storedEntity.setContactInfo("applicant@example.com");
		Mockito.when(applicationRepository.findByApplicationId(applicationId)).thenReturn(storedEntity);

		MainResponseDTO<ApplicationEntity> response = applicationService.getApplicationInfoInternal(applicationId);

		Assert.assertEquals("applicant@example.com", response.getResponse().getContactInfo());
		Assert.assertEquals("applicant@example.com", response.getResponse().getCrBy());
	}

	@Test(expected = InvalidRequestParameterException.class)
	public void testgetApplicationInfoInvalidRequestParameterException() {
		applicationService.getApplicationInfo(null);
	}

	// @Test
	// public void testgetApplicationsStatusForApplicationIdSuccess() {
	// Mockito.when(applicationRepository.findBookingStatusCodeById(Mockito.any())).thenReturn("123456789");
	// MainResponseDTO<String> response =
	// applicationService.getApplicationsStatusForApplicationId("987654321");
	// Assert.assertEquals(response.getResponse(), "123456789");
	// }

	@Test(expected = RecordNotFoundException.class)
	public void testgetApplicationInfoRecordNotFoundException() {
		Mockito.when(applicationRepository.findByApplicationId(Mockito.any())).thenReturn(null);
		MainResponseDTO<ApplicationEntity> response = applicationService.getApplicationInfo("9876543210");
	}

	// @Test(expected=RecordFailedToUpdateException.class)
	// public void
	// testgetApplicationsStatusForApplicationIdRecordNotFoundException() {
	// Mockito.when(applicationRepository.findBookingStatusCodeById(Mockito.any())).thenReturn(null);
	// MainResponseDTO<String> response =
	// applicationService.getApplicationsStatusForApplicationId("987654321");
	// Assert.assertEquals(response.getResponse(), "123456789");
	// }

	@Test
	public void testgetAllApplicationsForUserForBookingType() {
		List<ApplicationEntity> applicationEntities = new ArrayList<ApplicationEntity>();
		ApplicationEntity applicationEntitie = new ApplicationEntity();
		applicationEntitie.setApplicationId("1234567890");
		applicationEntitie.setApplicationStatusCode("Processed");
		String legacyOwner = "applicant@example.com";
		applicationEntitie.setCrBy(legacyOwner);
		applicationEntitie.setUpdBy(legacyOwner);
		applicationEntitie.setContactInfo(legacyOwner);
		applicationEntities.add(applicationEntitie);
		Mockito.when(userDetailsService.getUserLookupIds(Mockito.any(), Mockito.anyBoolean()))
				.thenReturn(List.of("test-user"));
		Mockito.when(applicationRepository.findByCreatedByInBookingType(Mockito.anyList(), Mockito.any()))
				.thenReturn(applicationEntities);
		MainResponseDTO<ApplicationsListDTO> response = applicationService
				.getAllApplicationsForUserForBookingType(BookingTypeCodes.NEW_PREREGISTRATION.toString());
		ApplicationEntity listed = response.getResponse().getAllApplications().get(0);
		Assert.assertEquals("1234567890", listed.getApplicationId());
		Assert.assertNull(listed.getCrBy());
		Assert.assertNull(listed.getUpdBy());
		Assert.assertNull(listed.getContactInfo());
		Assert.assertEquals(legacyOwner, applicationEntitie.getCrBy());
		Assert.assertEquals(legacyOwner, applicationEntitie.getUpdBy());
		Assert.assertEquals(legacyOwner, applicationEntitie.getContactInfo());
	}

	@Test
	public void getAllApplicationsForUserForBookingTypeWithoutLookupIds() {
		Mockito.when(userDetailsService.getUserLookupIds(Mockito.any(), Mockito.anyBoolean()))
				.thenReturn(List.of());

		MainResponseDTO<ApplicationsListDTO> response = applicationService
				.getAllApplicationsForUserForBookingType(BookingTypeCodes.NEW_PREREGISTRATION.toString());

		Assert.assertTrue(response.getResponse().getAllApplications().isEmpty());
		Mockito.verifyNoInteractions(applicationRepository);
	}

	@Test
	public void deleteLostOrUpdateApplicationSuccessTest() {
		String applicationId = "12345";
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId(applicationId);
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setCrBy(getCanonicalUserIdString("4665"));
		applicationEntity.setRegistrationCenterId("32544");

		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		authentication.setAuthenticated(true);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).thenReturn(applicationUser);

		Mockito.when(serviceUtil.findApplicationById(Mockito.any())).thenReturn(applicationEntity);
		Mockito.when(validationUtil.requstParamValidator(Mockito.any())).thenReturn(true);
		assertNotNull(applicationService.deleteLostOrUpdateApplication(applicationId,
				StatusCodes.BOOKED.getCode().toString()));
	}

	@Test
	public void deleteLostOrUpdateApplicationSuccessTest2() {
		String applicationId = "4665";
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId(applicationId);
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setCrBy(getCanonicalUserIdString("4665"));
		applicationEntity.setRegistrationCenterId("32544");

		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		authentication.setAuthenticated(true);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).thenReturn(applicationUser);
		Mockito.when(applicationUser.getUserId()).thenReturn(applicationId);
		Mockito.when(serviceUtil.findApplicationById(Mockito.any())).thenReturn(applicationEntity);
		Mockito.when(validationUtil.requstParamValidator(Mockito.any())).thenReturn(true);
		assertNotNull(applicationService.deleteLostOrUpdateApplication(applicationId,
				BookingTypeCodes.LOST_FORGOTTEN_UIN.toString()));
	}

	@Test
	public void deleteLostOrUpdateApplicationSuccessTest3() {
		String applicationId = "4665";
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId(applicationId);
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setCrBy(getCanonicalUserIdString("4665"));
		applicationEntity.setRegistrationCenterId("32544");

		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		authentication.setAuthenticated(true);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).thenReturn(applicationUser);
		Mockito.when(applicationUser.getUserId()).thenReturn(applicationId);
		Mockito.when(serviceUtil.findApplicationById(Mockito.any())).thenReturn(applicationEntity);
		Mockito.when(validationUtil.requstParamValidator(Mockito.any())).thenReturn(true);
		assertNotNull(applicationService.deleteLostOrUpdateApplication(applicationId,
				BookingTypeCodes.LOST_FORGOTTEN_UIN.toString()));
	}

	@Test(expected = PreIdInvalidForUserIdException.class)
	public void deleteLostOrUpdateApplicationExceptionTest2() {
		String applicationId = "1234";
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId(applicationId);
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setCrBy(getCanonicalUserIdString("4665"));
		applicationEntity.setRegistrationCenterId("32544");

		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		authentication.setAuthenticated(true);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).thenReturn(applicationUser);
		Mockito.when(serviceUtil.findApplicationById(Mockito.any())).thenReturn(applicationEntity);
		Mockito.when(validationUtil.requstParamValidator(Mockito.any())).thenReturn(true);
		assertNotNull(applicationService.deleteLostOrUpdateApplication(applicationId,
				BookingTypeCodes.LOST_FORGOTTEN_UIN.toString()));
	}

	@Test
	public void testDeleteLostOrUpdateApplicationPreRegistrationSuccess() {
		String applicationId = "12345";
		String userId = getCanonicalUserIdString("9988905444");
		
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId(applicationId);
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setCrBy(userId);
		applicationEntity.setRegistrationCenterId("32544");
		
		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		authentication.setAuthenticated(true);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).thenReturn(applicationUser);
		Mockito.when(applicationUser.getUserId()).thenReturn("9988905444");
		Mockito.when(serviceUtil.findApplicationById(Mockito.any())).thenReturn(applicationEntity);
		Mockito.when(validationUtil.requstParamValidator(Mockito.any())).thenReturn(true);
		assertNotNull(applicationService.deleteLostOrUpdateApplication(applicationId,
				BookingTypeCodes.UPDATE_REGISTRATION.toString()));
	}

	@Test(expected = PreRegistrationException.class)
	public void testgetAllApplicationsForUserForBookingException() {
		applicationService.getAllApplicationsForUserForBookingType("abcd");
	}

	@Test(expected = PreRegistrationException.class)
	public void testDeleteLostOrUpdateApplicationPreRegistrationException() {
		applicationService.deleteLostOrUpdateApplication(null, BookingTypeCodes.LOST_FORGOTTEN_UIN.toString());
	}

	@Test(expected = PreRegistrationException.class)
	public void testDeleteLostOrUpdateApplicationPreRegistrationException2() {
		applicationService.deleteLostOrUpdateApplication(null, BookingTypeCodes.UPDATE_REGISTRATION.toString());
	}

	@Test(expected = InvalidDateFormatException.class)
	public void testgetBookingsForRegCenterInvalidDateFormatException() {
		String regCenterId = "10003";
		applicationService.getBookingsForRegCenter(regCenterId, "23-08-2021", null);
	}

	@Test
	public void testgetBookingsForRegCenter() {
		String regCenterId = "10003";
		List<ApplicationEntity> entity = new ArrayList<ApplicationEntity>();
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId("");
		applicationEntity.setApplicationStatusCode("");
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setBookingDate(LocalDate.now());
		applicationEntity.setBookingStatusCode("");
		applicationEntity.setBookingType("");
		applicationEntity.setContactInfo("");
		applicationEntity.setCrBy("");
		applicationEntity.setCrDtime(LocalDateTime.now());
		applicationEntity.setRegistrationCenterId(regCenterId);
		applicationEntity.setSlotFromTime(LocalTime.now());
		applicationEntity.setSlotToTime(LocalTime.now());
		applicationEntity.setUpdBy("");
		applicationEntity.setUpdDtime(LocalDateTime.now());
		entity.add(applicationEntity);
		Mockito.when(applicationRepository.findByRegistrationCenterIdAndBetweenDate(Mockito.any(), Mockito.any(), Mockito.any()))
				.thenReturn(entity);

		MainResponseDTO<List<ApplicationDetailResponseDTO>> response = applicationService.getBookingsForRegCenter(regCenterId,
				LocalDate.now().toString(), null);
		Assert.assertEquals(response.getResponse().get(0).getApplicationId(), applicationEntity.getApplicationId());

	}
	
	private List<ApplicationEntity> regCenterEntityWithCreator(String regCenterId, String crBy) {
		List<ApplicationEntity> entity = new ArrayList<ApplicationEntity>();
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId("35760478648170");
		applicationEntity.setApplicationStatusCode("");
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setBookingStatusCode("");
		applicationEntity.setBookingType("");
		applicationEntity.setCrBy(crBy);
		applicationEntity.setCrDtime(LocalDateTime.now());
		applicationEntity.setRegistrationCenterId(regCenterId);
		applicationEntity.setSlotFromTime(LocalTime.now());
		applicationEntity.setSlotToTime(LocalTime.now());
		entity.add(applicationEntity);
		return entity;
	}

	/**
	 * A record the migration has not reached still holds the applicant's raw email/phone in cr_by.
	 * That must never reach registration-centre staff in the response.
	 */
	@Test
	public void getBookingsForRegCenterResolvesRawCreatorToCanonicalId() {
		String regCenterId = "10003";
		String canonicalId = "11111111-1111-1111-1111-111111111111";
		Mockito.when(applicationRepository.findByRegistrationCenterIdAndBetweenDate(Mockito.any(), Mockito.any(),
				Mockito.any())).thenReturn(regCenterEntityWithCreator(regCenterId, "applicant@example.com"));
		Mockito.when(userDetailsService.findExistingUserId("applicant@example.com")).thenReturn(canonicalId);

		MainResponseDTO<List<ApplicationDetailResponseDTO>> response = applicationService
				.getBookingsForRegCenter(regCenterId, LocalDate.now().toString(), null);

		Assert.assertEquals(canonicalId, response.getResponse().get(0).getCrBy());
	}

	/** If the raw value has no registry entry the field is dropped — never echoed back as-is. */
	@Test
	public void getBookingsForRegCenterOmitsCreatorWhenUnresolvable() {
		String regCenterId = "10003";
		Mockito.when(applicationRepository.findByRegistrationCenterIdAndBetweenDate(Mockito.any(), Mockito.any(),
				Mockito.any())).thenReturn(regCenterEntityWithCreator(regCenterId, "applicant@example.com"));
		Mockito.when(userDetailsService.findExistingUserId("applicant@example.com")).thenReturn(null);

		MainResponseDTO<List<ApplicationDetailResponseDTO>> response = applicationService
				.getBookingsForRegCenter(regCenterId, LocalDate.now().toString(), null);

		Assert.assertNull(response.getResponse().get(0).getCrBy());
	}

	/**
	 * Rendering a listing must not register identities: the create path issues a blocking
	 * crypto-service call and an insert, which on a legacy dataset would run once per row.
	 */
	@Test
	public void getBookingsForRegCenterNeverRegistersAnIdentity() {
		String regCenterId = "10003";
		Mockito.when(applicationRepository.findByRegistrationCenterIdAndBetweenDate(Mockito.any(), Mockito.any(),
				Mockito.any())).thenReturn(regCenterEntityWithCreator(regCenterId, "applicant@example.com"));
		Mockito.when(userDetailsService.findExistingUserId("applicant@example.com")).thenReturn(null);

		applicationService.getBookingsForRegCenter(regCenterId, LocalDate.now().toString(), null);

		Mockito.verify(userDetailsService, Mockito.never()).getOrCreateInternalUserId(Mockito.anyString());
	}

	@Test
	public void getBookingsForRegCenterTest2() {
		String regCenterId = "10003";
		String appointmentToDate = LocalDate.now().toString();
		List<ApplicationEntity> entity = new ArrayList<ApplicationEntity>();
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId("42342342");
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setBookingDate(LocalDate.now());
		applicationEntity.setCrDtime(LocalDateTime.now());
		applicationEntity.setRegistrationCenterId(regCenterId);
		applicationEntity.setSlotFromTime(LocalTime.now());
		applicationEntity.setSlotToTime(LocalTime.now());
		applicationEntity.setUpdDtime(LocalDateTime.now());
		entity.add(applicationEntity);
		Mockito.when(applicationRepository.findByRegistrationCenterIdAndBetweenDate(Mockito.any(), Mockito.any(), Mockito.any()))
				.thenReturn(entity);

		MainResponseDTO<List<ApplicationDetailResponseDTO>> response = applicationService.getBookingsForRegCenter(regCenterId,
				LocalDate.now().toString(), appointmentToDate);
		Assert.assertEquals(response.getResponse().get(0).getApplicationId(), applicationEntity.getApplicationId());

	}

	@Test
	public void testgetBookingsForRegCenter_invalidNullRegCenterId_shouldThrowException() {
		this.testGetBookingsForRegCenter_invalidRegCenterId(null);
	}

	@Test
	public void testgetBookingsForRegCenter_invalidEmptyRegCenterId_shouldThrowException() {
		this.testGetBookingsForRegCenter_invalidRegCenterId("");
	}

	@Test
	public void testgetBookingsForRegCenter_invalidEmptySpaceRegCenterId_shouldThrowException() {
		this.testGetBookingsForRegCenter_invalidRegCenterId("  ");
	}

	@Test
	public void testgetBookingsForRegCenter_invalidCharsRegCenterId_shouldThrowException() {
		this.testGetBookingsForRegCenter_invalidRegCenterId("10@@#$$003");
	}

	private void testGetBookingsForRegCenter_invalidRegCenterId(String regCenterId) {
		List<ApplicationEntity> entity = new ArrayList<ApplicationEntity>();
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId("42342342");
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setBookingDate(LocalDate.now());
		applicationEntity.setCrDtime(LocalDateTime.now());
		applicationEntity.setRegistrationCenterId(regCenterId);
		applicationEntity.setSlotFromTime(LocalTime.now());
		applicationEntity.setSlotToTime(LocalTime.now());
		applicationEntity.setUpdDtime(LocalDateTime.now());
		entity.add(applicationEntity);
		Mockito.when(applicationRepository.findByRegistrationCenterIdAndBetweenDate(Mockito.any(), Mockito.any(), Mockito.any()))
				.thenReturn(entity);

		InvalidRequestParameterException exception = Assert.assertThrows(
				InvalidRequestParameterException.class,
				() -> applicationService.getBookingsForRegCenter(
						regCenterId,
						LocalDate.now().toString(),
						null
				)
		);
		Assert.assertEquals(ApplicationErrorCodes.PRG_APP_013.getCode(), exception.getErrorCode());
	}

	@Test(expected = RecordNotFoundException.class)
	public void testgetBookingsForRegCenterRecordNotFoundException() {
		String regCenterId = "10003";
		Mockito.when(applicationRepository.findByRegistrationCenterIdAndBetweenDate(Mockito.any(), Mockito.any(), Mockito.any()))
				.thenReturn(null);

		MainResponseDTO<List<ApplicationDetailResponseDTO>> response = applicationService.getBookingsForRegCenter(regCenterId,
				LocalDate.now().toString(), null);

	}

	@Test(expected = InvalidRequestParameterException.class)
	public void testgetBookingsForRegCenterIllegalArgumentException() {
		Mockito.when(applicationRepository.findByRegistrationCenterIdAndBetweenDate(Mockito.any(), Mockito.any(), Mockito.any()))
				.thenThrow(new IllegalArgumentException());

		MainResponseDTO<List<ApplicationDetailResponseDTO>> response = applicationService.getBookingsForRegCenter(null,
				LocalDate.now().toString(),null);
	}

	@Test
	public void testgetAllApplicationsForUser() {
		MainResponseDTO<ApplicationsListDTO> response = applicationService.getAllApplicationsForUser();
		Assert.assertEquals("preReg", response.getId());

	}

	@Test(expected = RecordNotFoundException.class)
	public void testgetAllApplicationsForUserException() {
		Mockito.when(userDetailsService.getUserLookupIds(Mockito.any(), Mockito.anyBoolean()))
				.thenReturn(List.of("test-user"));
		Mockito.when(applicationRepository.findByCreatedByIn(Mockito.anyList())).thenThrow(new RecordNotFoundException(
				ApplicationErrorCodes.PRG_APP_013.getCode(), ApplicationErrorMessages.NO_RECORD_FOUND.getMessage()));
		applicationService.getAllApplicationsForUser();
	}

	@Test(expected = InvalidRequestParameterException.class)
	public void getApplicationStatusExceptionTest() {
		MainResponseDTO<String> response = new MainResponseDTO<String>();
		response.setId("123");
		response.setVersion("11");
		response.setResponsetime(LocalDateTime.now().toString());
		applicationService.getApplicationStatus(allApplicationsId);
	}

	@Test(expected = RecordNotFoundException.class)
	public void getApplicationStatusRecordNotFoundTest() {
		String applicationId = "123";
		MainResponseDTO<String> response = new MainResponseDTO<String>();
		response.setId("123");
		response.setVersion("11");
		response.setResponsetime(LocalDateTime.now().toString());
		applicationService.getApplicationStatus(applicationId);
	}

	@Test
	public void getApplicationStatusTest() {
		String applicationId = "123";
		String applicationBookingStatus = "Success";
		List<ApplicationEntity> entity = new ArrayList<ApplicationEntity>();
		MainResponseDTO<String> responseDTO = new MainResponseDTO<String>();
		ApplicationEntity applicationEntity = new ApplicationEntity();
		responseDTO.setId("123");
		responseDTO.setVersion("11");
		responseDTO.setResponsetime(LocalDateTime.now().toString());
		applicationEntity.setApplicationId(applicationId);
		applicationEntity.setAppointmentDate(LocalDate.now());
		applicationEntity.setBookingStatusCode(applicationBookingStatus);
		applicationEntity.setRegistrationCenterId("123");
		entity.add(applicationEntity);
		responseDTO.setResponse(applicationBookingStatus);
		Mockito.when(applicationRepository.findByApplicationId(Mockito.any())).thenReturn(applicationEntity);
		MainResponseDTO<String> response = applicationService.getApplicationStatus(applicationId);
		Assert.assertEquals(response.getResponse(), "Success");
	}

	@Test
	public void getApplicationStatusAllowsMatchingIndividualTest() {
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId("app-1");
		applicationEntity.setCrBy(getCanonicalUserIdString("resident"));
		applicationEntity.setBookingStatusCode("Booked");
		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(authentication.getPrincipal()).thenReturn(applicationUser);
		Mockito.when(applicationUser.getUserId()).thenReturn("resident");
		List<GrantedAuthority> authorities = new ArrayList<>();
		authorities.add(new SimpleGrantedAuthority("ROLE_INDIVIDUAL"));
		Mockito.when(applicationUser.getAuthorities()).thenReturn((Collection) authorities);
		Mockito.when(applicationRepository.findByApplicationId("app-1")).thenReturn(applicationEntity);

		Assert.assertEquals("Booked", applicationService.getApplicationStatus("app-1").getResponse());
	}

	@Test(expected = PreIdInvalidForUserIdException.class)
	public void getApplicationStatusRejectsMismatchedIndividualTest() {
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId("app-2");
		applicationEntity.setCrBy(getCanonicalUserIdString("owner"));
		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(authentication.getPrincipal()).thenReturn(applicationUser);
		Mockito.when(applicationUser.getUserId()).thenReturn("intruder");
		List<GrantedAuthority> authorities = new ArrayList<>();
		authorities.add(new SimpleGrantedAuthority("ROLE_INDIVIDUAL"));
		Mockito.when(applicationUser.getAuthorities()).thenReturn((Collection) authorities);
		Mockito.when(applicationRepository.findByApplicationId("app-2")).thenReturn(applicationEntity);

		applicationService.getApplicationStatus("app-2");
	}

	@Test
	public void deleteLostOrUpdateBookedApplicationTest() throws Exception {
		String applicationId = "4665";
		ApplicationEntity applicationEntity = new ApplicationEntity();
		applicationEntity.setApplicationId(applicationId);
		applicationEntity.setCrBy(getCanonicalUserIdString("4665"));
		applicationEntity.setBookingStatusCode(StatusCodes.BOOKED.getCode());
		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(authentication.getPrincipal()).thenReturn(applicationUser);
		Mockito.when(applicationUser.getUserId()).thenReturn("4665");
		Mockito.when(applicationUser.getUsername()).thenReturn("4665");
		Mockito.when(serviceUtil.findApplicationById(Mockito.any())).thenReturn(applicationEntity);
		Mockito.when(validationUtil.requstParamValidator(Mockito.any())).thenReturn(true);
		MainResponseDTO<DeleteBookingDTO> deleteBooking = new MainResponseDTO<>();
		DeleteBookingDTO dto = new DeleteBookingDTO();
		dto.setPreRegistrationId(applicationId);
		deleteBooking.setResponse(dto);
		Mockito.when(serviceUtil.deleteBooking(applicationId)).thenReturn(deleteBooking);
		Mockito.doNothing().when(serviceUtil).deleteApplicationFromApplications(applicationId);
		assertNotNull(applicationService.deleteLostOrUpdateApplication(applicationId,
				BookingTypeCodes.LOST_FORGOTTEN_UIN.toString()));
	}

	@Test
	public void getAllApplicationsForUserWithRecordsTest() {
		AuthUserDetails applicationUser = Mockito.mock(AuthUserDetails.class);
		Authentication authentication = Mockito.mock(Authentication.class);
		SecurityContext securityContext = Mockito.mock(SecurityContext.class);
		Mockito.when(securityContext.getAuthentication()).thenReturn(authentication);
		SecurityContextHolder.setContext(securityContext);
		Mockito.when(authentication.getPrincipal()).thenReturn(applicationUser);
		Mockito.when(applicationUser.getUserId()).thenReturn("resident");
		Mockito.when(userDetailsService.getUserLookupIds(Mockito.any(), Mockito.anyBoolean()))
				.thenReturn(List.of("lookup"));
		ApplicationEntity entity = new ApplicationEntity();
		entity.setApplicationId("app-1");
		Mockito.when(applicationRepository.findByCreatedByIn(Mockito.anyList())).thenReturn(List.of(entity));
		MainResponseDTO<ApplicationsListDTO> response = applicationService.getAllApplicationsForUser();
		Assert.assertEquals(1, response.getResponse().getAllApplications().size());
	}

	@Test
	public void getAllApplicationsForUserOmitsRawOwnershipColumnsWithoutMutatingStoredEntities() {
		Mockito.when(userDetailsService.getUserLookupIds(Mockito.any(), Mockito.anyBoolean()))
				.thenReturn(List.of("lookup"));
		ApplicationEntity storedEntity = new ApplicationEntity();
		storedEntity.setApplicationId("app-1");
		storedEntity.setCrBy("applicant@example.com");
		storedEntity.setUpdBy("applicant@example.com");
		storedEntity.setContactInfo("applicant@example.com");
		Mockito.when(applicationRepository.findByCreatedByIn(Mockito.anyList())).thenReturn(List.of(storedEntity));
		Mockito.when(userDetailsService.findExistingUserId("applicant@example.com")).thenReturn(null);

		MainResponseDTO<ApplicationsListDTO> response = applicationService.getAllApplicationsForUser();

		ApplicationEntity listed = response.getResponse().getAllApplications().get(0);
		Assert.assertNull(listed.getCrBy());
		Assert.assertNull(listed.getUpdBy());
		Assert.assertNull(listed.getContactInfo());
		Assert.assertEquals("app-1", listed.getApplicationId());
		Assert.assertEquals("applicant@example.com", storedEntity.getCrBy());
		Assert.assertEquals("applicant@example.com", storedEntity.getContactInfo());
	}

	@Test
	public void getAllApplicationsForUserReturnsCanonicalOwnershipIds() {
		String legacyOwner = "applicant@example.com";
		String canonicalId = UUID.randomUUID().toString();
		ApplicationEntity storedEntity = new ApplicationEntity();
		storedEntity.setApplicationId("app-1");
		storedEntity.setCrBy(legacyOwner);
		storedEntity.setUpdBy(legacyOwner);
		storedEntity.setContactInfo(legacyOwner);
		Mockito.when(userDetailsService.getUserLookupIds(Mockito.any(), Mockito.anyBoolean()))
				.thenReturn(List.of(canonicalId));
		Mockito.when(applicationRepository.findByCreatedByIn(Mockito.anyList()))
				.thenReturn(List.of(storedEntity));
		Mockito.when(userDetailsService.findExistingUserId(legacyOwner)).thenReturn(canonicalId);

		MainResponseDTO<ApplicationsListDTO> response = applicationService.getAllApplicationsForUser();

		ApplicationEntity listed = response.getResponse().getAllApplications().get(0);
		Assert.assertEquals(canonicalId, listed.getCrBy());
		Assert.assertEquals(canonicalId, listed.getUpdBy());
		Assert.assertEquals(canonicalId, listed.getContactInfo());
	}

}
