package io.mosip.preregistration.booking.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.TreeMap;
import java.util.stream.Collectors;

import io.mosip.kernel.core.idvalidator.exception.InvalidIDException;
import jakarta.annotation.PostConstruct;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.preregistration.booking.codes.RequestCodes;
import io.mosip.preregistration.booking.dto.AvailabilityDto;
import io.mosip.preregistration.booking.dto.BookingDataByRegIdDto;
import io.mosip.preregistration.booking.dto.BookingRequestDTO;
import io.mosip.preregistration.booking.dto.BookingStatus;
import io.mosip.preregistration.booking.dto.BookingStatusDTO;
import io.mosip.preregistration.booking.dto.DateTimeDto;
import io.mosip.preregistration.booking.dto.MultiBookingRequest;
import io.mosip.preregistration.booking.dto.MultiBookingRequestDTO;
import io.mosip.preregistration.booking.dto.RegistrationCenterDto;
import io.mosip.preregistration.booking.dto.SlotTimeDto;
import io.mosip.preregistration.booking.entity.AvailibityEntity;
import io.mosip.preregistration.booking.errorcodes.ErrorCodes;
import io.mosip.preregistration.booking.errorcodes.ErrorMessages;
import io.mosip.preregistration.booking.exception.AvailablityNotFoundException;
import io.mosip.preregistration.booking.exception.DemographicGetStatusException;
import io.mosip.preregistration.booking.exception.DemographicStatusUpdationException;
import io.mosip.preregistration.booking.exception.RecordNotFoundException;
import io.mosip.preregistration.booking.exception.util.BookingExceptionCatcher;
import io.mosip.preregistration.booking.repository.impl.BookingDAO;
import io.mosip.preregistration.core.common.service.ApplicationIdentityMigrationService;
import io.mosip.preregistration.booking.service.util.BookingLock;
import io.mosip.preregistration.booking.service.util.BookingServiceUtil;
import io.mosip.preregistration.core.code.AuditLogVariables;
import io.mosip.preregistration.core.code.EventId;
import io.mosip.preregistration.core.code.EventName;
import io.mosip.preregistration.core.code.EventType;
import io.mosip.preregistration.core.code.StatusCodes;
import io.mosip.preregistration.core.common.dto.AuditRequestDto;
import io.mosip.preregistration.core.common.dto.BookingRegistrationDTO;
import io.mosip.preregistration.core.common.dto.CancelBookingResponseDTO;
import io.mosip.preregistration.core.common.dto.DeleteBookingDTO;
import io.mosip.preregistration.core.common.dto.MainRequestDTO;
import io.mosip.preregistration.core.common.dto.MainResponseDTO;
import io.mosip.preregistration.core.common.dto.PreRegIdsByRegCenterIdResponseDTO;
import io.mosip.preregistration.core.common.entity.RegistrationBookingEntity;
import io.mosip.preregistration.core.config.LoggerConfiguration;
import io.mosip.preregistration.core.util.AuditLogUtil;
import io.mosip.preregistration.core.util.UUIDGeneratorUtil;
import io.mosip.preregistration.core.util.ValidationUtil;
import io.mosip.preregistration.core.util.GenericUtil;

/**
 * This class provides the service implementation for Booking application.
 * 
 * @author Kishan Rathore
 * @author Jagadishwari
 * @author Ravi C. Balaji
 * @since 1.0.0
 *
 */
@Component
public class BookingService implements BookingServiceIntf {

	/**
	 * Autowired reference for {@link #serviceUtil}
	 */
	@Autowired
	BookingServiceUtil serviceUtil;

	/**
	 * Best-effort canonical-identity backfill.
	 *
	 * <p><b>Propagation differs by call site, deliberately.</b> The backfill is
	 * annotated {@code REQUIRED}, so in {@link #deleteBooking(String)} - which is
	 * {@code REQUIRES_NEW} - it joins that transaction and rolls back with it,
	 * while {@link #book(String, BookingRequestDTO)} and
	 * {@link #cancelBooking(String, boolean)} are intentionally non-transactional
	 * (see the note on their declarations, which predates this change), so there it
	 * runs in its own short transaction that commits independently of the booking.
	 *
	 * <p>Both are acceptable: the backfill is idempotent, converts only
	 * still-raw values, re-runs on the user's next activity, and is backstopped by
	 * the nightly identity reconciliation job. An independent commit is in fact the
	 * better outcome - the conversion survives even if the surrounding booking
	 * later fails. This class alters no transactional annotation.
	 */
	@Autowired
	private ApplicationIdentityMigrationService applicationIdentityMigrationService;

	/**
	 * Reference for ${preregistration.availability.sync} from property file
	 */
	@Value("${preregistration.availability.sync}")
	int syncDays;

	/**
	 * Reference for ${preregistration.availability.noOfDays} from property file
	 */
	@Value("${preregistration.availability.noOfDays}")
	long displayDays;

	/**
	 * Reference for ${preregistration.booking.offset} from property file
	 */
	@Value("${preregistration.booking.offset}")
	int availabilityOffset;

	@Autowired
	private BookingDAO bookingDAO;

	@Autowired
	private BookingLock bookingLock;

	@Value("${version}")
	String versionUrl;

	@Value("${mosip.preregistration.booking.availability.sync.id}")
	String idUrlSync;

	@Value("${mosip.preregistration.booking.id.book}")
	String idUrlBookAppointment;

	@Value("${mosip.preregistration.booking.fetch.booking.id}")
	String idUrlFetch;

	@Value("${mosip.preregistration.booking.cancel.id}")
	String idUrlCancel;

	@Value("${mosip.preregistration.booking.delete.id}")
	String idUrlDelete;

	@Value("${mosip.preregistration.booking.fetch.availability.id}")
	String idUrlAvailability;

	@Value("${mosip.preregistration.booking.fetchPreidByDate.id}")
	String idUrlBookingByDate;

	@Value("${mosip.preregistration.booking.availability.increase.id}")
	String idUrlIncreaseAvailability;

