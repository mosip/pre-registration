package io.mosip.preregistration.core.util;

import static io.mosip.preregistration.core.constant.PreRegCoreConstant.LOGGER_ID;
import static io.mosip.preregistration.core.constant.PreRegCoreConstant.LOGGER_IDTYPE;
import static io.mosip.preregistration.core.constant.PreRegCoreConstant.LOGGER_SESSIONID;

import java.io.IOException;
import java.util.Date;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.DateUtils2;
import io.mosip.preregistration.core.code.RequestCodes;
import io.mosip.preregistration.core.common.dto.BookingRegistrationDTO;
import io.mosip.preregistration.core.common.dto.KeyValuePairDto;
import io.mosip.preregistration.core.common.dto.MainResponseDTO;
import io.mosip.preregistration.core.common.dto.NotificationDTO;
import io.mosip.preregistration.core.common.dto.NotificationResponseDTO;
import io.mosip.preregistration.core.common.dto.RequestWrapper;
import io.mosip.preregistration.core.common.dto.ResponseWrapper;
import io.mosip.preregistration.core.common.dto.SMSRequestDTO;
import io.mosip.preregistration.core.config.LoggerConfiguration;
import io.mosip.preregistration.core.exception.RestCallException;

/**
 * @author Sanober Noor
 * @since 1.0.0
 */
@Component
public class NotificationUtil {

	/**
	 * Performs log config for MOSIP Pre-Registration.
	 *
	 * @return log config result
	 */
	private Logger log = LoggerConfiguration.logConfig(NotificationUtil.class);

	@Value("${emailResourse.url}")
	/**
	 * email resourse url used by this Pre-Registration type.
	 */
	private String emailResourseUrl;

	@Value("${smsResourse.url}")
	/**
	 * sms resourse url used by this Pre-Registration type.
	 */
	private String smsResourseUrl;

	@Value("${email.acknowledgement.template}")
	/**
	 * email acknowledgement used by this Pre-Registration type.
	 */
	private String emailAcknowledgement;

	@Value("${email.acknowledgement.subject.template}")
	/**
	 * email acknowledgement subject used by this Pre-Registration type.
	 */
	private String emailAcknowledgementSubject;

	@Value("${cancel.appointment.email.subject}")
	/**
	 * cancel appointment email subject used by this Pre-Registration type.
	 */
	private String cancelAppointmentEmailSubject;

	@Value("${sms.acknowledgement.template}")
	/**
	 * sms acknowledgement used by this Pre-Registration type.
	 */
	private String smsAcknowledgement;

	@Value("${cancel.appoinment.template}")
	/**
	 * cancel appoinment used by this Pre-Registration type.
	 */
	private String cancelAppoinment;

	@Value("${booking.resource.url}")
	/**
	 * get appointment resourse url used by this Pre-Registration type.
	 */
	private String getAppointmentResourseUrl;

	@Autowired
	/**
	 * template util used by this Pre-Registration type.
	 */
	private TemplateUtil templateUtil;

	@Qualifier("selfTokenRestTemplate")
	@Autowired
	RestTemplate restTemplate;

	@Value("${mosip.utc-datetime-pattern}")
	/**
	 * date time format used by this Pre-Registration type.
	 */
	private String dateTimeFormat;

	/**
	 * Performs notify for MOSIP Pre-Registration.
	 *
	 * @param notificationType notification type used by notify
	 * @param acknowledgementDTO acknowledgement dto used by notify
	 * @param file file used by notify
	 * @param bookingType booking type used by notify
	 * @return notify result
	 * @throws IOException when the operation cannot complete
	 */
	public MainResponseDTO<NotificationResponseDTO> notify(String notificationType, NotificationDTO acknowledgementDTO,
			MultipartFile file, String bookingType) throws IOException {

		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In notify method of NotificationUtil service:" + notificationType);

		MainResponseDTO<NotificationResponseDTO> response = new MainResponseDTO<>();
		if (notificationType.equals(RequestCodes.SMS)) {
			response = smsNotification(bookingType, acknowledgementDTO);
		}
		if (notificationType.equals(RequestCodes.EMAIL)) {
			response = emailNotification(bookingType, acknowledgementDTO, null);
		}

		return response;
	}

