package io.mosip.preregistration.core.util;

import static io.mosip.preregistration.core.constant.PreRegCoreConstant.LOGGER_ID;
import static io.mosip.preregistration.core.constant.PreRegCoreConstant.LOGGER_IDTYPE;
import static io.mosip.preregistration.core.constant.PreRegCoreConstant.LOGGER_SESSIONID;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;

import jakarta.annotation.PostConstruct;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.preregistration.core.code.AuditLogVariables;
import io.mosip.preregistration.core.common.dto.AuditRequestDto;
import io.mosip.preregistration.core.common.dto.AuditResponseDto;
import io.mosip.preregistration.core.common.dto.RequestWrapper;
import io.mosip.preregistration.core.common.dto.ResponseWrapper;
import io.mosip.preregistration.core.common.service.UserDetailsService;
import io.mosip.preregistration.core.config.LoggerConfiguration;
import io.mosip.preregistration.core.errorcodes.ErrorCodes;
import io.mosip.preregistration.core.errorcodes.ErrorMessages;
import io.mosip.preregistration.core.exception.UserLookupException;
import io.mosip.preregistration.core.exception.util.ParseResponseException;

/**
 * This class is used to connect to the kernel's audit manager & to provide the
 * generic methods to all the pre-registration services.
 * 
 * @author Jagadishwari S
 * @since 1.0.0
 *
 */
@Service
public class AuditLogUtil {
	private Logger log = LoggerConfiguration.logConfig(AuditLogUtil.class);

	/**
	 * Host IP Address
	 */
	String hostIP = "";
	/**
	 * Host Name
	 */
	String hostName = "";

	/**
	 * Autowired reference for {@link #RestTemplate}
	 */
	@Qualifier("selfTokenRestTemplate")
	@Autowired
	RestTemplate restTemplate;

	@Autowired
	private ObjectMapper objectMapper;

	/** Optional: not every module that loads core defines this bean; resolved per call, null when absent. */
	@Autowired
	private ObjectProvider<UserDetailsService> userDetailsServiceProvider;

	@Value("${audit.url}")
	private String auditUrl;

	/**
	 * To Set the Host Ip & Host Name
	 */
	@PostConstruct
	public void getHostDetails() {
		hostIP = getServerIp();
		hostName = getServerName();
	}
	/**
	 * Builds the audit details to be written to the service log. Resident
	 * identifiers are masked with {@link GenericUtil#maskIdentifier(String)}.
	 *
	 * @param auditRequestDto audit request dto used by get audit log details
	 * @return the audit details for the log
	 */
	private String getAuditLogDetails(AuditRequestDto auditRequestDto) {
		return "eventId: " + auditRequestDto.getEventId() + ", moduleId: " + auditRequestDto.getModuleId()
				+ ", id: " + GenericUtil.maskIdentifier(auditRequestDto.getId()) + ", sessionUserId: "
				+ GenericUtil.maskIdentifier(auditRequestDto.getSessionUserId()) + ", sessionUserName: "
				+ GenericUtil.maskIdentifier(auditRequestDto.getSessionUserName());
	}


	/**
	 * This method return ServerIp.
	 *
	 * @return The ServerIp
	 *
	 */
	public String getServerIp() {
		try {
			return InetAddress.getLocalHost().getHostAddress();
		} catch (UnknownHostException e) {
			return "UNKNOWN-HOST";
		}
	}

	/**
	 * This method return Server Host Name.
	 *
	 * @return The ServerName
	 *
	 */
	public String getServerName() {
		try {
			return InetAddress.getLocalHost().getHostName();
		} catch (UnknownHostException e) {
			return "UNKNOWN-HOST";
		}
	}

	public void saveAuditDetails(AuditRequestDto auditRequestDto) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In saveAuditDetails method of AugitLogUtil service - " + getAuditLogDetails(auditRequestDto));

