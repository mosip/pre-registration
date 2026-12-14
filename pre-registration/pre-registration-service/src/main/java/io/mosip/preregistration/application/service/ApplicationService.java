package io.mosip.preregistration.application.service;

import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_SESSIONID;
import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_IDTYPE;
import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_ID;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.mosip.kernel.core.idvalidator.exception.InvalidIDException;
import io.mosip.preregistration.application.exception.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.module.afterburner.AfterburnerModule;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.exception.ExceptionUtils;
import io.mosip.kernel.core.exception.ServiceError;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.DateUtils2;
import io.mosip.kernel.core.util.HMACUtils2;
import io.mosip.preregistration.application.code.RequestCodes;
import io.mosip.preregistration.application.dto.ApplicationDetailResponseDTO;
import io.mosip.preregistration.application.dto.ApplicationRequestDTO;
import io.mosip.preregistration.application.dto.ApplicationResponseDTO;
import io.mosip.preregistration.application.dto.ApplicationsListDTO;
import io.mosip.preregistration.application.dto.DeleteApplicationDTO;
import io.mosip.preregistration.application.dto.UIAuditRequest;
import io.mosip.preregistration.application.errorcodes.ApplicationErrorCodes;
import io.mosip.preregistration.application.errorcodes.ApplicationErrorMessages;
import io.mosip.preregistration.application.exception.util.DemographicExceptionCatcher;
import io.mosip.preregistration.core.common.repository.ApplicationRepostiory;
import io.mosip.preregistration.application.service.util.DemographicServiceUtil;
import io.mosip.preregistration.core.code.ApplicationStatusCode;
import io.mosip.preregistration.core.code.AuditLogVariables;
import io.mosip.preregistration.core.code.BookingTypeCodes;
import io.mosip.preregistration.core.code.EventId;
import io.mosip.preregistration.core.code.EventName;
import io.mosip.preregistration.core.code.EventType;
import io.mosip.preregistration.core.code.StatusCodes;
import io.mosip.preregistration.core.common.dto.AuditRequestDto;
import io.mosip.preregistration.core.common.dto.DeleteBookingDTO;
import io.mosip.preregistration.core.common.dto.MainRequestDTO;
import io.mosip.preregistration.core.common.dto.MainResponseDTO;
import io.mosip.preregistration.core.common.entity.ApplicationEntity;
import io.mosip.preregistration.core.config.LoggerConfiguration;
import io.mosip.preregistration.core.exception.InvalidPreRegistrationIdException;
import io.mosip.preregistration.core.exception.InvalidRequestParameterException;
import io.mosip.preregistration.core.exception.PreIdInvalidForUserIdException;
import io.mosip.preregistration.core.util.AuditLogUtil;
import io.mosip.preregistration.core.util.GenericUtil;
import io.mosip.preregistration.core.util.ValidationUtil;
import io.mosip.preregistration.core.common.service.UserDetailsService;

@Service
/**
 * Business service for application service in MOSIP Pre-Registration.
 */
public class ApplicationService implements ApplicationServiceIntf {

	@Value("${version}")
	/**
	 * version used by this Pre-Registration type.
	 */
	private String version;

	@Autowired
	ApplicationRepostiory applicationRepository;

	@Autowired
	AuditLogUtil auditUtil;

	@Autowired
	ValidationUtil validationUtil;

	@Autowired
	/**
	 * user details service used by this Pre-Registration type.
	 */
	private UserDetailsService userDetailsService;

	/**
	 * ObjectMapper global object creation
	 */
	private ObjectMapper mapper;
	
	/**
	 * Reference for ${lostUinDeleteId} from property file
	 */
	@Value("${mosip.id.preregistration.lostuin.delete}")
	private String lostUinDeleteId;

	/**
	 * Reference for ${updateRegistrationDeleteId} from property file
	 */
	@Value("${mosip.id.preregistration.updateregistration.delete}")
	private String updateRegistrationDeleteId;

	/**
	 * Autowired reference for {@link #DemographicServiceUtil}
	 */
	@Autowired
	private DemographicServiceUtil serviceUtil;

	@Value("${mosip.utc-datetime-pattern}")
	/**
	 * mosip date time format used by this Pre-Registration type.
	 */
	private String mosipDateTimeFormat;

	@Value("${mosip.preregistration.applications.status.get}")
	/**
	 * application status id used by this Pre-Registration type.
	 */
	private String applicationStatusId;