	@Value("${mosip.preregistration.booking.availability.check.id}")
	String idUrlCheckSlotAvailability;

	@Value("${mosip.preregistration.booking.delete.old.id}")
	String idUrlDeleteOld;

	@Autowired
	private ValidationUtil validationUtil;

	@PostConstruct
	public void setupBookingService() {

	}

	private Logger log = LoggerConfiguration.logConfig(BookingService.class);

	@Autowired
	private AuditLogUtil auditLogUtil;

	public AuthUserDetails authUserDetails() {
		return (AuthUserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * getAvailability(java.lang.String)
	 */
	@Override
	public MainResponseDTO<AvailabilityDto> getAvailability(String regID) {
		log.info("sessionId", "idType", "id", "In getAvailability method of Booking Service");
		MainResponseDTO<AvailabilityDto> response = new MainResponseDTO<>();
		response.setId(idUrlAvailability);
		response.setVersion(versionUrl);
		boolean isSaveSuccess = false;

		LocalDate endDate = LocalDate.now().plusDays(displayDays + availabilityOffset).minusDays(1);
		LocalDate fromDate = LocalDate.now().plusDays(availabilityOffset);
		AvailabilityDto availability = new AvailabilityDto();
		try {
			if (serviceUtil.isValidRegCenter(regID)) {
				int noOfHoliday = 0;
				List<AvailibityEntity> availableEntity = bookingDAO.findAvailability(regID, fromDate, endDate);
				List<DateTimeDto> dateTimeList = new ArrayList<>();
				if (availableEntity == null) {
					throw new RecordNotFoundException(ErrorCodes.PRG_BOOK_RCI_015.getCode(),
							ErrorMessages.NO_TIME_SLOTS_ASSIGNED_TO_THAT_REG_CENTER.getMessage());
				}

				noOfHoliday = getSlot(dateTimeList, noOfHoliday, availableEntity);
				while (noOfHoliday > 0) {
					fromDate = endDate.plusDays(1);
					endDate = endDate.plusDays(noOfHoliday);
					availableEntity = bookingDAO.findAvailability(regID, fromDate, endDate);
					if (availableEntity == null) {
						log.info("sessionId", "idType", "id",
								"There no slots available in case of holidays present in the given date range and no of Holidays is  "
										+ noOfHoliday);
						noOfHoliday = 0;
					} else {
						noOfHoliday = 0;
						noOfHoliday = getSlot(dateTimeList, noOfHoliday, availableEntity);
					}
				}
				availability.setCenterDetails(dateTimeList);
				availability.setRegCenterId(regID);
				isSaveSuccess = true;
			}
		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id", "In getAvailability method of Booking Service- " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		} finally {
			if (isSaveSuccess) {
				setAuditValues(EventId.PRE_401.toString(), EventName.RETRIEVE.toString(), EventType.BUSINESS.toString(),
						"Availability retrieved successfully for booking", AuditLogVariables.MULTIPLE_ID.toString(),
						authUserDetails().getUserId(), authUserDetails().getUsername(), regID);
			} else {
				setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(), EventType.SYSTEM.toString(),
						"Availability failed to get", AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername(), regID);
			}
		}
		response.setResponsetime(serviceUtil.getCurrentResponseTime());
		response.setResponse(availability);
		return response;
	}

	/**
	 * Retrieve number of holidays based on date Time, number of holidays and
	 * available slots
	 * 
	 * @param dateTimeList
	 * @param noOfHoliday
	 * @param availableEntity
	 * @return noOfHoliday
	 */
	public int getSlot(List<DateTimeDto> dateTimeList, int noOfHoliday, List<AvailibityEntity> availableEntity) {
		Map<LocalDate, List<AvailibityEntity>> result = null;
		result = availableEntity.stream().collect(
				Collectors.groupingBy(AvailibityEntity::getRegDate, () -> new TreeMap<>(), Collectors.toList()));
		for (Entry<LocalDate, List<AvailibityEntity>> entity : result.entrySet()) {
			DateTimeDto dateTime = new DateTimeDto();
			noOfHoliday = noOfHoliday
					+ serviceUtil.slotSetter(entity.getKey(), dateTimeList, dateTime, entity.getValue());
		}
		return noOfHoliday;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * bookAppointment(io.mosip.preregistration.core.common.dto.MainRequestDTO,
	 * java.lang.String)
	 */
	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
	public MainResponseDTO<BookingStatusDTO> bookAppointment(MainRequestDTO<BookingRequestDTO> bookingRequestDTOs,
			String preRegistrationId) {
		bookingLock.setDate(bookingRequestDTOs.getRequest().getRegDate());
		bookingLock.setRegistrationCenter(bookingRequestDTOs.getRequest().getRegDate());
		bookingLock.setTimeslot(bookingRequestDTOs.getRequest().getSlotFromTime());
		log.info("sessionId", "idType", "id", "In bookAppointment method of Booking Service");
		MainResponseDTO<BookingStatusDTO> responseDTO = new MainResponseDTO<>();
		responseDTO.setId(idUrlBookAppointment);
		responseDTO.setVersion(versionUrl);
		boolean isSaveSuccess = false;
		synchronized (bookingLock) {

			log.info("Sync block :", GenericUtil.maskIdentifier(preRegistrationId), " Start", "");

			BookingStatusDTO response = new BookingStatusDTO();
			try {
				serviceUtil.assertAppointmentOwner(preRegistrationId);

				BookingRequestDTO bookingRequestDTO = bookingRequestDTOs.getRequest();
				Map<String, String> dateMap = new HashMap<>();
				dateMap.put(RequestCodes.REG_DATE.getCode(), bookingRequestDTO.getRegDate());
				dateMap.put(RequestCodes.FROM_SLOT_TIME.getCode(), bookingRequestDTO.getSlotFromTime());
				dateMap.put(RequestCodes.PRE_REGISTRAION_ID.getCode(), preRegistrationId);
				if (serviceUtil.validateAppointmentDate(dateMap)) {
					/* Getting Status From Demographic */
					String preRegStatusCode = serviceUtil.getApplicationBookingStatus(preRegistrationId);
					log.info("preRegStatusCode : {}", preRegStatusCode);

					if (preRegStatusCode.equals(StatusCodes.APPLICATION_INCOMPLETE.getCode())
							|| preRegStatusCode.equals(StatusCodes.PREFETCHED.getCode())) {

						if (preRegStatusCode.equals(StatusCodes.APPLICATION_INCOMPLETE.getCode())) {
							throw new DemographicGetStatusException(ErrorCodes.PRG_BOOK_RCI_036.getCode(),
									ErrorMessages.APPOINTMENT_CANNOT_BE_BOOKED_FOR_INCOMPLETE_APPLICATION.getMessage());
						} else {
							throw new DemographicGetStatusException(ErrorCodes.PRG_BOOK_RCI_036.getCode(),
									ErrorMessages.APPOINTMENT_CANNOT_BE_BOOKED_FOR_PREFETCHED_APPLICATION.getMessage());
						}

					}

					if (serviceUtil.mandatoryParameterCheck(preRegistrationId, bookingRequestDTO)
							&& serviceUtil.slotTimeValidCheck(preRegistrationId, bookingRequestDTO)) {

						/* Checking the availability of slots */
						checkSlotAvailability(bookingRequestDTO);

						if (preRegStatusCode.equals(StatusCodes.PENDING_APPOINTMENT.getCode())
								|| preRegStatusCode.equals(StatusCodes.CANCELLED.getCode())) {

							/* Creating new booking */
							response = book(preRegistrationId, bookingRequestDTO);

						} else if (preRegStatusCode.equals(StatusCodes.BOOKED.getCode())) {

							/* Concatenating Booking date and slot from time */
							RegistrationBookingEntity bookingEntity = bookingDAO
									.findByPreRegistrationId(preRegistrationId);

							System.out.println("Booking Entity " + bookingEntity);

							BookingRequestDTO oldBooking = new BookingRequestDTO();
							oldBooking.setRegDate(bookingEntity.getRegDate().toString());
							oldBooking.setRegistrationCenterId(bookingEntity.getRegistrationCenterId());
							oldBooking.setSlotFromTime(bookingEntity.getSlotFromTime().toString());
							oldBooking.setSlotToTime(bookingEntity.getSlotToTime().toString());

							String str = bookingEntity.getRegDate() + " " + bookingEntity.getSlotFromTime();
							DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
							LocalDateTime bookedDateTime = LocalDateTime.parse(str, formatter);

							log.info("sessionId", "idType", "id",
									"In bookAppointment method of Booking Service for booking Date Time- "
											+ bookedDateTime);
							/* Time span check for re-book */
							serviceUtil.timeSpanCheckForRebook(bookedDateTime, bookingRequestDTOs.getRequesttime());

							/* Deleting old booking */
							deleteOldBooking(preRegistrationId);

							/* Increase availability */
							increaseAvailability(oldBooking);

							/* Creating new booking */
							response = book(preRegistrationId, bookingRequestDTO);

						} else if (preRegStatusCode.equals(StatusCodes.EXPIRED.getCode())) {

							/* Deleting old booking */
							deleteOldBooking(preRegistrationId);

							/* Creating new booking */
							response = book(preRegistrationId, bookingRequestDTO);
						}

					}

				}
				isSaveSuccess = true;
			} catch (Exception ex) {
				log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
				log.error("sessionId", "idType", "id",
						"In bookAppointment method of Booking Service- " + ex.getMessage());
				new BookingExceptionCatcher().handle(ex, responseDTO);
			} finally {
				if (isSaveSuccess) {
					setAuditValues(EventId.PRE_407.toString(), EventName.PERSIST.toString(),
							EventType.BUSINESS.toString(), "Appointment booked successfully",
							AuditLogVariables.MULTIPLE_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername(), bookingRequestDTOs.getRequest().getRegistrationCenterId());
				} else {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "Appointment failed to book",
							AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername(), bookingRequestDTOs.getRequest().getRegistrationCenterId());
				}
			}
			responseDTO.setResponsetime(serviceUtil.getCurrentResponseTime());
			responseDTO.setResponse(response);
			log.info("Sync block :", GenericUtil.maskIdentifier(preRegistrationId), " End", "");
			return responseDTO;
		}
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * bookMultiAppointment(io.mosip.preregistration.core.common.dto.MainRequestDTO)
	 */
	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
	public MainResponseDTO<BookingStatus> bookMultiAppointment(MainRequestDTO<MultiBookingRequest> bookingRequestDTOs) {

		log.info("sessionId", "idType", "id", "In bookMultiAppointment method of Booking Service");

		bookingLock.setDate(bookingRequestDTOs.getRequest().getBookingRequest().get(0).getRegDate());
		bookingLock.setRegistrationCenter(bookingRequestDTOs.getRequest().getBookingRequest().get(0).getRegDate());
		bookingLock.setTimeslot(bookingRequestDTOs.getRequest().getBookingRequest().get(0).getSlotFromTime());

		synchronized (bookingLock) {
			log.info("Sync block :", GenericUtil.maskIdentifier(
					bookingRequestDTOs.getRequest().getBookingRequest().get(0).getPreRegistrationId()),
					" Start", "");
			MainResponseDTO<BookingStatus> responseDTO = new MainResponseDTO<>();
			BookingStatus response = new BookingStatus();
			responseDTO.setId(idUrlBookAppointment);
			responseDTO.setVersion(versionUrl);
			boolean isSaveSuccess = false;
			List<BookingStatusDTO> respList = new ArrayList<>();
			try {
				for (MultiBookingRequestDTO bookingRequestDTO : bookingRequestDTOs.getRequest().getBookingRequest()) {
					serviceUtil.assertAppointmentOwner(bookingRequestDTO.getPreRegistrationId());
					Map<String, String> dateMap = new HashMap<>();
					dateMap.put(RequestCodes.REG_DATE.getCode(), bookingRequestDTO.getRegDate());
					dateMap.put(RequestCodes.FROM_SLOT_TIME.getCode(), bookingRequestDTO.getSlotFromTime());
					dateMap.put(RequestCodes.PRE_REGISTRAION_ID.getCode(), bookingRequestDTO.getPreRegistrationId());
					if (serviceUtil.validateAppointmentDate(dateMap)) {
						/* Getting Status From Demographic */
						String preRegStatusCode = serviceUtil
								.getApplicationBookingStatus(bookingRequestDTO.getPreRegistrationId());
						log.debug("preRegStatusCode" + preRegStatusCode);

						if (preRegStatusCode.equals(StatusCodes.APPLICATION_INCOMPLETE.getCode())
								|| preRegStatusCode.equals(StatusCodes.PREFETCHED.getCode())) {

							if (preRegStatusCode.equals(StatusCodes.APPLICATION_INCOMPLETE.getCode())) {
								throw new DemographicGetStatusException(ErrorCodes.PRG_BOOK_RCI_036.getCode(),
										ErrorMessages.APPOINTMENT_CANNOT_BE_BOOKED_FOR_INCOMPLETE_APPLICATION
												.getMessage());
							} else {
								throw new DemographicGetStatusException(ErrorCodes.PRG_BOOK_RCI_036.getCode(),
										ErrorMessages.APPOINTMENT_CANNOT_BE_BOOKED_FOR_PREFETCHED_APPLICATION
												.getMessage());
							}

						}

						// Taking one booking request from multiple
						BookingRequestDTO bookingRequest = new BookingRequestDTO();
						bookingRequest.setRegDate(bookingRequestDTO.getRegDate());
						bookingRequest.setRegistrationCenterId(bookingRequestDTO.getRegistrationCenterId());
						bookingRequest.setSlotFromTime(bookingRequestDTO.getSlotFromTime());
						bookingRequest.setSlotToTime(bookingRequestDTO.getSlotToTime());

						if (serviceUtil.mandatoryParameterCheck(bookingRequestDTO.getPreRegistrationId(),
								bookingRequest)
								&& serviceUtil.slotTimeValidCheck(bookingRequestDTO.getPreRegistrationId(),
										bookingRequest)) {

							/* Checking the availability of slots */
							checkSlotAvailability(bookingRequest);

							if (preRegStatusCode.equals(StatusCodes.PENDING_APPOINTMENT.getCode())
									|| preRegStatusCode.equals(StatusCodes.CANCELLED.getCode())) {

								/* Creating new booking */
								respList.add(book(bookingRequestDTO.getPreRegistrationId(), bookingRequest));

							} else if (preRegStatusCode.equals(StatusCodes.BOOKED.getCode())) {

								/* Concatenating Booking date and slot from time */
								RegistrationBookingEntity bookingEntity = bookingDAO
										.findByPreRegistrationId(bookingRequestDTO.getPreRegistrationId());
								BookingRequestDTO oldBooking = new BookingRequestDTO();
								oldBooking.setRegDate(bookingEntity.getRegDate().toString());
								oldBooking.setRegistrationCenterId(bookingEntity.getRegistrationCenterId());
								oldBooking.setSlotFromTime(bookingEntity.getSlotFromTime().toString());
								oldBooking.setSlotToTime(bookingEntity.getSlotToTime().toString());

								String str = bookingEntity.getRegDate() + " " + bookingEntity.getSlotFromTime();
								DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
								LocalDateTime bookedDateTime = LocalDateTime.parse(str, formatter);

								log.info("sessionId", "idType", "id",
										"In bookMultiAppointment method of Booking Service for booking Date Time- "
												+ bookedDateTime);
								/* Time span check for re-book */
								serviceUtil.timeSpanCheckForRebook(bookedDateTime, bookingRequestDTOs.getRequesttime());

								/* Deleting old booking */
								deleteOldBooking(bookingRequestDTO.getPreRegistrationId());

								/* Increase availability */
								increaseAvailability(oldBooking);

								/* Creating new booking */
								respList.add(book(bookingRequestDTO.getPreRegistrationId(), bookingRequest));

							} else if (preRegStatusCode.equals(StatusCodes.EXPIRED.getCode())) {

								/* Deleting old booking */
								deleteOldBooking(bookingRequestDTO.getPreRegistrationId());

								/* Creating new booking */
								respList.add(book(bookingRequestDTO.getPreRegistrationId(), bookingRequest));
							}

						}
					}
				}
				isSaveSuccess = true;
			} catch (Exception ex) {
				log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
				log.error("sessionId", "idType", "id",
						"In bookMultiAppointment method of Booking Service- " + ex.getMessage());
				new BookingExceptionCatcher().handle(ex, responseDTO);
			} finally {
				if (isSaveSuccess) {
					setAuditValues(EventId.PRE_407.toString(), EventName.PERSIST.toString(),
							EventType.BUSINESS.toString(), "Appointment booked successfully",
							AuditLogVariables.MULTIPLE_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername(),
							bookingRequestDTOs.getRequest().getBookingRequest().get(0).getRegistrationCenterId());
				} else {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "Appointment failed to book",
							AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername(),
							bookingRequestDTOs.getRequest().getBookingRequest().get(0).getRegistrationCenterId());
				}
			}
			responseDTO.setResponsetime(serviceUtil.getCurrentResponseTime());
			response.setBookingStatusResponse(respList);
			responseDTO.setResponse(response);
			log.info("Sync block :", GenericUtil.maskIdentifier(
					bookingRequestDTOs.getRequest().getBookingRequest().get(0).getPreRegistrationId()),
					" End", "");
			return responseDTO;
		}
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * getAppointmentDetails(java.lang.String)
	 */
	@Override
	public MainResponseDTO<BookingRegistrationDTO> getAppointmentDetails(String preRegID) {
		log.info("sessionId", "idType", "id", "In getAppointmentDetails method of Booking Service");
		BookingRegistrationDTO bookingRegistrationDTO = new BookingRegistrationDTO();
		MainResponseDTO<BookingRegistrationDTO> responseDto = new MainResponseDTO<>();
		responseDto.setId(idUrlFetch);
		responseDto.setVersion(versionUrl);
		RegistrationBookingEntity entity = null;
		try {
			this.applicationIdValidation(preRegID);
			serviceUtil.assertAppointmentOwner(preRegID);
			serviceUtil.checkApplicationStatus(preRegID);
			entity = bookingDAO.findByPreRegistrationId(preRegID);

			bookingRegistrationDTO.setRegDate(entity.getRegDate().toString());
			bookingRegistrationDTO.setRegistrationCenterId(entity.getRegistrationCenterId());
			bookingRegistrationDTO.setSlotFromTime(entity.getSlotFromTime().toString());
			bookingRegistrationDTO.setSlotToTime(entity.getSlotToTime().toString());
			responseDto.setResponse(bookingRegistrationDTO);

			responseDto.setErrors(null);
			responseDto.setResponsetime(serviceUtil.getCurrentResponseTime());

		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id",
					"In getAppointmentDetails method of Booking Service- " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, responseDto);
		}

		return responseDto;
	}

	private void applicationIdValidation(String applicationId) {
		if (applicationId == null || applicationId.trim().isEmpty()) {
			throw new InvalidIDException(
					ErrorCodes.PRG_BOOK_RCI_022.getCode(),
					"preRegistrationId cannot be empty."
			);
		}
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * cancelAppointment(java.lang.String)
	 */
	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
	public MainResponseDTO<CancelBookingResponseDTO> cancelAppointment(String preRegistrationId) {
		log.info("sessionId", "idType", "id", "In cancelAppointment method of Booking Service");
		MainResponseDTO<CancelBookingResponseDTO> responseDto = new MainResponseDTO<>();
		boolean isBatchUser = false;
		responseDto.setId(idUrlCancel);
		responseDto.setVersion(versionUrl);
		responseDto.setResponse(cancelBooking(preRegistrationId, isBatchUser));

		responseDto.setResponsetime(serviceUtil.getCurrentResponseTime());

		return responseDto;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * cancelAppointmentBatch(java.lang.String)
	 */
	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
	public MainResponseDTO<CancelBookingResponseDTO> cancelAppointmentBatch(String preRegistrationId) {
		log.info("sessionId", "idType", "id", "In cancelAppointment method of Booking Service");
		MainResponseDTO<CancelBookingResponseDTO> responseDto = new MainResponseDTO<>();
		boolean isBatchUser = true;
		responseDto.setId(idUrlCancel);
		responseDto.setVersion(versionUrl);
		responseDto.setResponse(cancelBooking(preRegistrationId, isBatchUser));

		responseDto.setResponsetime(serviceUtil.getCurrentResponseTime());

		return responseDto;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see
	 * io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#book(
	 * java.lang.String,
	 * io.mosip.preregistration.booking.serviceimpl.dto.BookingRequestDTO)
	 */
	@Override
	//Please note that this method is NOT creating a new transaction.
	//@Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
	public BookingStatusDTO book(String preRegistrationId, BookingRequestDTO bookingRequestDTO) {
		log.info("sessionId", "idType", "id", "In book method of Booking Service");
		BookingStatusDTO bookingStatusDTO = new BookingStatusDTO();
		MainResponseDTO<?> response = new MainResponseDTO<>();
		response.setId(idUrlBookAppointment);
		response.setVersion(versionUrl);
		try {
			AvailibityEntity availableEntity;

			availableEntity = bookingDAO.findFirstByRegDateAndRegcntrIdAndFromTimeAndToTime(
					LocalDate.parse(bookingRequestDTO.getRegDate()), bookingRequestDTO.getRegistrationCenterId(),
					LocalTime.parse(bookingRequestDTO.getSlotFromTime()),
					LocalTime.parse(bookingRequestDTO.getSlotToTime()));
			log.info("In Availablity of book method",
					"available slots before update :" + availableEntity.getAvailableKiosks(),
					" for Reg center" + availableEntity.getRegcntrId(),
					" and Date and Time " + availableEntity.getRegDate() + " " + availableEntity.getFromTime());
			if (serviceUtil.isKiosksAvailable(availableEntity)) {
				/* Updating booking */
				RegistrationBookingEntity bookingEntity = bookingDAO.saveRegistrationEntityForBooking(
						serviceUtil.bookingEntitySetter(preRegistrationId, bookingRequestDTO));
				/*
				 * Best-effort backfill: a failure here must never fail the booking. The
				 * booking's own crBy is already canonical at this point, so ownership and
				 * auth are unaffected; missed rows self-heal on the user's next activity and
				 * are swept by the nightly identity reconciliation job.
				 */
				try {
					applicationIdentityMigrationService.migrateRawUserToEffectiveUser(preRegistrationId,
							bookingEntity.getCrBy());
				} catch (Exception migrationEx) {
					log.error("sessionId", "idType", "id",
							"Identity migration failed for preRegistrationId " + GenericUtil.maskIdentifier(preRegistrationId)
									+ ", booking continues - " + migrationEx.getMessage());
					log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(migrationEx));
				}
				/* Reduce Availability */
				availableEntity.setAvailableKiosks(availableEntity.getAvailableKiosks() - 1);
				AvailibityEntity availableUpdate = bookingDAO.updateAvailibityEntity(availableEntity);

				log.info("In Availablity of book method",
						"available slots after upadate :" + availableUpdate.getAvailableKiosks(),
						" for Reg center" + availableUpdate.getRegcntrId(),
						" and Date and Time " + availableUpdate.getRegDate() + " " + availableUpdate.getFromTime());

				/* Updating demographic */
				updateDemographicStatusOrFail(preRegistrationId, StatusCodes.BOOKED.getCode());
				bookingStatusDTO.setBookingMessage("Appointment booked successfully");

			}

		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id", "In book method of Booking Service- " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		}

		return bookingStatusDTO;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * cancelBooking(java.lang.String, boolean)
	 */
	@Override
	//Please note that this method is NOT creating a new transaction.
	//@Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
	public CancelBookingResponseDTO cancelBooking(String preRegistrationId, boolean isBatchUser) {
		log.info("sessionId", "idType", "id", "In cancelBooking method of Booking Service");
		CancelBookingResponseDTO cancelBookingResponseDTO = new CancelBookingResponseDTO();
		MainResponseDTO<?> response = new MainResponseDTO<>();
		response.setId(idUrlCancel);
		response.setVersion(versionUrl);
		boolean isSaveSuccess = false;
		AvailibityEntity availableEntity;
		RegistrationBookingEntity bookingEntity;
		try {
			if (!isBatchUser) {
				serviceUtil.assertAppointmentOwner(preRegistrationId);
			}
			if (serviceUtil.mandatoryParameterCheckforCancel(preRegistrationId)) {
				if (serviceUtil.getDemographicStatusForCancel(preRegistrationId)) {
					/* Getting Booking details */
					bookingEntity = bookingDAO.findByPreRegistrationId(preRegistrationId);

					availableEntity = bookingDAO.findFirstByRegDateAndRegcntrIdAndFromTimeAndToTime(
							bookingEntity.getRegDate(), bookingEntity.getRegistrationCenterId(),
							bookingEntity.getSlotFromTime(), bookingEntity.getSlotToTime());

					/* For batch condition will skip */
					if (!isBatchUser) {
						String str = bookingEntity.getRegDate() + " " + bookingEntity.getSlotFromTime();
						DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
						LocalDateTime bookedDateTime = LocalDateTime.parse(str, formatter);

						serviceUtil.timeSpanCheckForCancle(bookedDateTime);
					}
					/*
					 * Best-effort backfill. The resolved id is not used beyond this call, so
					 * an unresolvable legacy crBy must not block a cancellation.
					 */
					try {
						String effectiveUserId = applicationIdentityMigrationService
								.resolveEffectiveUserId(bookingEntity.getCrBy());
						applicationIdentityMigrationService.migrateRawUserToEffectiveUser(preRegistrationId,
								effectiveUserId);
					} catch (Exception migrationEx) {
						log.error("sessionId", "idType", "id",
								"Identity migration failed for preRegistrationId " + GenericUtil.maskIdentifier(preRegistrationId)
										+ ", cancellation continues - " + migrationEx.getMessage());
						log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(migrationEx));
					}
					/* Deleting the canceled booking */
					// bookingDAO.deleteRegistrationEntity(bookingEntity);
					bookingDAO.deleteByPreRegistrationId(preRegistrationId);

					/* Update the status to Canceled in demographic Table */
					updateDemographicStatusOrFail(preRegistrationId, StatusCodes.CANCELLED.getCode());

					/* No. of Availability. update */
					availableEntity.setAvailableKiosks(availableEntity.getAvailableKiosks() + 1);

					bookingDAO.updateAvailibityEntity(availableEntity);

					cancelBookingResponseDTO.setTransactionId(UUIDGeneratorUtil.generateId());
					cancelBookingResponseDTO
							.setMessage("Appointment for the selected application has been successfully cancelled");

				}
			}
			isSaveSuccess = true;
		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id", "In cancelBooking method of Booking Service- " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		} finally {

			if (isSaveSuccess) {
				setAuditValues(EventId.PRE_402.toString(), EventName.UPDATE.toString(), EventType.BUSINESS.toString(),
						"Booking cancel successfully", AuditLogVariables.MULTIPLE_ID.toString(),
						authUserDetails().getUserId(), authUserDetails().getUsername(), null);
			} else {
				setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(), EventType.SYSTEM.toString(),
						"Booking failed to cancel", AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername(), null);
			}
		}
		return cancelBookingResponseDTO;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * deleteBooking(java.lang.String)
	 */
	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
	public MainResponseDTO<DeleteBookingDTO> deleteBooking(String preregId) {
		log.info("sessionId", "idType", "id", "In deleteIndividual method of pre-registration service ");
		MainResponseDTO<DeleteBookingDTO> response = new MainResponseDTO<>();
		response.setId(idUrlDelete);
		response.setVersion(versionUrl);
		DeleteBookingDTO deleteDto = new DeleteBookingDTO();
		Map<String, String> requestParamMap = new HashMap<>();
		AvailibityEntity availableEntity;
		boolean isSaveSuccess = false;
		try {
			requestParamMap.put(RequestCodes.PRE_REGISTRAION_ID.getCode(), preregId);
			serviceUtil.assertAppointmentOwner(preregId);
			if (validationUtil.requstParamValidator(requestParamMap)
					&& serviceUtil.checkApplicationStatus(preregId)) {
				RegistrationBookingEntity registrationEntityList = bookingDAO.findByPreRegistrationId(preregId);
				/*
				 * Best-effort backfill: a failure here must never fail the deletion. The
				 * backfill resolves each column from its own stored value, so the booking's
				 * own crBy is all it needs.
				 */
				try {
					applicationIdentityMigrationService.migrateRawUserToEffectiveUser(preregId,
							registrationEntityList.getCrBy());
				} catch (Exception migrationEx) {
					log.error("sessionId", "idType", "id", "Identity migration failed for preRegistrationId "
							+ GenericUtil.maskIdentifier(preregId) + ", deletion continues - " + migrationEx.getMessage());
					log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(migrationEx));
				}
				String str = registrationEntityList.getRegDate() + " " + registrationEntityList.getSlotFromTime();
				DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
				LocalDateTime bookedDateTime = LocalDateTime.parse(str, formatter);
				serviceUtil.timeSpanCheckForCancle(bookedDateTime);
				bookingDAO.deleteByPreRegistrationId(preregId);
				availableEntity = bookingDAO.findFirstByRegDateAndRegcntrIdAndFromTimeAndToTime(
						LocalDate.parse(registrationEntityList.getRegDate().toString()),
						registrationEntityList.getRegistrationCenterId(),
						LocalTime.parse(registrationEntityList.getSlotFromTime().toString()),
						LocalTime.parse(registrationEntityList.getSlotToTime().toString()));
				/* No. of Availability. update */
				availableEntity.setAvailableKiosks(availableEntity.getAvailableKiosks() + 1);

				/* Updating slot in DB */
				bookingDAO.updateAvailibityEntity(availableEntity);

				deleteDto.setPreRegistrationId(registrationEntityList.getPreregistrationId());
				deleteDto.setDeletedDateTime(new Date(System.currentTimeMillis()));
				/*
				 * Response-only attribution, resolved after the deletion so it can never
				 * block it. An unresolvable legacy identifier leaves the field unset - it
				 * must never fall back to the raw value, which would put the plaintext
				 * identifier back on the wire. The audit trail is unaffected: it records the
				 * authenticated caller, not this value.
				 */
				try {
					deleteDto.setDeletedBy(applicationIdentityMigrationService
							.resolveEffectiveUserId(registrationEntityList.getCrBy()));
				} catch (Exception resolveEx) {
					log.error("sessionId", "idType", "id", "Could not resolve deletedBy for preRegistrationId "
							+ GenericUtil.maskIdentifier(preregId) + ", field omitted - " + resolveEx.getMessage());
					log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(resolveEx));
				}

			}
			isSaveSuccess = true;
		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id", "In deleteBooking method of Booking Service- " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		} finally {

			if (isSaveSuccess) {
				setAuditValues(EventId.PRE_403.toString(), EventName.DELETE.toString(), EventType.BUSINESS.toString(),
						"Booking deleted successfully", AuditLogVariables.MULTIPLE_ID.toString(),
						authUserDetails().getUserId(), authUserDetails().getUsername(), null);
			} else {
				setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(), EventType.SYSTEM.toString(),
						"Booking failed to delete", AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername(), null);
			}
		}

		response.setResponsetime(serviceUtil.getCurrentResponseTime());
		response.setResponse(deleteDto);
		return response;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * checkSlotAvailability(io.mosip.preregistration.booking.serviceimpl.dto.
	 * BookingRequestDTO)
	 */
	@Override
	public void checkSlotAvailability(BookingRequestDTO bookingRequestDTO) {
		MainResponseDTO<?> response = new MainResponseDTO<>();
		response.setId(idUrlCheckSlotAvailability);
		response.setVersion(versionUrl);
		try {
			List<RegistrationCenterDto> regCenter = serviceUtil.getRegCenterMasterData(
					bookingRequestDTO.getRegistrationCenterId());
			Boolean isValidRegCenter = regCenter.stream()
					.anyMatch(iterate -> iterate.getId().contains(bookingRequestDTO.getRegistrationCenterId()));

			if (!isValidRegCenter) {
				throw new RecordNotFoundException(ErrorCodes.PRG_BOOK_RCI_035.getCode(),
						ErrorMessages.REG_CENTER_ID_NOT_FOUND.getMessage());
			}

			bookingDAO.findRegistrationCenterId(bookingRequestDTO.getRegistrationCenterId());
			AvailibityEntity entity = bookingDAO.findByRegDateAndRegcntrIdAndFromTimeAndToTime(
					LocalDate.parse(bookingRequestDTO.getRegDate()), bookingRequestDTO.getRegistrationCenterId(),
					LocalTime.parse(bookingRequestDTO.getSlotFromTime()),
					LocalTime.parse(bookingRequestDTO.getSlotToTime()));
			log.info("In Availablity", "available slots :" + entity.getAvailableKiosks(),
					" for Reg center" + entity.getRegcntrId(),
					" and Date and Time " + entity.getRegDate() + " " + entity.getFromTime());

			log.info("sessionId", "idType", "id", "In checkSlotAvailability method of Booking Service");
			if (entity.getAvailableKiosks() < 1) {
				throw new AvailablityNotFoundException(ErrorCodes.PRG_BOOK_RCI_002.getCode(),
						ErrorMessages.AVAILABILITY_NOT_FOUND_FOR_THE_SELECTED_TIME.getMessage());
			}
		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id",
					"In checkSlotAvailability method of Booking Service for Exception- " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		}

	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * deleteOldBooking(java.lang.String)
	 */
	@Override
	public boolean deleteOldBooking(String preId) {
		MainResponseDTO<?> response = new MainResponseDTO<>();
		response.setId(idUrlDeleteOld);
		response.setVersion(versionUrl);
		try {
			int count = bookingDAO.deleteByPreRegistrationId(preId);
			if (count > 0) {
				log.info("sessionId", "idType", "id", "In deleteOldBooking method of Booking Service");
				return true;
			}
		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id",
					"In deleteOldBooking method of Booking Service for Exception- " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		}
		return false;

	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * increaseAvailability(io.mosip.preregistration.booking.serviceimpl.dto.
	 * BookingRequestDTO)
	 */
	@Override
	public boolean increaseAvailability(BookingRequestDTO oldBooking) {
		MainResponseDTO<?> response = new MainResponseDTO<>();
		response.setId(idUrlIncreaseAvailability);
		response.setVersion(versionUrl);
		try {
			AvailibityEntity availableEntity;
			availableEntity = bookingDAO.findByRegDateAndRegcntrIdAndFromTimeAndToTime(
					LocalDate.parse(oldBooking.getRegDate()), oldBooking.getRegistrationCenterId(),
					LocalTime.parse(oldBooking.getSlotFromTime()), LocalTime.parse(oldBooking.getSlotToTime()));
			availableEntity.setAvailableKiosks(availableEntity.getAvailableKiosks() + 1);
			bookingDAO.updateAvailibityEntity(availableEntity);
			log.info("sessionId", "idType", "id", "In increaseAvailability method of Booking Service");

		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id",
					"In increaseAvailability method of Booking Service for Exception- " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		}
		return true;

	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * setAuditValues(java.lang.String, java.lang.String, java.lang.String,
	 * java.lang.String, java.lang.String, java.lang.String, java.lang.String,
	 * java.lang.String)
	 */
	@Override
	public void setAuditValues(String eventId, String eventName, String eventType, String description, String idType,
			String userId, String userName, String ref_id) {
		AuditRequestDto auditRequestDto = new AuditRequestDto();
		auditRequestDto.setEventId(eventId);
		auditRequestDto.setEventName(eventName);
		auditRequestDto.setEventType(eventType);
		auditRequestDto.setDescription(description);
		auditRequestDto.setId(idType);
		auditRequestDto.setSessionUserId(userId);
		auditRequestDto.setSessionUserName(userName);
		auditRequestDto.setModuleId(AuditLogVariables.BOOK.toString());
		auditRequestDto.setModuleName(AuditLogVariables.BOOKING_SERVICE.toString());
		auditRequestDto.setId(ref_id);
		auditLogUtil.saveAuditDetails(auditRequestDto);
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.booking.serviceimpl.service.BookingServiceIntf#
	 * getBookedPreRegistrationByDate(java.lang.String, java.lang.String,
	 * java.lang.String)
	 */

	@Override
	public MainResponseDTO<PreRegIdsByRegCenterIdResponseDTO> getBookedPreRegistrationByDate(String fromDateStr,
			String toDateStr, String regCenterId) {
		log.info("sessionId", "idType", "id", "In getBookedPreRegistrationByDate method of booking service ");
		MainResponseDTO<PreRegIdsByRegCenterIdResponseDTO> response = new MainResponseDTO<>();
		response.setId(idUrlBookingByDate);
		response.setVersion(versionUrl);
		try {

			if (toDateStr == null || toDateStr.isEmpty()) {
				toDateStr = fromDateStr;
			}
			String format = "yyyy-MM-dd";
			if (serviceUtil.validateFromDateAndToDate(fromDateStr, toDateStr, format)) {
				DateTimeFormatter parseFormatter = DateTimeFormatter.ofPattern(format);
				LocalDate fromDate = LocalDate.parse(fromDateStr, parseFormatter);
				LocalDate toDate = LocalDate.parse(toDateStr, parseFormatter);
				Map<String, Map<LocalDate, SlotTimeDto>> idsWithSlotTime = new HashMap<String, Map<LocalDate, SlotTimeDto>>();
				List<String> details = bookingDAO.findByBookingDateBetweenAndRegCenterId(fromDate, toDate, regCenterId,
						idsWithSlotTime);
				PreRegIdsByRegCenterIdResponseDTO responseDTO = new PreRegIdsByRegCenterIdResponseDTO();
				responseDTO.setPreRegistrationIds(details);
				responseDTO.setRegistrationCenterId(regCenterId);

				response.setResponse(responseDTO);
			}
		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id",
					"In getPreRegistrationByDate method of pre-registration service - " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		}
		response.setResponsetime(serviceUtil.getCurrentResponseTime());
		response.setId(idUrlBookingByDate);
		response.setVersion(versionUrl);
		response.setErrors(null);
		return response;
	}

	@Override
	public MainResponseDTO<BookingDataByRegIdDto> getBookedPreRegistrations(String fromDateStr, String toDateStr,
			String regCenterId) {
		log.info("sessionId", "idType", "id", "In getBookedPreRegistrations method of booking service ");
		MainResponseDTO<BookingDataByRegIdDto> response = new MainResponseDTO<>();
		response.setId(idUrlBookingByDate);
		response.setVersion(versionUrl);
		try {

			if (toDateStr == null || toDateStr.isEmpty()) {
				toDateStr = fromDateStr;
			}
			String format = "yyyy-MM-dd";
			if (serviceUtil.validateFromDateAndToDate(fromDateStr, toDateStr, format)) {
				DateTimeFormatter parseFormatter = DateTimeFormatter.ofPattern(format);
				LocalDate fromDate = LocalDate.parse(fromDateStr, parseFormatter);
				LocalDate toDate = LocalDate.parse(toDateStr, parseFormatter);
				Map<String, Map<LocalDate, SlotTimeDto>> idsWithSlotTime = new HashMap<String, Map<LocalDate, SlotTimeDto>>();
				bookingDAO.findByBookingDateBetweenAndRegCenterId(fromDate, toDate, regCenterId, idsWithSlotTime);
				BookingDataByRegIdDto responseDTO = new BookingDataByRegIdDto();
				responseDTO.setRegistrationCenterId(regCenterId);
				responseDTO.setIdsWithAppointmentDate(idsWithSlotTime);
				response.setResponse(responseDTO);
			}
		} catch (Exception ex) {
			log.debug("sessionId", "idType", "id", ExceptionUtils.getStackTrace(ex));
			log.error("sessionId", "idType", "id",
					"In getBookedPreRegistrations method of pre-registration service - " + ex.getMessage());
			new BookingExceptionCatcher().handle(ex, response);
		}
		response.setResponsetime(serviceUtil.getCurrentResponseTime());
		response.setId(idUrlBookingByDate);
		response.setVersion(versionUrl);
		response.setErrors(null);
		return response;

	}

	private void updateDemographicStatusOrFail(String preRegistrationId, String status) {
		MainResponseDTO<String> statusResponse = serviceUtil.updateDemographicStatus(preRegistrationId, status);
		if (statusResponse != null
				&& (statusResponse.getErrors() == null || statusResponse.getErrors().isEmpty())) {
			return;
		}
		String message = ErrorMessages.DEMOGRAPHIC_STATUS_UPDATION_FAILED.getMessage();
		if (statusResponse != null && statusResponse.getErrors() != null && !statusResponse.getErrors().isEmpty()
				&& statusResponse.getErrors().get(0).getMessage() != null) {
			message = statusResponse.getErrors().get(0).getMessage();
		}
		throw new DemographicStatusUpdationException(ErrorCodes.PRG_BOOK_RCI_011.getCode(), message);
	}
}