	/**
	 * This method will send the email notification to the user
	 * 
	 * @param acknowledgementDTO
	 * @param file
	 * @return
	 * @throws IOException
	 */
	public MainResponseDTO<NotificationResponseDTO> emailNotification(String bookingType,
			NotificationDTO acknowledgementDTO, MultipartFile file) throws IOException {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In emailNotification method of NotificationUtil service");
		HttpEntity<byte[]> doc = null;
		String fileText = null;
		if (file != null) {
			LinkedMultiValueMap<String, String> pdfHeaderMap = new LinkedMultiValueMap<>();
			pdfHeaderMap.add("Content-disposition",
					"form-data; name=attachments; filename=" + file.getOriginalFilename());
			pdfHeaderMap.add("Content-type", "text/plain");
			doc = new HttpEntity<>(file.getBytes(), pdfHeaderMap);
		}

		ResponseEntity<ResponseWrapper<NotificationResponseDTO>> resp = null;
		MainResponseDTO<NotificationResponseDTO> response = new MainResponseDTO<>();
		String mergeTemplate = null;
		for (KeyValuePairDto keyValuePair : acknowledgementDTO.getFullName()) {
			if (acknowledgementDTO.getIsBatch()) {
				fileText = templateUtil.getTemplate(keyValuePair.getKey(), cancelAppoinment);
//				fileText.concat(System.lineSeparator() + System.lineSeparator());
			} else {
				fileText = templateUtil.getTemplate(keyValuePair.getKey(), emailAcknowledgement);
//				fileText.concat(System.lineSeparator() + System.lineSeparator());
			}

			String languageWiseTemplate = templateUtil.templateMerge(bookingType, fileText, acknowledgementDTO,
					(String) keyValuePair.getKey());
			if (mergeTemplate == null) {
				mergeTemplate = languageWiseTemplate + System.lineSeparator();
			} else {
				mergeTemplate += System.lineSeparator() + languageWiseTemplate + System.lineSeparator();
			}
		}

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		MultiValueMap<Object, Object> emailMap = new LinkedMultiValueMap<>();
		emailMap.add("attachments", doc);
		emailMap.add("mailContent", mergeTemplate);
		if (acknowledgementDTO.getIsBatch() && cancelAppointmentEmailSubject != null) {
			emailMap.add("mailSubject",
					getEmailSubject(bookingType, acknowledgementDTO, cancelAppointmentEmailSubject));
		} else {
			emailMap.add("mailSubject", getEmailSubject(bookingType, acknowledgementDTO, emailAcknowledgementSubject));
		}
		emailMap.add("mailTo", acknowledgementDTO.getEmailID());
		HttpEntity<MultiValueMap<Object, Object>> httpEntity = new HttpEntity<>(emailMap, headers);
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In emailNotification method of NotificationUtil service emailResourseUrl: " + emailResourseUrl);
		try {
			resp = restTemplate.exchange(emailResourseUrl, HttpMethod.POST, httpEntity,
					new ParameterizedTypeReference<ResponseWrapper<NotificationResponseDTO>>() {
					});
		} catch (RestClientException e) {
			throw new RestCallException(e.getMessage(), e.getCause());
		}

		ResponseWrapper<NotificationResponseDTO> body = resp.getBody();
		NotificationResponseDTO notifierResponse = new NotificationResponseDTO();
		if (body != null) {
			notifierResponse.setMessage(body.getResponse().getMessage());
			notifierResponse.setStatus(body.getResponse().getStatus());
		}
		response.setResponse(notifierResponse);
		response.setResponsetime(getCurrentResponseTime());

		return response;
	}

	/**
	 * This method will give the email subject
	 * 
	 * @param acknowledgementDTO
	 * @param templateTypeCode
	 * @return emailSubject
	 * @throws IOException
	 */
	public String getEmailSubject(String bookingType, NotificationDTO acknowledgementDTO, String templateTypeCode)
			throws IOException {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In getEmailSubject method of NotificationUtil service");
		String emailSubject = "";
		int noOfLang = acknowledgementDTO.getFullName().size();
		for (KeyValuePairDto keyValuePair : acknowledgementDTO.getFullName()) {
			emailSubject = emailSubject + templateUtil.templateMerge(bookingType,
					templateUtil.getTemplate(keyValuePair.getKey(), templateTypeCode), acknowledgementDTO,
					(String) keyValuePair.getKey());
			if (noOfLang > 1) {
				noOfLang--;
				emailSubject = emailSubject + " / ";
			}
		}
		return emailSubject;
	}