	@Value("${mosip.preregistration.applications.details.get}")
	/**
	 * application details id used by this Pre-Registration type.
	 */
	private String applicationDetailsId;

	@Value("${mosip.preregistration.applications.all.get}")
	/**
	 * all applications id used by this Pre-Registration type.
	 */
	private String allApplicationsId;

	@Value("${mosip.prereg.pii.backward.compatibility:true}")
	/**
	 * pii backward compatibility used by this Pre-Registration type.
	 */
	private boolean piiBackwardCompatibility;
	/**
	 * logger instance
	 */
	private Logger log = LoggerConfiguration.logConfig(ApplicationService.class);

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.application.service.ApplicationServiceIntf#
	 * authUserDetails()
	 */
	@Override
	public AuthUserDetails authUserDetails() {
		return (AuthUserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
	}

	/**
	 * Performs save ui event audit for MOSIP Pre-Registration.
	 *
	 * @param auditRequest audit request used by save ui event audit
	 * @return save ui event audit result
	 */
	public MainResponseDTO<String> saveUIEventAudit(UIAuditRequest auditRequest) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In saveUIEventAudit method");
		MainResponseDTO<String> response = new MainResponseDTO<String>();
		response.setResponsetime(DateTimeFormatter.ofPattern(mosipDateTimeFormat).format(LocalDateTime.now()));
		response.setVersion(version);
		try {
			String description = auditRequest.getDescription();
			if (description != null && description.trim().startsWith("{")) {
				mapper = JsonMapper.builder().addModule(new AfterburnerModule()).build();
				mapper.registerModule(new JavaTimeModule());
				JsonNode node = mapper.readTree(description);
				if (node.hasNonNull("template") && node.hasNonNull("description") && node.hasNonNull("url")) {
					String template = node.get("template").toString();
					String hashedDescription = node.get("description").asText().concat("  ")
							.concat("Request_url :" + node.get("url").asText()).concat("  ")
							.concat("Consent_Text: " + HMACUtils2.digestAsPlainText(template.getBytes()));
					auditRequest.setDescription(hashedDescription);
				}
			}
			AuditRequestDto auditRequestDto = setAuditValues(auditRequest);
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In saveUIEventAudit method saving audit  details for eventName " + auditRequestDto.getEventName());
			auditUtil.saveAuditDetails(auditRequestDto);
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Request audit logged successfully");
			response.setResponse("Audit Logged Successfully");
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Exception error occured while saving audit Request ", ex);
			throw new AuditFailedException(ApplicationErrorCodes.PRG_APP_007.getCode(),
					ApplicationErrorMessages.AUDIT_FAILED.getMessage());
		}

		return response;
	}

	/**
	 * Sets audit values.
	 *
	 * @param auditRequest audit request used by set audit values
	 * @return set audit values result
	 */
	private AuditRequestDto setAuditValues(UIAuditRequest auditRequest) {
		AuditRequestDto auditRequestDto = new AuditRequestDto();
		auditRequestDto.setEventId(EventId.PRE_414.toString());
		auditRequestDto.setEventName(auditRequest.getEventName());
		auditRequestDto.setEventType(EventType.BUSINESS.toString());
		auditRequestDto.setDescription(auditRequest.getDescription());
		auditRequestDto.setId(AuditLogVariables.NO_ID.toString());
		auditRequestDto.setSessionUserId(auditRequest.getActionUserId());
		auditRequestDto.setSessionUserName(auditRequest.getActionUserId());
		auditRequestDto.setModuleId(auditRequest.getModuleId());
		auditRequestDto.setModuleName(auditRequest.getModuleName());
		auditRequestDto.setActionTimeStamp(parseAuditTimestamp(auditRequest.getActionTimeStamp()));
		return auditRequestDto;
	}

	private LocalDateTime parseAuditTimestamp(String value) {
		if (value == null || value.isBlank()) {
			return LocalDateTime.now(ZoneOffset.UTC);
		}
		try {
			return LocalDateTime.parse(value);
		} catch (DateTimeParseException ignored) {
			return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
		}
	}

	/**
	 * Gives application details for the given applicationId, with ownership columns sanitised for
	 * external consumption. See {@link ApplicationServiceIntf#getApplicationInfo(String)}.
	 *
	 * @param applicationId
	 * @return
	 */
	public MainResponseDTO<ApplicationEntity> getApplicationInfo(String applicationId) {
		return fetchApplicationInfo(applicationId, true);
	}