		auditRequestDto.setActionTimeStamp(LocalDateTime.now(ZoneId.of("UTC")));
		auditRequestDto.setApplicationId(AuditLogVariables.MOSIP_1.toString());
		auditRequestDto.setApplicationName(AuditLogVariables.PREREGISTRATION.toString());
		auditRequestDto.setHostIp(hostIP);
		auditRequestDto.setHostName(hostName);
		auditRequestDto.setCreatedBy(AuditLogVariables.SYSTEM.toString());
		if (auditRequestDto.getId() == null || auditRequestDto.getId().toString().isEmpty()) {
			auditRequestDto.setId(AuditLogVariables.NO_ID.toString());
		}
		if (auditRequestDto.getSessionUserId() == null || auditRequestDto.getSessionUserId().isEmpty()) {
			auditRequestDto.setSessionUserId(AuditLogVariables.SYSTEM.toString());
		}
		if (auditRequestDto.getSessionUserName() == null || auditRequestDto.getSessionUserName().isEmpty()) {
			auditRequestDto.setSessionUserName(AuditLogVariables.SYSTEM.toString());
		}
		auditRequestDto.setIdType(AuditLogVariables.PRE_REGISTRATION_ID.toString());
		auditRequestDto.setSessionUserId(resolveSessionUser(auditRequestDto.getSessionUserId()));
		auditRequestDto.setSessionUserName(resolveSessionUser(auditRequestDto.getSessionUserName()));
		callAuditManager(auditRequestDto);
	}

	public boolean callAuditManager(AuditRequestDto auditRequestDto) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In callAuditManager method of AugitLogUtil service - " + getAuditLogDetails(auditRequestDto));

		boolean auditFlag = false;
		try {
			UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(auditUrl);
			RequestWrapper<AuditRequestDto> requestKernel = new RequestWrapper<>();
			requestKernel.setRequest(auditRequestDto);
			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.APPLICATION_JSON);
			HttpEntity<RequestWrapper<AuditRequestDto>> requestEntity = new HttpEntity<>(requestKernel, headers);
			String uriBuilder = builder.build().encode(StandardCharsets.UTF_8).toUriString();

			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In callAuditManager method of AugitLogUtil service auditUrl: " + uriBuilder);
			ResponseEntity<String> responseEntity2 = restTemplate.exchange(uriBuilder, HttpMethod.POST, requestEntity,
					new ParameterizedTypeReference<String>() {
					});
			ResponseWrapper<AuditResponseDto> response = requestBodyExchange(responseEntity2.getBody());
			AuditResponseDto responseDTO = (AuditResponseDto) requestBodyExchangeObject(
					responseToString(response.getResponse()), AuditResponseDto.class);
			auditFlag = responseDTO.isStatus();
		} catch (HttpClientErrorException ex) {
			log.debug(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In callAuditManager method of AugitLogUtil Util for HttpClientErrorException- HttpStatus "
							+ ex.getStatusCode());
		}
		return auditFlag;
	}

	private ResponseWrapper<AuditResponseDto> requestBodyExchange(String serviceResponseBody)
			throws ParseResponseException {
		try {
			return objectMapper.readValue(serviceResponseBody, ResponseWrapper.class);
		} catch (IOException e) {
			throw new ParseResponseException(ErrorCodes.PRG_CORE_REQ_021.getCode(),
					ErrorMessages.ERROR_WHILE_PARSING.getMessage(), null);

		}
	}

	private String responseToString(Object response) {
		try {
			return objectMapper.writeValueAsString(response);
		} catch (JsonProcessingException e) {

			throw new ParseResponseException("", "", null);
		}
	}

	private Object requestBodyExchangeObject(String serviceResponseBody, Class<?> responseClass)
			throws ParseResponseException {
		try {
			objectMapper.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
			return objectMapper.readValue(serviceResponseBody, responseClass);
		} catch (IOException e) {
			log.debug(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, ExceptionUtils.getStackTrace(e));
			throw new ParseResponseException(ErrorCodes.PRG_CORE_REQ_021.getCode(),
					ErrorMessages.ERROR_WHILE_PARSING.getMessage(), null);

		}
	}

	/**
	 * For auditing Login Services
	 * 
	 * @param auditRequestDto
	 * @param token
	 * @return
	 */
	public void saveAuditDetails(AuditRequestDto auditRequestDto, HttpHeaders header) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In saveAuditDetails method of AugitLogUtil service - " + getAuditLogDetails(auditRequestDto));

		auditRequestDto.setActionTimeStamp(LocalDateTime.now(ZoneId.of("UTC")));
		auditRequestDto.setApplicationId(AuditLogVariables.MOSIP_1.toString());
		auditRequestDto.setApplicationName(AuditLogVariables.PREREGISTRATION.toString());
		auditRequestDto.setHostIp(hostIP);
		auditRequestDto.setHostName(hostName);
		auditRequestDto.setCreatedBy(AuditLogVariables.SYSTEM.toString());
		if (auditRequestDto.getId() == null || auditRequestDto.getId().toString().isEmpty()) {
			auditRequestDto.setId(AuditLogVariables.NO_ID.toString());
		}
		if (auditRequestDto.getSessionUserId() == null || auditRequestDto.getSessionUserId().isEmpty()) {
			auditRequestDto.setSessionUserId(AuditLogVariables.SYSTEM.toString());
		}
		if (auditRequestDto.getSessionUserName() == null || auditRequestDto.getSessionUserName().isEmpty()) {
			auditRequestDto.setSessionUserName(AuditLogVariables.SYSTEM.toString());
		}
		auditRequestDto.setIdType(AuditLogVariables.PRE_REGISTRATION_ID.toString());
		auditRequestDto.setSessionUserId(resolveSessionUser(auditRequestDto.getSessionUserId()));
		auditRequestDto.setSessionUserName(resolveSessionUser(auditRequestDto.getSessionUserName()));
		callAuditManager(auditRequestDto, header);
	}

	/**
	 * Keeps raw login identifiers (email/phone) out of the audit log: returns the canonical user UUID,
	 * or a masked value when it cannot be resolved. SYSTEM, blank and UUID values are returned as-is.
	 */
	private String resolveSessionUser(String sessionUser) {
		if (sessionUser == null || sessionUser.isBlank()
				|| AuditLogVariables.SYSTEM.toString().equals(sessionUser)
				|| GenericUtil.isUuid(sessionUser)) {
			return sessionUser;
		}
		UserDetailsService userDetailsService = userDetailsServiceProvider.getIfAvailable();
		if (userDetailsService != null) {
			try {
				String canonicalUserId = userDetailsService.getOrCreateInternalUserId(sessionUser);
				if (canonicalUserId != null && !canonicalUserId.isBlank()) {
					return canonicalUserId;
				}
			} catch (UserLookupException ex) {
				log.warn(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
						"Failed to resolve UUID for audit user");
			}
		}
		return GenericUtil.maskIdentifier(sessionUser);
	}

	/**
	 * For Auditing Login Services
	 * 
	 * @param auditRequestDto
	 * @param token
	 * @return
	 */
	public boolean callAuditManager(AuditRequestDto auditRequestDto, HttpHeaders headers) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In callAuditManager method of AugitLogUtil service - " + getAuditLogDetails(auditRequestDto));

		boolean auditFlag = false;
		try {
			UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(auditUrl);
			RequestWrapper<AuditRequestDto> requestKernel = new RequestWrapper<>();
			requestKernel.setRequest(auditRequestDto);
			HttpEntity<RequestWrapper<AuditRequestDto>> requestEntity = new HttpEntity<>(requestKernel, headers);
			String uriBuilder = builder.build().encode(StandardCharsets.UTF_8).toUriString();

			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In callAuditManager method of AugitLogUtil service auditUrl: " + uriBuilder);
			ResponseEntity<ResponseWrapper<AuditResponseDto>> responseEntity2 = restTemplate.exchange(uriBuilder,
					HttpMethod.POST, requestEntity,
					new ParameterizedTypeReference<ResponseWrapper<AuditResponseDto>>() {
					});
			ResponseWrapper<AuditResponseDto> body = responseEntity2.getBody();
			if (body != null) {
				auditFlag = body.getResponse().isStatus();
			}
		} catch (HttpClientErrorException ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In callAuditManager method of AugitLogUtil Util for HttpClientErrorException- HttpStatus "
							+ ex.getStatusCode());
		}
		return auditFlag;
	}
}