	/**
	 * This method will send the sms notification to the user
	 * 
	 * @param acknowledgementDTO
	 * @return
	 * @throws IOException
	 */
	public MainResponseDTO<NotificationResponseDTO> smsNotification(String bookingType,
			NotificationDTO acknowledgementDTO) throws IOException {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In smsNotification method of NotificationUtil service");
		MainResponseDTO<NotificationResponseDTO> response = new MainResponseDTO<>();
		ResponseEntity<ResponseWrapper<NotificationResponseDTO>> resp = null;
		String mergeTemplate = null;
		for (KeyValuePairDto keyValuePair : acknowledgementDTO.getFullName()) {
			String languageWiseTemplate = null;
			if (acknowledgementDTO.getIsBatch()) {
				languageWiseTemplate = templateUtil.templateMerge(bookingType,
						templateUtil.getTemplate(keyValuePair.getKey(), cancelAppoinment), acknowledgementDTO,
						(String) keyValuePair.getKey());
			} else {
				languageWiseTemplate = templateUtil.templateMerge(bookingType,
						templateUtil.getTemplate(keyValuePair.getKey(), smsAcknowledgement), acknowledgementDTO,
						(String) keyValuePair.getKey());
			}
			if (mergeTemplate == null) {
				mergeTemplate = languageWiseTemplate;
			} else {
				mergeTemplate += System.lineSeparator() + languageWiseTemplate;
			}
		}

		SMSRequestDTO smsRequestDTO = new SMSRequestDTO();
		smsRequestDTO.setMessage(mergeTemplate);
		smsRequestDTO.setNumber(acknowledgementDTO.getMobNum());
		RequestWrapper<SMSRequestDTO> req = new RequestWrapper<>();
		req.setRequest(smsRequestDTO);
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);

		HttpEntity<RequestWrapper<SMSRequestDTO>> httpEntity = new HttpEntity<>(req, headers);
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In smsNotification method of NotificationUtil service smsResourseUrl: " + smsResourseUrl);
		resp = restTemplate.exchange(smsResourseUrl, HttpMethod.POST, httpEntity,
				new ParameterizedTypeReference<ResponseWrapper<NotificationResponseDTO>>() {
				});

		ResponseWrapper<NotificationResponseDTO> body = resp.getBody();
		NotificationResponseDTO notifierResponse = new NotificationResponseDTO();
		if (body != null) {
			notifierResponse.setMessage(body.getResponse().getMessage());
			notifierResponse.setStatus(body.getResponse().getStatus());
		}
		response.setResponse(notifierResponse);
		response.setResponsetime(getCurrentResponseTime());
		return response;
	}

	/**
	 * Returns appointment details.
	 *
	 * @param preRegId pre reg id used by get appointment details
	 * @return get appointment details result
	 */
	public MainResponseDTO<BookingRegistrationDTO> getAppointmentDetails(String preRegId) {
		MainResponseDTO<BookingRegistrationDTO> response = new MainResponseDTO<>();
		ResponseEntity<MainResponseDTO<BookingRegistrationDTO>> responseEntity = null;
		String url = getAppointmentResourseUrl + "/appointment/" + preRegId;
		try {
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In callBookingService method of DemographicServiceUtil" + url);
			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.APPLICATION_JSON);
			HttpEntity<?> entity = new HttpEntity<>(headers);
			log.debug(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, entity.toString());
			responseEntity = restTemplate.exchange(url, HttpMethod.GET, entity,
					new ParameterizedTypeReference<MainResponseDTO<BookingRegistrationDTO>>() {
					});
			log.debug(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, responseEntity.toString());
			MainResponseDTO<BookingRegistrationDTO> body = responseEntity.getBody();
			if (body != null) {
				if (body.getErrors() != null && !body.getErrors().isEmpty()) {
					log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, body.getErrors().toString());
					response.setErrors(body.getErrors());
				} else {
					response.setResponse(body.getResponse());
				}
			}
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In call to booking rest service :"
					+ getAppointmentResourseUrl + "/appointment/" + GenericUtil.maskIdentifier(preRegId));
		} catch (Exception ex) {
			log.debug(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"Booking rest call exception " + ExceptionUtils.getStackTrace(ex));
			throw new RestClientException("Rest call failed");
		}
		return response;
	}

	/**
	 * Returns current response time.
	 *
	 * @return get current response time result
	 */
	public String getCurrentResponseTime() {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In getCurrentResponseTime method of NotificationUtil service");
		return DateUtils2.formatDate(new Date(System.currentTimeMillis()), dateTimeFormat);
	}
}