	/**
	 * Gives application details with ownership columns exactly as stored — internal callers only.
	 * See {@link ApplicationServiceIntf#getApplicationInfoInternal(String)}.
	 *
	 * @param applicationId
	 * @return
	 */
	public MainResponseDTO<ApplicationEntity> getApplicationInfoInternal(String applicationId) {
		return fetchApplicationInfo(applicationId, false);
	}

	/**
	 * Performs fetch application info for MOSIP Pre-Registration.
	 *
	 * @param applicationId application id used by fetch application info
	 * @param sanitiseForResponse sanitise for response used by fetch application info
	 * @return fetch application info result
	 */
	private MainResponseDTO<ApplicationEntity> fetchApplicationInfo(String applicationId,
			boolean sanitiseForResponse) {
		MainResponseDTO<ApplicationEntity> response = new MainResponseDTO<ApplicationEntity>();
		response.setId(applicationDetailsId);
		response.setVersion(version);
		response.setResponsetime(DateTimeFormatter.ofPattern(mosipDateTimeFormat).format(LocalDateTime.now()));
		ApplicationEntity applicationEntity = null;
		try {
			if (applicationId == null) {
				throw new InvalidRequestParameterException(ApplicationErrorCodes.PRG_APP_014.getCode(),
						ApplicationErrorMessages.INVALID_REQUEST_APPLICATION_ID.getMessage(), response);
			}
			applicationEntity = applicationRepository.findByApplicationId(applicationId);
			if (applicationEntity == null) {
				throw new RecordNotFoundException(ApplicationErrorCodes.PRG_APP_013.getCode(),
						ApplicationErrorMessages.NO_RECORD_FOUND.getMessage());
			}
			userValidation(applicationEntity);
			log.info("Fetched application info for the Application Id: {}", GenericUtil.maskIdentifier(applicationId));
			response.setResponse(sanitiseForResponse ? responseSafeCopy(applicationEntity) : applicationEntity);
		} catch (Exception ex) {
			log.error("Error while Getting the Application Info for applicationId ", GenericUtil.maskIdentifier(applicationId));
			log.error("Exception trace", ex);
			new DemographicExceptionCatcher().handle(ex, response);
		}
		return response;
	}

	/**
	 * Get all bookings for the given regCenterId in the given appointmentDate
	 * 
	 * @param regCenterId
	 * @param appointmentFromDate
	 * @param appointmentToDate
	 * @return
	 */
	public MainResponseDTO<List<ApplicationDetailResponseDTO>> getBookingsForRegCenter(String regCenterId,
			String appointmentFromDate, String appointmentToDate) {
		MainResponseDTO<List<ApplicationDetailResponseDTO>> mainResponse = new MainResponseDTO<>();
		mainResponse.setId(applicationDetailsId);
		mainResponse.setVersion(version);
		mainResponse.setResponsetime(DateTimeFormatter.ofPattern(mosipDateTimeFormat).format(LocalDateTime.now()));
		List<ApplicationDetailResponseDTO> responseList = new ArrayList<>();
		try {
			this.validateRegistrationCenterId(regCenterId);
			LocalDate appFromDate = LocalDate.parse(appointmentFromDate);
			LocalDate appToDate = null; 
			if (appointmentToDate != null && !"".equals(appointmentToDate.trim())) {
				appToDate = LocalDate.parse(appointmentToDate);
			}
			if (appToDate == null) {
				appToDate = appFromDate;
			}
			List<ApplicationEntity> entity = applicationRepository
					.findByRegistrationCenterIdAndBetweenDate(regCenterId, appFromDate, appToDate);
			if (entity != null) {
				entity.forEach(obj -> {
					ApplicationDetailResponseDTO response = new ApplicationDetailResponseDTO();
					response.setApplicationId(obj.getApplicationId());
					response.setApplicationStatusCode(obj.getApplicationStatusCode());
					response.setAppointmentDate(obj.getAppointmentDate().toString());
					response.setBookingStatusCode(obj.getBookingStatusCode());
					response.setRegistrationCenterId(obj.getRegistrationCenterId());
					response.setSlotFromTime(obj.getSlotFromTime().toString());
					response.setSlotToTime(obj.getSlotToTime().toString());
					response.setCrBy(responseSafeUserId(obj.getEffectiveCrBy()));
					response.setCrDtime(obj.getCrDtime().toString());
					response.setBookingType(obj.getBookingType());
					responseList.add(response);
				});
				mainResponse.setResponse(responseList);

			} else {
				throw new RecordNotFoundException(ApplicationErrorCodes.PRG_APP_012.getCode(),
						ApplicationErrorMessages.NO_RECORD_FOUND.getMessage());
			}
		} catch (InvalidIDException ex) {
			log.error("Illegal Argument exception", ex);
			throw new InvalidRequestParameterException(
					ApplicationErrorCodes.PRG_APP_013.getCode(),
					ApplicationErrorMessages.INVALID_REQUEST_REGISTRATION_CENTER_ID.getMessage(),
					mainResponse
			);
		} catch (RecordNotFoundException ex) {
			log.error("Record Not Found Exception for the request regCenterId and appointmentDate", regCenterId,
					appointmentFromDate);
			log.error("Exception trace", ex);
			throw new RecordNotFoundException(ApplicationErrorCodes.PRG_APP_012.getCode(),
					ApplicationErrorMessages.NO_RECORD_FOUND.getMessage(), mainResponse);
		} catch (IllegalArgumentException ex) {
			log.error("Illegal Argument exception", ex);
			throw new InvalidRequestParameterException(ApplicationErrorCodes.PRG_APP_013.getCode(),
					ApplicationErrorMessages.INVAILD_REQUEST_ARGUMENT.getMessage(), mainResponse);
		} catch (DateTimeParseException ex) {
			log.error("Invaild Date as argument", ex);
			throw new InvalidDateFormatException(ApplicationErrorCodes.PRG_APP_013.getCode(),
					ApplicationErrorMessages.INVAILD_REQUEST_ARGUMENT.getMessage(), mainResponse);
		}

		return mainResponse;
	}

	/**
	 * Copies an application into a detached instance whose ownership columns are safe to serialise.
	 *
	 * <p>{@code getApplicationInfo} returns the entity itself, so every column reaches the caller —
	 * including {@code cr_by}, {@code upd_by} and {@code contact_info}, which hold the applicant's own
	 * email or phone until the migration reaches that row. Sanitising the fetched entity in place is
	 * not an option: {@code open-in-view} leaves it attached for the whole request, so clearing a
	 * field would be flushed as an UPDATE and would destroy the real ownership data. Hence a copy.
	 *
	 * <p>Every other column is carried across unchanged, so the response keeps its existing shape and
	 * only the three identifier fields can differ.
	 */
	private ApplicationEntity responseSafeCopy(ApplicationEntity applicationEntity) {
		ApplicationEntity safeCopy = new ApplicationEntity();
		safeCopy.setApplicationId(applicationEntity.getApplicationId());
		safeCopy.setBookingType(applicationEntity.getBookingType());
		safeCopy.setBookingStatusCode(applicationEntity.getBookingStatusCode());
		safeCopy.setApplicationStatusCode(applicationEntity.getApplicationStatusCode());
		safeCopy.setAppointmentDate(applicationEntity.getAppointmentDate());
		safeCopy.setBookingDate(applicationEntity.getBookingDate());
		safeCopy.setRegistrationCenterId(applicationEntity.getRegistrationCenterId());
		safeCopy.setSlotFromTime(applicationEntity.getSlotFromTime());
		safeCopy.setSlotToTime(applicationEntity.getSlotToTime());
		safeCopy.setCrDtime(applicationEntity.getCrDtime());
		safeCopy.setUpdDtime(applicationEntity.getUpdDtime());
		safeCopy.setCrBy(responseSafeUserId(applicationEntity.getEffectiveCrBy()));
		safeCopy.setUpdBy(responseSafeUserId(applicationEntity.getEffectiveUpdBy()));
		safeCopy.setContactInfo(responseSafeUserId(applicationEntity.getContactInfo()));
		return safeCopy;
	}

	/**
	 * Returns an ownership identifier that is safe to place on an API response.
	 *
	 * <p>The {@code getEffective*} accessors on the entities do <em>not</em> canonicalise — they
	 * return the stored column as-is — so for a record the best-effort migration has not reached yet
	 * they still yield the raw legacy identifier, which is the user's own email or phone. Emitting
	 * that to a caller republishes exactly the PII this refactor removes from the schema.
	 *
	 * <p>Already-canonical values are passed through. A raw value is looked up, never registered:
	 * rendering a record must not create a registry entry, and the create path would issue a blocking
	 * crypto-service call per row of a listing. An identifier with no entry yet therefore yields
	 * {@code null} and the field is omitted — a response missing an id is recoverable, a leaked
	 * identifier is not, and the reconciliation job registers those records on its own schedule.
	 */
	private String responseSafeUserId(String storedUserId) {
		if (storedUserId == null || storedUserId.isBlank()) {
			return storedUserId;
		}
		String trimmedUserId = storedUserId.trim();
		if (GenericUtil.isUuid(trimmedUserId)) {
			return trimmedUserId;
		}
		String resolvedUserId = userDetailsService.findExistingUserId(trimmedUserId);
		if (resolvedUserId == null || !GenericUtil.isUuid(resolvedUserId)) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"Omitting unregistered ownership id from response for masked user "
							+ GenericUtil.maskIdentifier(trimmedUserId));
			return null;
		}
		return resolvedUserId;
	}

	/**
	 * Performs validate registration center id for MOSIP Pre-Registration.
	 *
	 * @param regCenterId reg center id used by validate registration center id
	 */
	private void validateRegistrationCenterId(String regCenterId) {
		boolean isInvalid = (
				(regCenterId == null || regCenterId.trim().isEmpty())
						|| (!regCenterId.matches("\\d+")) // Must contain only digits
		);
		if (isInvalid) {
			throw new InvalidIDException(
					ApplicationErrorCodes.PRG_APP_013.getCode(),
					ApplicationErrorMessages.INVALID_REQUEST_REGISTRATION_CENTER_ID.getMessage()
			);
		}
	}


	/**
	 * This method is used to create the a new application with booking type as
	 * UPDATE_REGISTRATION or LOST_FORGOTTEN_UIN
	 * 
	 * @param request
	 * @param bookingType
	 * @return MainResponseDTO<ApplicationResponseDTO>
	 */
	@SuppressWarnings({ "unchecked" })
	@Override
	public MainResponseDTO<ApplicationResponseDTO> addLostOrUpdateApplication(
			MainRequestDTO<ApplicationRequestDTO> request, String bookingType) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In addLostOrUpdateApplication method of pre-registration service ");
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"Add Application start time : " + DateUtils2.getUTCCurrentDateTimeString());
		MainResponseDTO<ApplicationResponseDTO> mainResponseDTO = null;
		boolean isSuccess = false;
		try {
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "bookingType : " + bookingType);
			mainResponseDTO = (MainResponseDTO<ApplicationResponseDTO>) serviceUtil.getMainResponseDto(request);
			ApplicationRequestDTO applicationRequest = request.getRequest();
			validationUtil.langvalidation(applicationRequest.getLangCode());
			String applicationId = serviceUtil.generateId();
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "applicationId : " + GenericUtil.maskIdentifier(applicationId));
			ApplicationEntity applicationEntity = serviceUtil.saveAndUpdateApplicationEntity(applicationId, bookingType,
					ApplicationStatusCode.SUBMITTED.getApplicationStatusCode(),
					StatusCodes.PENDING_APPOINTMENT.getCode(), authUserDetails().getUserId());
			isSuccess = true;
			ApplicationResponseDTO appplicationResponse = new ApplicationResponseDTO();
			appplicationResponse.setApplicationId(applicationEntity.getApplicationId());
			appplicationResponse.setBookingType(applicationEntity.getBookingType());
			appplicationResponse.setApplicationStatusCode(applicationEntity.getApplicationStatusCode());
			appplicationResponse.setBookingStatusCode(applicationEntity.getBookingStatusCode());
			appplicationResponse.setLangCode(applicationRequest.getLangCode());
			appplicationResponse.setCreatedBy(responseSafeUserId(applicationEntity.getEffectiveCrBy()));
			appplicationResponse.setCreatedDateTime(serviceUtil.getLocalDateString(applicationEntity.getCrDtime()));
			appplicationResponse.setUpdatedBy(responseSafeUserId(applicationEntity.getEffectiveUpdBy()));
			appplicationResponse.setUpdatedDateTime(serviceUtil.getLocalDateString(applicationEntity.getUpdDtime()));
			mainResponseDTO.setResponse(appplicationResponse);
			mainResponseDTO.setResponsetime(serviceUtil.getCurrentResponseTime());
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"Add Application n end time : " + DateUtils2.getUTCCurrentDateTimeString());
		} catch (HttpServerErrorException | HttpClientErrorException e) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, ExceptionUtils.getStackTrace(e));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In pre-registration service of addLostOrUpdateApplication - HttpStatus " + e.getStatusCode());
			List<ServiceError> errorList = ExceptionUtils.getServiceErrorList(e.getResponseBodyAsString());
			new DemographicExceptionCatcher().handle(new DemographicServiceException(errorList, null), mainResponseDTO);
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In pre-registration service of addLostOrUpdateApplication- " + ex.getMessage());
			new DemographicExceptionCatcher().handle(ex, mainResponseDTO);
		} finally {
			if (isSuccess) {
				createAuditValues(EventId.PRE_407.toString(), EventName.PERSIST.toString(),
						EventType.BUSINESS.toString(),
						"Application data is sucessfully saved in the applications table",
						AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			} else {
				createAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
						EventType.SYSTEM.toString(), "Failed to save the Application data",
						AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			}
		}
		return mainResponseDTO;
	}

	/**
	 * This method is used to audit all the demographic events
	 * 
	 * @param eventId
	 * @param eventName
	 * @param eventType
	 * @param description
	 * @param idType
	 */
	public void createAuditValues(String eventId, String eventName, String eventType, String description, String idType,
			String userId, String userName) {
		AuditRequestDto auditRequestDto = new AuditRequestDto();
		auditRequestDto.setEventId(eventId);
		auditRequestDto.setEventName(eventName);
		auditRequestDto.setEventType(eventType);
		auditRequestDto.setDescription(description);
		auditRequestDto.setId(idType);
		auditRequestDto.setSessionUserId(userId);
		auditRequestDto.setSessionUserName(userName);
		auditRequestDto.setModuleId(AuditLogVariables.DEM.toString());
		auditRequestDto.setModuleName(AuditLogVariables.DEMOGRAPHY_SERVICE.toString());
		auditUtil.saveAuditDetails(auditRequestDto);
	}

	/**
	 * This method is used to delete the application with booking type as
	 * UPDATE_REGISTRATION or LOST_FORGOTTEN_UIN
	 * 
	 * @param applicationId
	 * @param bookingType   UPDATE_REGISTRATION or LOST_FORGOTTEN_UIN
	 * @return MainResponseDTO<DeleteApplicationDTO>
	 */
	@Override
	public MainResponseDTO<DeleteApplicationDTO> deleteLostOrUpdateApplication(String applicationId,
			String bookingType) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In deleteLostOrUpdateApplication method of pre-registration service ");
		MainResponseDTO<DeleteApplicationDTO> response = new MainResponseDTO<>();
		DeleteApplicationDTO deleteDto = new DeleteApplicationDTO();
		Map<String, String> requestParamMap = new HashMap<>();
		boolean isDeleteSuccess = false;
		if (bookingType.equals(BookingTypeCodes.LOST_FORGOTTEN_UIN.toString())) {
			response.setId(lostUinDeleteId);
		}
		if (bookingType.equals(BookingTypeCodes.UPDATE_REGISTRATION.toString())) {
			response.setId(updateRegistrationDeleteId);
		}
		response.setVersion(version);
		try {
			requestParamMap.put(RequestCodes.APPLICATION_ID.getCode(), applicationId);
			if (validationUtil.requstParamValidator(requestParamMap)) {
				ApplicationEntity applicationEntity = serviceUtil.findApplicationById(applicationId);
				if (bookingType.equals(BookingTypeCodes.LOST_FORGOTTEN_UIN.toString())
						|| bookingType.equals(BookingTypeCodes.UPDATE_REGISTRATION.toString())) {
					//userValidation(applicationEntity);
			String authUserId = authUserDetails().getUserId();
			String effectiveCrBy = applicationEntity.getEffectiveCrBy() == null ? "" : applicationEntity.getEffectiveCrBy().trim();
			if (!userDetailsService.matchesUser(authUserId, effectiveCrBy, piiBackwardCompatibility)) {
				throw new PreIdInvalidForUserIdException(ApplicationErrorCodes.PRG_APP_015.getCode(),
						ApplicationErrorMessages.INVALID_APPLICATION_ID_FOR_USER.getMessage());
			}	
					if (StatusCodes.BOOKED.getCode().equals(applicationEntity.getBookingStatusCode())) {
						MainResponseDTO<DeleteBookingDTO> deleteBooking = null;
						deleteBooking = serviceUtil.deleteBooking(applicationId);
						if (deleteBooking.getErrors() != null) {
							throw new BookingDeletionFailedException(deleteBooking.getErrors().get(0).getErrorCode(),
									deleteBooking.getErrors().get(0).getMessage());
						}
					}
					serviceUtil.deleteApplicationFromApplications(applicationId);
					deleteDto.setPreRegistrationId(applicationId);
					String deletedBy = userDetailsService.findExistingUserId(authUserId);
					deleteDto.setDeletedBy(deletedBy != null ? deletedBy : authUserId);
					deleteDto.setDeletedDateTime(new Date(System.currentTimeMillis()));
				}
			} else {
				throw new InvalidPreRegistrationIdException(ApplicationErrorCodes.PRG_APP_016.getCode(),
						ApplicationErrorMessages.INVALID_BOOKING_TYPE.getMessage());
			}
			isDeleteSuccess = true;
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In pre-registration deleteLostOrUpdateApplication service- " + ex.getMessage());
			new DemographicExceptionCatcher().handle(ex, response);
		} finally {
			response.setResponsetime(serviceUtil.getCurrentResponseTime());
			if (isDeleteSuccess) {
				createAuditValues(EventId.PRE_403.toString(), EventName.DELETE.toString(),
						EventType.BUSINESS.toString(),
						"Application data is successfully deleted from applications table",
						AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			} else {
				createAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
						EventType.SYSTEM.toString(), "Deletion of Application data failed",
						AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			}
		}

		response.setResponse(deleteDto);
		return response;
	}

	/**
	 * Gives all the application details for the logged in user.
	 * 
	 * @return
	 */
	@Override
	public MainResponseDTO<ApplicationsListDTO> getAllApplicationsForUser() {
		String userId = authUserDetails().getUserId();
		MainResponseDTO<ApplicationsListDTO> response = new MainResponseDTO<ApplicationsListDTO>();
		ApplicationsListDTO applicationsListDTO = new ApplicationsListDTO();
		response.setId(allApplicationsId);
		response.setVersion(version);
		response.setResponsetime(DateTimeFormatter.ofPattern(mosipDateTimeFormat).format(LocalDateTime.now()));
		try {
			List<String> lookupIds = userDetailsService.getUserLookupIds(userId, piiBackwardCompatibility);
			if (lookupIds.isEmpty()) {
				applicationsListDTO.setAllApplications(new ArrayList<>());
				response.setResponse(applicationsListDTO);
				return response;
			}
			List<ApplicationEntity> applicationEntities = applicationRepository.findByCreatedByIn(lookupIds);
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Number of applications found for the current user: "+ applicationEntities.size());
			applicationsListDTO.setAllApplications(applicationEntities.stream().map(this::responseSafeCopy).toList());
			response.setResponse(applicationsListDTO);
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"Error while Getting the Applications for the userId : " + GenericUtil.maskIdentifier(userId));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"Error while Getting the Applications for the userId- " + ExceptionUtils.getStackTrace(ex));
			new DemographicExceptionCatcher().handle(ex, response);
		}
		return response;
	}
	
	/**
	 * This Method is used to fetch status of particular application
	 * 
	 *  @param applicationId
	 * @return response status of the application
	 */
	@Override
	public MainResponseDTO<String> getApplicationStatus(String applicationId) {
		MainResponseDTO<String> response = new MainResponseDTO<String>();
		response.setId(applicationStatusId);
		response.setVersion(version);
		response.setResponsetime(DateTimeFormatter.ofPattern(mosipDateTimeFormat).format(LocalDateTime.now()));
		ApplicationEntity applicationEntity = null;
		String applicationBookingStatus = null;
		try {
			if (applicationId == null) {
				throw new InvalidRequestParameterException(ApplicationErrorCodes.PRG_APP_014.getCode(),
						ApplicationErrorMessages.INVALID_REQUEST_APPLICATION_ID.getMessage(), response);
			}
			applicationEntity = applicationRepository.findByApplicationId(applicationId);
			if (applicationEntity == null) {
				throw new RecordNotFoundException(ApplicationErrorCodes.PRG_APP_013.getCode(),
						ApplicationErrorMessages.NO_RECORD_FOUND.getMessage());
			}
			userValidation(applicationEntity);
			applicationBookingStatus= applicationEntity.getBookingStatusCode();
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Application STATUS : {" + applicationBookingStatus + "} for the Application Id: {"+ GenericUtil.maskIdentifier(applicationId) +"}");
			response.setResponse(applicationBookingStatus);
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Error while Getting the Application Info for applicationId: " + GenericUtil.maskIdentifier(applicationId));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"Error while Getting the Application Info for applicationId- " + ExceptionUtils.getStackTrace(ex));
			new DemographicExceptionCatcher().handle(ex, response);
		}
		return response;
	}

	/**
	 * Performs user validation for MOSIP Pre-Registration.
	 *
	 * @param applicationEntity application entity used by user validation
	 */
	private void userValidation(ApplicationEntity applicationEntity) {
		String authUserId = authUserDetails().getUserId();
		List<String> list = listAuth(authUserDetails().getAuthorities());
		if (list.contains("ROLE_INDIVIDUAL")) {
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In userValidation method of ApplicationService with applicationId "
					+ GenericUtil.maskIdentifier(applicationEntity.getApplicationId()) + " and userID " + GenericUtil.maskIdentifier(authUserId));
			String effectiveCrBy = applicationEntity.getEffectiveCrBy() == null ? "" : applicationEntity.getEffectiveCrBy().trim();
			if (!userDetailsService.matchesUser(authUserId, effectiveCrBy, piiBackwardCompatibility)) {
				throw new PreIdInvalidForUserIdException(ApplicationErrorCodes.PRG_APP_015.getCode(),
						ApplicationErrorMessages.INVALID_APPLICATION_ID_FOR_USER.getMessage());
			}	
		}			
	}

	/**
	 * This method is used to get the list of authorization role
	 * 
	 * @param collection
	 * @return list of auth role
	 */
	private List<String> listAuth(Collection<? extends GrantedAuthority> collection) {
		List<String> listWORole = new ArrayList<>();
		for (GrantedAuthority authority : collection) {
			String s = authority.getAuthority();
			listWORole.add(s);
		}
		return listWORole;
	}
	
	/**
	 * Gives all the application details for the logged in user for the given type.
	 * 
	 * @return
	 */
	@Override
	public MainResponseDTO<ApplicationsListDTO> getAllApplicationsForUserForBookingType(String type) {
		String userId = authUserDetails().getUserId();
		MainResponseDTO<ApplicationsListDTO> response = new MainResponseDTO<ApplicationsListDTO>();
		ApplicationsListDTO applicationsListDTO = new ApplicationsListDTO();
		response.setId(allApplicationsId);
		response.setVersion(version);
		response.setResponsetime(DateTimeFormatter.ofPattern(mosipDateTimeFormat).format(LocalDateTime.now()));
		try {
			if (!type.equalsIgnoreCase(BookingTypeCodes.NEW_PREREGISTRATION.toString())
					&& !type.equalsIgnoreCase(BookingTypeCodes.LOST_FORGOTTEN_UIN.toString())
					&& !type.equalsIgnoreCase(BookingTypeCodes.UPDATE_REGISTRATION.toString())) {
				throw new InvalidPreRegistrationIdException(ApplicationErrorCodes.PRG_APP_016.getCode(),
						ApplicationErrorMessages.INVALID_BOOKING_TYPE.getMessage());

			}
			List<String> lookupIds = userDetailsService.getUserLookupIds(userId, piiBackwardCompatibility);
			if (lookupIds.isEmpty()) {
				applicationsListDTO.setAllApplications(new ArrayList<>());
				response.setResponse(applicationsListDTO);
				return response;
			}
			List<ApplicationEntity> applicationEntities = applicationRepository.findByCreatedByInBookingType(
					lookupIds, type.toUpperCase());
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Number of applications found for the current user: {" + applicationEntities.size() + "} and booking type: {" + type + "}");
			applicationsListDTO.setAllApplications(applicationEntities.stream().map(this::responseSafeCopy).toList());
			response.setResponse(applicationsListDTO);
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"Error while Getting the Application Info for userId: " + GenericUtil.maskIdentifier(userId));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"Error while Getting the Application Info for userId- " + ExceptionUtils.getStackTrace(ex));
			new DemographicExceptionCatcher().handle(ex, response);
		}
		return response;
	}


}
