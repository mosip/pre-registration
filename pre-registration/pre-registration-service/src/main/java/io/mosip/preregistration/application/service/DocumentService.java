package io.mosip.preregistration.application.service;

import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_ID;
import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_IDTYPE;
import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_SESSIONID;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.json.simple.parser.ParseException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import io.mosip.commons.khazana.spi.ObjectStoreAdapter;
import io.mosip.kernel.core.authmanager.authadapter.model.AuthUserDetails;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.DateUtils2;
import io.mosip.preregistration.application.code.DocumentStatusMessages;
import io.mosip.preregistration.application.dto.DocumentRequestDTO;
import io.mosip.preregistration.application.dto.DocumentResponseDTO;
import io.mosip.preregistration.application.errorcodes.DocumentErrorCodes;
import io.mosip.preregistration.application.errorcodes.DocumentErrorMessages;
import io.mosip.preregistration.application.exception.DocumentFailedToCopyException;
import io.mosip.preregistration.application.exception.DocumentNotFoundException;
import io.mosip.preregistration.application.exception.FSServerException;
import io.mosip.preregistration.application.exception.InvalidDocumentIdExcepion;
import io.mosip.preregistration.application.exception.RecordFailedToUpdateException;
import io.mosip.preregistration.application.exception.RecordNotFoundException;
import io.mosip.preregistration.application.exception.util.DocumentExceptionCatcher;
import io.mosip.preregistration.application.repository.DocumentDAO;
import io.mosip.preregistration.core.common.service.ApplicationIdentityMigrationService;
import io.mosip.preregistration.core.code.AuditLogVariables;
import io.mosip.preregistration.core.code.EventId;
import io.mosip.preregistration.core.code.EventName;
import io.mosip.preregistration.core.code.EventType;
import io.mosip.preregistration.core.code.RequestCodes;
import io.mosip.preregistration.core.code.StatusCodes;
import io.mosip.preregistration.core.common.dto.AuditRequestDto;
import io.mosip.preregistration.core.common.dto.DemographicResponseDTO;
import io.mosip.preregistration.core.common.dto.DocumentDTO;
import io.mosip.preregistration.core.common.dto.DocumentDeleteResponseDTO;
import io.mosip.preregistration.core.common.dto.DocumentMultipartResponseDTO;
import io.mosip.preregistration.core.common.dto.DocumentsMetaData;
import io.mosip.preregistration.core.common.dto.MainRequestDTO;
import io.mosip.preregistration.core.common.dto.MainResponseDTO;
import io.mosip.preregistration.core.common.entity.DemographicEntity;
import io.mosip.preregistration.core.common.entity.DocumentEntity;
import io.mosip.preregistration.core.config.LoggerConfiguration;
import io.mosip.preregistration.core.exception.EncryptionFailedException;
import io.mosip.preregistration.core.exception.HashingException;
import io.mosip.preregistration.core.exception.InvalidRequestException;
import io.mosip.preregistration.core.util.AuditLogUtil;
import io.mosip.preregistration.core.util.CryptoUtil;
import io.mosip.preregistration.core.util.GenericUtil;
import io.mosip.preregistration.core.util.HashUtill;
import io.mosip.preregistration.core.util.ValidationUtil;

/**
 * This class provides the service implementation for Document
 * 
 * @author Kishan Rathore
 * @author Rajath KR
 * @author Tapaswini Behera
 * @author Jagadishwari S
 * @since 1.0.0
 */
@Component
public class DocumentService implements DocumentServiceIntf {

	/**
	 * Autowired reference for {@link #DocumnetDAO}
	 */
	@Autowired
	private DocumentDAO documnetDAO;

	/**
	 * Reference for ${mosip.preregistration.document.upload.id} from property file
	 */
	@Value("${mosip.preregistration.document.upload.id}")
	private String uploadId;

	/**
	 * Reference for ${mosip.preregistration.document.scan} from property file
	 */
	@Value("${mosip.preregistration.document.scan}")
	private Boolean scanDocument;

	/**
	 * Reference for ${mosip.preregistration.document.copy.id} from property file
	 */
	@Value("${mosip.preregistration.document.copy.id}")
	private String copyId;

	/**
	 * Reference for ${mosip.preregistration.document.fetch.metadata.id} from
	 * property file
	 */
	@Value("${mosip.preregistration.document.fetch.metadata.id}")
	private String fetchMetaDataId;

	/**
	 * Reference for ${mosip.preregistration.document.fetch.content.id} from
	 * property file
	 */
	@Value("${mosip.preregistration.document.fetch.content.id}")
	private String fetchContentId;

	/**
	 * Reference for ${mosip.preregistration.document.delete.id} from property file
	 */
	@Value("${mosip.preregistration.document.delete.id}")
	private String deleteId;

	/**
	 * Reference for ${mosip.preregistration.document.delete.specific.id} from
	 * property file
	 */
	@Value("${mosip.preregistration.document.delete.specific.id}")
	private String deleteSpecificId;

	@Value("${mosip.preregistration.document.update.docrefId.id}")
	/**
	 * update doc ref id used by this Pre-Registration type.
	 */
	private String updateDocRefId;
	/**
	 * Reference for ${version} from property file
	 */
	@Value("${version}")
	private String ver;

	/**
	 * Autowired reference for {@link #FileSystemAdapter}
	 */

	@Value("${mosip.kernel.objectstore.account-name}")
	private String objectStoreAccountName;

	@Qualifier("S3Adapter")
	@Autowired
	/**
	 * object store used by this Pre-Registration type.
	 */
	private ObjectStoreAdapter objectStore;

	/**
	 * Autowired reference for {@link #DocumentServiceUtil}
	 */
	@Autowired
	private io.mosip.preregistration.application.service.util.DocumentServiceUtil serviceUtil;

	/**
	 * Request map to store the id and version and this is to be passed to request
	 * validator method.
	 */
	Map<String, String> requiredRequestMap = new HashMap<>();

	/**
	 * Autowired reference for {@link #AuditLogUtil}
	 */
	@Autowired
	private AuditLogUtil auditLogUtil;

	@Autowired
	/**
	 * crypto util used by this Pre-Registration type.
	 */
	private CryptoUtil cryptoUtil;

	@Autowired
	/**
	 * application identity migration service used by this Pre-Registration type.
	 */
	private ApplicationIdentityMigrationService applicationIdentityMigrationService;

	@Autowired
	ValidationUtil validationUtil;

	/**
	 * Logger configuration for document service
	 */
	private static Logger log = LoggerConfiguration.logConfig(DocumentService.class);

	/**
	 * This method acts as a post constructor to initialize the required request
	 * parameters.
	 */
	public void setup() {
		requiredRequestMap.put("version", ver);
		validationUtil.getAllDocCategoriesAndTypes();
	}

	/**
	 * Performs auth user details for MOSIP Pre-Registration.
	 *
	 * @return auth user details result
	 */
	public AuthUserDetails authUserDetails() {
		return (AuthUserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
	}

	/**
	 * This method is used to upload the document by accepting the JsonString and
	 * MultipartFile
	 * 
	 * @param file               pass the file
	 * @param documentJsonString pass document json
	 * @return ResponseDTO
	 */
	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
	public MainResponseDTO<DocumentResponseDTO> uploadDocument(MultipartFile file, String documentJsonString,
			String preRegistrationId) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In uploadDocument method of document service with preRegistrationId "
						+ GenericUtil.maskIdentifier(preRegistrationId));
		MainResponseDTO<DocumentResponseDTO> responseDto = new MainResponseDTO<>();
		MainRequestDTO<DocumentRequestDTO> docReqDto = null;
		boolean isUploadSuccess = false;
		responseDto.setId(uploadId);
		responseDto.setVersion(ver);
		try {
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"calling serviceUtil createUploadDto  preRegistrationId " + GenericUtil.maskIdentifier(preRegistrationId));
			docReqDto = serviceUtil.createUploadDto(documentJsonString, preRegistrationId);
			responseDto.setId(docReqDto.getId());
			responseDto.setVersion(docReqDto.getVersion());
			requiredRequestMap.put("id", uploadId);
			if (validationUtil.requestValidator(prepareRequestParamMap(docReqDto), requiredRequestMap)) {
				if (scanDocument) {
					serviceUtil.virusScanCheck(file);
				}
				if (serviceUtil.fileSizeCheck(file.getSize()) && serviceUtil.fileExtensionCheck(file)) {
					if (serviceUtil.isPasswordProtectedFile(file)) {
						throw new RecordFailedToUpdateException(DocumentErrorCodes.PRG_PAM_DOC_025.toString(),
								DocumentErrorMessages.PASSWORD_PROTECTION_ERROR.getMessage());
					}
					serviceUtil.isValidRequest(docReqDto.getRequest(), preRegistrationId);
					validationUtil.langvalidation(docReqDto.getRequest().getLangCode());
					log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "calling validationUtil.validateDocuments preRegistrationId "+ GenericUtil.maskIdentifier(preRegistrationId));
					validationUtil.validateDocuments(docReqDto.getRequest().getLangCode(),
							docReqDto.getRequest().getDocCatCode(), docReqDto.getRequest().getDocTypCode(),
							preRegistrationId);
					DocumentResponseDTO docResponseDtos = createDoc(docReqDto.getRequest(), file, preRegistrationId);
					responseDto.setResponse(docResponseDtos);
				}
			}
			isUploadSuccess = true;
			responseDto.setResponsetime(serviceUtil.getCurrentResponseTime());
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Exception "+ ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In uploadDoucment method of document service - "+ ex.getMessage());
			new DocumentExceptionCatcher().handle(ex, responseDto);
		} finally {

			if (isUploadSuccess) {
				setAuditValues(EventId.PRE_404.toString(), EventName.UPLOAD.toString(), EventType.BUSINESS.toString(),
						"Document uploaded & the respective Pre-Registration data is saved in the document table",
						AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			} else {
				setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(), EventType.SYSTEM.toString(),
						"Document upload failed & the respective Pre-Registration data save unsuccessfull ",
						AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			}
		}

		return responseDto;
	}

	/**
	 * This method is used to store the uploaded document into table
	 * 
	 * @param document pass the document
	 * @param file     pass file
	 * @return ResponseDTO
	 * @throws IOException on input errors
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public DocumentResponseDTO createDoc(DocumentRequestDTO document, MultipartFile file, String preRegistrationId)
			throws IOException, EncryptionFailedException {

		DocumentResponseDTO docResponseDto = new DocumentResponseDTO();
		if (serviceUtil.getPreRegInfoRestService(preRegistrationId) != null) {
			DocumentEntity getentity = documnetDAO.findSingleDocument(preRegistrationId, document.getDocCatCode());
			DocumentEntity documentEntity = serviceUtil.dtoToEntity(file, document, authUserDetails().getUserId(),
					preRegistrationId, getentity);
			if (getentity != null) {
				if (isDocumentEntityBookedOrExpiredStatus(getentity)) {
					throw new RecordFailedToUpdateException(DocumentErrorCodes.PRG_PAM_DOC_024.toString(),
							DocumentErrorMessages.DOCUMENT_TABLE_NOTACCESSIBLE_BY_BOOKED_OR_EXPIRED_STATUS
									.getMessage());
				}
				documentEntity.setDocumentId(String.valueOf(getentity.getDocumentId()));
			}
			documentEntity.setDocName(file.getOriginalFilename());
			LocalDateTime encryptedTimestamp = DateUtils2.getUTCCurrentDateTime();
			documentEntity.setEncryptedDateTime(encryptedTimestamp);
			byte[] encryptedDocument = cryptoUtil.encrypt(file.getBytes(), encryptedTimestamp);
			documentEntity.setDocHash(HashUtill.hashUtill(encryptedDocument));
			documentEntity = documnetDAO.saveDocument(documentEntity);
			try {
				applicationIdentityMigrationService.migrateRawUserToEffectiveUser(preRegistrationId,
						documentEntity.getEffectiveCrBy());
			} catch (Exception migrationEx) {
				log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
						"Best-effort identity migration failed after document create for preId: " + GenericUtil.maskIdentifier(preRegistrationId)
								+ ", effectiveCrBy: " + GenericUtil.maskIdentifier(documentEntity.getEffectiveCrBy()));
				log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, ExceptionUtils.getStackTrace(migrationEx));
			}
			String key = documentEntity.getDocCatCode() + "_" + documentEntity.getDocumentId();

			boolean isStoreSuccess = objectStore.putObject(objectStoreAccountName,
					documentEntity.getDemographicEntity().getPreRegistrationId(), null, null, key,
					new ByteArrayInputStream(encryptedDocument));

			if (!isStoreSuccess) {
				throw new FSServerException(DocumentErrorCodes.PRG_PAM_DOC_009.toString(),
						DocumentErrorMessages.DOCUMENT_FAILED_TO_UPLOAD.getMessage());
			}
			docResponseDto.setPreRegistrationId(documentEntity.getDemographicEntity().getPreRegistrationId());
			docResponseDto.setDocId(String.valueOf(documentEntity.getDocumentId()));
			docResponseDto.setDocName(documentEntity.getDocName());
			docResponseDto.setDocCatCode(documentEntity.getDocCatCode());
			docResponseDto.setDocTypCode(documentEntity.getDocTypeCode());
			docResponseDto.setDocFileFormat(FilenameUtils.getExtension(documentEntity.getDocName()));

		}
		return docResponseDto;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see
	 * io.mosip.preregistration.document.service.DocumentServiceIntf#copyDocument(
	 * java.lang.String, java.lang.String, java.lang.String)
	 */
	@Override
	@Transactional(rollbackFor = Exception.class)
	public MainResponseDTO<DocumentResponseDTO> copyDocument(String catCode, String sourcePreId,
			String destinationPreId) {

		String sourceBucketName;
		String sourceKey;
		MainResponseDTO<DocumentResponseDTO> responseDto = new MainResponseDTO<>();
		responseDto.setId(copyId);
		responseDto.setVersion(ver);
		boolean isCopySuccess = false;
		try {
			if (sourcePreId == null || sourcePreId.isEmpty() || destinationPreId == null
					|| destinationPreId.isEmpty()) {
				throw new InvalidRequestException(
						io.mosip.preregistration.core.errorcodes.ErrorCodes.PRG_CORE_REQ_001.toString(),
						io.mosip.preregistration.core.errorcodes.ErrorMessages.MISSING_REQUEST_PARAMETER.getMessage(),
						null);
			} else if (serviceUtil.isValidCatCode(catCode)) {
				boolean sourceStatus = serviceUtil.getPreRegInfoRestService(sourcePreId) != null ? true : false;
				boolean destinationStatus = serviceUtil.getPreRegInfoRestService(destinationPreId) != null ? true
						: false;

				DocumentEntity documentEntity = documnetDAO.findSingleDocument(sourcePreId, catCode);
				DocumentEntity destEntity = documnetDAO.findSingleDocument(destinationPreId, catCode);
				if (documentEntity != null && sourceStatus && destinationStatus) {

					if (!Objects.isNull(destEntity) && isDocumentEntityBookedOrExpiredStatus(destEntity)) {
						throw new RecordFailedToUpdateException(DocumentErrorCodes.PRG_PAM_DOC_024.toString(),
								DocumentErrorMessages.DOCUMENT_TABLE_NOTACCESSIBLE_BY_BOOKED_OR_EXPIRED_STATUS
										.getMessage());
					}

					DocumentEntity copyDocumentEntity = documnetDAO.saveDocument(
							serviceUtil.documentEntitySetter(destinationPreId, documentEntity, destEntity));
					try {
						applicationIdentityMigrationService.migrateRawUserToEffectiveUser(destinationPreId,
								copyDocumentEntity.getEffectiveCrBy());
					} catch (Exception migrationEx) {
						log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
								"Best-effort identity migration failed after document copy for preId: "
										+ GenericUtil.maskIdentifier(destinationPreId) + ", effectiveCrBy: "
										+ GenericUtil.maskIdentifier(copyDocumentEntity.getEffectiveCrBy()));
						log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
								ExceptionUtils.getStackTrace(migrationEx));
					}
					sourceKey = documentEntity.getDocCatCode() + "_" + documentEntity.getDocumentId();
					sourceBucketName = documentEntity.getDemographicEntity().getPreRegistrationId();
					copyFile(copyDocumentEntity, sourceBucketName, sourceKey);
					DocumentResponseDTO documentResponseDTO = new DocumentResponseDTO();
					documentResponseDTO.setPreRegistrationId(destinationPreId);
					documentResponseDTO.setDocId(copyDocumentEntity.getDocumentId());
					documentResponseDTO.setDocName(copyDocumentEntity.getDocName());
					documentResponseDTO.setDocCatCode(copyDocumentEntity.getDocCatCode());
					documentResponseDTO.setDocTypCode(copyDocumentEntity.getDocTypeCode());
					documentResponseDTO.setDocFileFormat(copyDocumentEntity.getDocFileFormat());
					documentResponseDTO.setRefNumber(copyDocumentEntity.getRefNumber());
					responseDto.setResponsetime(serviceUtil.getCurrentResponseTime());
					responseDto.setResponse(documentResponseDTO);
				} else {
					throw new DocumentNotFoundException(DocumentErrorCodes.PRG_PAM_DOC_005.toString(),
							DocumentStatusMessages.DOCUMENT_IS_MISSING.getMessage());
				}
			}
			isCopySuccess = true;

		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Exception "+ ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In copyDoucment method of document service - "+ ex.getMessage());
			new DocumentExceptionCatcher().handle(ex, responseDto);
		} finally {
			if (isCopySuccess) {
				setAuditValues(EventId.PRE_409.toString(), EventName.COPY.toString(), EventType.BUSINESS.toString(),
						"Document copied from source PreId to destination PreId is successfully saved in the document table",
						AuditLogVariables.MULTIPLE_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			} else {
				setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(), EventType.SYSTEM.toString(),
						"Document failed to copy from source PreId to destination PreId ",
						AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			}
		}
		return responseDto;

	}

	/**
	 * This method will copy the file from sourceFile to destinationFile
	 * 
	 * @param copyDocumentEntity
	 * @param sourceBucketName
	 * @param sourceKey
	 */
	public void copyFile(DocumentEntity copyDocumentEntity, String sourceBucketName, String sourceKey) {
		if (copyDocumentEntity == null) {
			throw new DocumentFailedToCopyException(DocumentErrorCodes.PRG_PAM_DOC_011.toString(),
					DocumentErrorMessages.DOCUMENT_FAILED_TO_COPY.getMessage());
		}
		String destinationBucketName = copyDocumentEntity.getDemographicEntity().getPreRegistrationId();
		String destinationKey = copyDocumentEntity.getDocCatCode() + "_" + copyDocumentEntity.getDocumentId();
		try (InputStream sourcefile = objectStore.getObject(objectStoreAccountName, sourceBucketName, null, null,
				sourceKey)) {
			if (sourcefile == null) {
				throw new FSServerException(DocumentErrorCodes.PRG_PAM_DOC_005.toString(),
						DocumentErrorMessages.DOCUMENT_FAILED_TO_FETCH.getMessage());
			}
			// SafeS3InputStream is not rewindable. AWS V4 signing reads the body to hash it,
			// then putObject must reset; that fails with COM-KZN-003 (TC_prereg_CopyDocument_01).
			byte[] sourceBytes = IOUtils.toByteArray(sourcefile);
			boolean isStoreSuccess = objectStore.putObject(objectStoreAccountName, destinationBucketName, null, null,
					destinationKey, new ByteArrayInputStream(sourceBytes));
			if (!isStoreSuccess) {
				throw new FSServerException(DocumentErrorCodes.PRG_PAM_DOC_009.toString(),
						DocumentErrorMessages.DOCUMENT_FAILED_TO_UPLOAD.getMessage());
			}
		} catch (IOException ex) {
			throw new FSServerException(DocumentErrorCodes.PRG_PAM_DOC_009.toString(),
					DocumentErrorMessages.DOCUMENT_FAILED_TO_UPLOAD.getMessage(), ex);
		}
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.document.service.DocumentServiceIntf#
	 * getAllDocumentForPreId(java.lang.String)
	 */
	@Override
	public MainResponseDTO<DocumentsMetaData> getAllDocumentForPreId(String preId) {

		MainResponseDTO<DocumentsMetaData> responseDto = new MainResponseDTO<>();
		responseDto.setId(fetchMetaDataId);
		responseDto.setVersion(ver);
		boolean isRetrieveSuccess = false;
		boolean isDocNotFound = false;
		Map<String, String> requestParamMap = new HashMap<>();
		try {
			requestParamMap.put(RequestCodes.PRE_REGISTRATION_ID, preId);
			if (validationUtil.requstParamValidator(requestParamMap)
					&& serviceUtil.getPreRegInfoRestService(preId) != null) {
				List<DocumentEntity> documentEntities = documnetDAO.findBypreregId(preId);
				responseDto.setResponse(createDocumentResponse(documentEntities));
				responseDto.setResponsetime(serviceUtil.getCurrentResponseTime());
			}
			isRetrieveSuccess = true;

		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Exception "+ ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In getAllDocumentForPreId method of document service - "+ ex.getMessage());
			if (ex instanceof DocumentNotFoundException || ex instanceof RecordNotFoundException) {
				isDocNotFound = true;
				new DocumentExceptionCatcher().handle(ex, responseDto);
			}
		} finally {
			if (isRetrieveSuccess) {
				setAuditValues(EventId.PRE_401.toString(), EventName.RETRIEVE.toString(), EventType.BUSINESS.toString(),
						"Retrieval of document is successfull", AuditLogVariables.MULTIPLE_ID.toString(),
						authUserDetails().getUserId(), authUserDetails().getUsername());
			} else {
				if (isDocNotFound) {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "No documents found for the application",
							AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername());
				} else {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "Retrieval of document is failed",
							AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername());
				}
			}
		}
		return responseDto;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.document.service.DocumentServiceIntf#
	 * getDocumentForDocId(java.lang.String, java.lang.String)
	 */
	@Override
	public MainResponseDTO<DocumentDTO> getDocumentForDocId(String docId, String preId) {

		MainResponseDTO<DocumentDTO> responseDto = new MainResponseDTO<>();
		DocumentDTO docDto = new DocumentDTO();
		responseDto.setId(fetchContentId);
		responseDto.setVersion(ver);
		boolean isRetrieveSuccess = false;
		boolean isDocNotFound = false;
		Map<String, String> requestParamMap = new HashMap<>();
		try {
			requestParamMap.put(RequestCodes.PRE_REGISTRATION_ID, preId);
			if (validationUtil.requstParamValidator(requestParamMap)
					&& serviceUtil.getPreRegInfoRestService(preId) != null) {
				DocumentEntity documentEntity = documnetDAO.findBydocumentId(docId);
				if (!documentEntity.getDemographicEntity().getPreRegistrationId().equals(preId)) {
					throw new InvalidDocumentIdExcepion(DocumentErrorCodes.PRG_PAM_DOC_022.name(),
							DocumentErrorMessages.INVALID_DOCUMENT_ID.getMessage());
				}
				String key = documentEntity.getDocCatCode() + "_" + documentEntity.getDocumentId();
				InputStream sourcefile = objectStore.getObject(objectStoreAccountName,
						documentEntity.getDemographicEntity().getPreRegistrationId(), null, null, key);
				if (sourcefile == null) {
					throw new FSServerException(DocumentErrorCodes.PRG_PAM_DOC_005.toString(),
							DocumentErrorMessages.DOCUMENT_FAILED_TO_FETCH.getMessage());
				}
				byte[] cephBytes = IOUtils.toByteArray(sourcefile);
				if (documentEntity.getDocHash().equals(HashUtill.hashUtill(cephBytes))) {
					docDto.setDocument(cryptoUtil.decrypt(cephBytes, documentEntity.getEncryptedDateTime()));
					responseDto.setResponse(docDto);
				} else {
					log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In dtoSetter method of document service - "+
							io.mosip.preregistration.core.errorcodes.ErrorMessages.HASHING_FAILED.name());
					throw new HashingException(
							io.mosip.preregistration.core.errorcodes.ErrorCodes.PRG_CORE_REQ_010.name(),
							io.mosip.preregistration.core.errorcodes.ErrorMessages.HASHING_FAILED.name());
				}
				responseDto.setResponsetime(serviceUtil.getCurrentResponseTime());
			}
			isRetrieveSuccess = true;

		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Exception "+ ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In getAllDocumentForPreId method of document service - "+ ex.getMessage());
			if (ex instanceof DocumentNotFoundException)
				isDocNotFound = true;
			new DocumentExceptionCatcher().handle(ex, responseDto);
		} finally {
			if (isRetrieveSuccess) {
				setAuditValues(EventId.PRE_401.toString(), EventName.RETRIEVE.toString(), EventType.BUSINESS.toString(),
						"Retrieval of document is successfull", AuditLogVariables.MULTIPLE_ID.toString(),
						authUserDetails().getUserId(), authUserDetails().getUsername());
			} else {
				if (isDocNotFound) {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "No documents found for the application",
							AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername());
				} else {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "Retrieval of document is failed",
							AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername());
				}
			}
		}
		return responseDto;
	}

	/**
	 * This method will set the document Dto from document entity
	 * 
	 * @param entityList
	 * 
	 * @return List<DocumentMultipartResponseDTO>
	 * @throws IOException
	 */
	public DocumentsMetaData createDocumentResponse(List<DocumentEntity> entityList) throws IOException {
		List<DocumentMultipartResponseDTO> allDocRes = new ArrayList<>();
		DocumentsMetaData documentsMetaData = new DocumentsMetaData();
		for (DocumentEntity doc : entityList) {
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Demographic preid: "+ GenericUtil.maskIdentifier(doc.getDemographicEntity().getPreRegistrationId()));

			DocumentMultipartResponseDTO allDocDto = new DocumentMultipartResponseDTO();
			allDocDto.setDocCatCode(doc.getDocCatCode());
			allDocDto.setDocName(doc.getDocName());
			allDocDto.setDocumentId(doc.getDocumentId());
			allDocDto.setDocTypCode(doc.getDocTypeCode());
			allDocDto.setLangCode(doc.getLangCode());
			allDocDto.setRefNumber(doc.getRefNumber());
			allDocRes.add(allDocDto);
		}
		documentsMetaData.setDocumentsMetaData(allDocRes);
		return documentsMetaData;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see
	 * io.mosip.preregistration.document.service.DocumentServiceIntf#deleteDocument(
	 * java.lang.String, java.lang.String)
	 */
	@Override
	@Transactional(rollbackFor = Exception.class)
	public MainResponseDTO<DocumentDeleteResponseDTO> deleteDocument(String documentId, String preRegistrationId) {

		MainResponseDTO<DocumentDeleteResponseDTO> delResponseDto = new MainResponseDTO<>();
		delResponseDto.setId(deleteSpecificId);
		delResponseDto.setVersion(ver);
		boolean isRetrieveSuccess = false;
		boolean isDocNotFound = false;
		Map<String, String> requestParamMap = new HashMap<>();
		try {
			requestParamMap.put(RequestCodes.PRE_REGISTRATION_ID, preRegistrationId);
			DemographicResponseDTO demographicResponse = serviceUtil.getPreRegInfoRestService(preRegistrationId);
			if (validationUtil.requstParamValidator(requestParamMap) && demographicResponse != null) {
				DocumentEntity documentEntity = documnetDAO.findBydocumentId(documentId);
				if (!documentEntity.getDemographicEntity().getPreRegistrationId().equals(preRegistrationId)) {
					throw new InvalidDocumentIdExcepion(DocumentErrorCodes.PRG_PAM_DOC_022.name(),
							DocumentErrorMessages.INVALID_DOCUMENT_ID.getMessage());
				}
				if (documnetDAO.deleteAllBydocumentId(documentId) > 0) {
					String key = documentEntity.getDocCatCode() + "_" + documentEntity.getDocumentId();
					boolean isDeleted = objectStore.deleteObject(objectStoreAccountName,
					documentEntity.getDemographicEntity().getPreRegistrationId(), null, null, key);
					
					int countOfMandatoryDocs = serviceUtil.validMandatoryDocuments(documentEntity.getDemographicEntity()).size();
					String currentStatus = demographicResponse.getStatusCode();
					if (countOfMandatoryDocs > 0 && StatusCodes.PENDING_APPOINTMENT.getCode().equalsIgnoreCase(currentStatus)) {
						DemographicEntity demographicEntity = null;
						try {
							demographicEntity = documnetDAO.getDemographicEntityForPrid(preRegistrationId);
						} catch (DocumentNotFoundException ex) {
							//if the last document is deleted & there are no mandatory documents
							//then set the status from Pending Appointment to Application Incomplete
							serviceUtil.updateApplicationStatusToIncomplete(documentEntity.getDemographicEntity());
						}
						if (demographicEntity == null) {
							//if the last document is deleted & there are no mandatory documents
							//then set the status from Pending Appointment to Application Incomplete
							serviceUtil.updateApplicationStatusToIncomplete(documentEntity.getDemographicEntity());
						}
						else if (isMandatoryDocumentDeleted(demographicEntity, documentEntity.getDocCatCode())) {
							//if one of the mandatory doc is deleted 
							// then set the status from Pending Appointment to Application Incomplete
							log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "mandatory document deleted");
							serviceUtil.updateApplicationStatusToIncomplete(demographicEntity);
						}
					}
					if (!isDeleted) {
						throw new FSServerException(DocumentErrorCodes.PRG_PAM_DOC_006.toString(),
								DocumentErrorMessages.DOCUMENT_FAILED_TO_DELETE.getMessage());
					}
					DocumentDeleteResponseDTO deleteDTO = new DocumentDeleteResponseDTO();
					deleteDTO.setMessage(DocumentStatusMessages.DOCUMENT_DELETE_SUCCESSFUL.getMessage());
					delResponseDto.setResponse(deleteDTO);
				}
			}
			delResponseDto.setResponsetime(serviceUtil.getCurrentResponseTime());
			isRetrieveSuccess = true;

		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In deleteDocument method of document service - " + ex.getMessage());
			if (ex instanceof DocumentNotFoundException)
				isDocNotFound = true;
			new DocumentExceptionCatcher().handle(ex, delResponseDto);
		} finally {
			if (isRetrieveSuccess) {
				setAuditValues(EventId.PRE_403.toString(), EventName.DELETE.toString(), EventType.BUSINESS.toString(),
						"Document successfully deleted from the document table",
						AuditLogVariables.MULTIPLE_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			} else {
				if (isDocNotFound) {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "No documents found for the application",
							AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername());
				} else {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "Document deletion failed", AuditLogVariables.NO_ID.toString(),
							authUserDetails().getUserId(), authUserDetails().getUsername());
				}
			}
		}
		return delResponseDto;
	}

	/**
	 * Indicates whether mandatory document deleted.
	 *
	 * @param demographicEntity demographic entity used by is mandatory document deleted
	 * @param docCateCodeOfDoc doc cate code of doc used by is mandatory document deleted
	 * @return is mandatory document deleted result
	 * @throws ParseException when the operation cannot complete
	 */
	private boolean isMandatoryDocumentDeleted(DemographicEntity demographicEntity, String docCateCodeOfDoc)
			throws ParseException {

		List<String> mandatoryDocs = serviceUtil.validMandatoryDocuments(demographicEntity);
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "mandatory documents for user {" + GenericUtil.maskIdentifier(demographicEntity.getPreRegistrationId()) + "} ----> {" + mandatoryDocs.toString() + "}");
		List<String> filteredMandatoryDocs = mandatoryDocs.stream()
				.filter(doc -> doc.equalsIgnoreCase(docCateCodeOfDoc)).collect(Collectors.toList());
		if (!filteredMandatoryDocs.isEmpty()) {
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Mandatory document Deleted {}", docCateCodeOfDoc);
			return true;
		}
		return false;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see io.mosip.preregistration.document.service.DocumentServiceIntf#
	 * deleteAllByPreId(java.lang.String)
	 */
	@Override
	@Transactional(rollbackFor = Exception.class)
	public MainResponseDTO<DocumentDeleteResponseDTO> deleteAllByPreId(String preregId) {
		boolean isDeleteSuccess = false;
		boolean isDocNotFound = false;
		MainResponseDTO<DocumentDeleteResponseDTO> deleteRes = new MainResponseDTO<>();
		deleteRes.setId(deleteId);
		deleteRes.setVersion(ver);
		Map<String, String> requestParamMap = new HashMap<>();
		try {
			requestParamMap.put(RequestCodes.PRE_REGISTRATION_ID, preregId);
			if (validationUtil.requstParamValidator(requestParamMap)
					&& serviceUtil.getPreRegInfoRestService(preregId) != null) {
				List<DocumentEntity> documentEntityList = documnetDAO.findBypreregId(preregId);
				DocumentDeleteResponseDTO deleteDTO = deleteFile(documentEntityList, preregId);
				deleteRes.setResponse(deleteDTO);
				deleteRes.setResponsetime(serviceUtil.getCurrentResponseTime());
			}

			isDeleteSuccess = true;
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In deleteAllByPreId method of document service - "+ ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In deleteAllByPreId method of document service - "+ ex.getMessage());
			if (ex instanceof DocumentNotFoundException)
				isDocNotFound = true;
			new DocumentExceptionCatcher().handle(ex, deleteRes);
		} finally {
			if (isDeleteSuccess) {
				setAuditValues(EventId.PRE_403.toString(), EventName.DELETE.toString(), EventType.BUSINESS.toString(),
						"Document successfully deleted from the document table",
						AuditLogVariables.MULTIPLE_ID.toString(), authUserDetails().getUserId(),
						authUserDetails().getUsername());
			} else {
				if (isDocNotFound) {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "No documents found for the application",
							AuditLogVariables.NO_ID.toString(), authUserDetails().getUserId(),
							authUserDetails().getUsername());
				} else {
					setAuditValues(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(),
							EventType.SYSTEM.toString(), "Document deletion failed", AuditLogVariables.NO_ID.toString(),
							authUserDetails().getUserId(), authUserDetails().getUsername());
				}
			}
		}
		return deleteRes;
	}

	/**
	 * Performs delete file for MOSIP Pre-Registration.
	 *
	 * @param documentEntityList document entity list used by delete file
	 * @param preregId prereg id used by delete file
	 * @return delete file result
	 */
	public DocumentDeleteResponseDTO deleteFile(List<DocumentEntity> documentEntityList, String preregId) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In pre-registration service inside delete File for preregid  "+ GenericUtil.maskIdentifier(preregId));
		DocumentDeleteResponseDTO deleteDTO = new DocumentDeleteResponseDTO();
		if (documnetDAO.deleteAllBypreregId(preregId) >= 0) {
			for (DocumentEntity documentEntity : documentEntityList) {
				String key = documentEntity.getDocCatCode() + "_" + documentEntity.getDocumentId();
				objectStore.deleteObject(objectStoreAccountName,
						documentEntity.getDemographicEntity().getPreRegistrationId(), null, null, key);

			}
			deleteDTO.setMessage(DocumentStatusMessages.ALL_DOCUMENT_DELETE_SUCCESSFUL.getMessage());
		}

		return deleteDTO;
	}

	/**
	 * This method is used to audit all the document events
	 * 
	 * @param eventId
	 * @param eventName
	 * @param eventType
	 * @param description
	 * @param idType
	 */
	public void setAuditValues(String eventId, String eventName, String eventType, String description, String idType,
			String userId, String userName) {
		AuditRequestDto auditRequestDto = new AuditRequestDto();
		auditRequestDto.setEventId(eventId);
		auditRequestDto.setEventName(eventName);
		auditRequestDto.setEventType(eventType);
		auditRequestDto.setDescription(description);
		auditRequestDto.setSessionUserId(userId);
		auditRequestDto.setSessionUserName(userName);
		auditRequestDto.setId(idType);
		auditRequestDto.setModuleId(AuditLogVariables.DOC.toString());
		auditRequestDto.setModuleName(AuditLogVariables.DOCUMENT_SERVICE.toString());
		auditLogUtil.saveAuditDetails(auditRequestDto);
	}

	/**
	 * This method is used to add the initial request values into a map for input
	 * validations.
	 * 
	 * @param MainRequestDTO pass requestDTO
	 * @return a map for request input validation
	 */
	public Map<String, String> prepareRequestParamMap(MainRequestDTO<DocumentRequestDTO> requestDTO) {
		Map<String, String> inputValidation = new HashMap<>();
		inputValidation.put(RequestCodes.ID, requestDTO.getId());
		inputValidation.put(RequestCodes.VER, requestDTO.getVersion());
		if (!(requestDTO.getRequesttime() == null || requestDTO.getRequesttime().toString().isEmpty())) {
			LocalDate date = requestDTO.getRequesttime().toInstant().atZone(ZoneId.of("UTC")).toLocalDate();
			inputValidation.put(RequestCodes.REQ_TIME, date.toString());
		} else {
			inputValidation.put(RequestCodes.REQ_TIME, null);
		}
		inputValidation.put(RequestCodes.REQUEST, requestDTO.getRequest().toString());
		return inputValidation;
	}

	@Override
	/**
	 * Performs update doc ref id for MOSIP Pre-Registration.
	 *
	 * @param documentId document id used by update doc ref id
	 * @param preId pre id used by update doc ref id
	 * @param refNumber ref number used by update doc ref id
	 * @return update doc ref id result
	 */
	public MainResponseDTO<String> updateDocRefId(String documentId, String preId, String refNumber) {
		MainResponseDTO<String> response = new MainResponseDTO<>();
		Map<String, String> requestParamMap = new HashMap<>();
		response.setResponsetime(serviceUtil.getCurrentResponseTime());
		response.setId(updateDocRefId);
		response.setVersion(ver);
		try {
			requestParamMap.put(RequestCodes.PRE_REGISTRATION_ID, preId);
			if (validationUtil.requstParamValidator(requestParamMap) && documentId != null && !documentId.equals("")) {
				DocumentEntity documentEntity = documnetDAO.findBydocumentId(documentId);
				if (documentEntity != null) {
					if (isDocumentEntityBookedOrExpiredStatus(documentEntity)) {
						throw new RecordFailedToUpdateException(DocumentErrorCodes.PRG_PAM_DOC_024.toString(),
								DocumentErrorMessages.DOCUMENT_TABLE_NOTACCESSIBLE_BY_BOOKED_OR_EXPIRED_STATUS
										.getMessage());
					}
					documentEntity.setRefNumber(refNumber);
					DocumentEntity updatedDocumentEntity = documnetDAO.updateDocument(documentEntity);
					String effectiveUserId = updatedDocumentEntity != null ? updatedDocumentEntity.getEffectiveUpdBy() : null;
					try {
						if (serviceUtil.isNull(effectiveUserId)) {
							AuthUserDetails authUser = authUserDetails();
							if (authUser != null && authUser.getUserId() != null) {
								effectiveUserId = applicationIdentityMigrationService
										.resolveEffectiveUserId(authUser.getUserId());
							}
						}
						if (serviceUtil.isNull(effectiveUserId)) {
							log.warn(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
									"Skipping document identity migration because no effective userId could be resolved for preId {} and documentId {}",
									GenericUtil.maskIdentifier(preId), GenericUtil.maskIdentifier(documentId));
						} else {
							applicationIdentityMigrationService.migrateRawUserToEffectiveUser(preId, effectiveUserId);
						}
					} catch (Exception migrationEx) {
						log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
								"Best-effort identity migration failed after document update for preId: " + GenericUtil.maskIdentifier(preId)
										+ ", documentId: " + GenericUtil.maskIdentifier(documentId));
						log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
								ExceptionUtils.getStackTrace(migrationEx));
					}
				} else {
					throw new RecordFailedToUpdateException(DocumentErrorCodes.PRG_PAM_DOC_012.toString(),
							DocumentErrorMessages.DOCUMENT_TABLE_NOTACCESSIBLE.getMessage());
				}
			} else {
				throw new RecordNotFoundException(DocumentErrorCodes.PRG_PAM_DOC_019.toString(),
						DocumentErrorMessages.INVALID_DOCUMENT_ID.getMessage());
			}
		} catch (Exception ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "Exception "+ ExceptionUtils.getStackTrace(ex));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In updatePreRegistrationStatus method of pre-registration service- "+ ex.getMessage());
			new DocumentExceptionCatcher().handle(ex, response);
		}

		response.setResponse("STATUS_UPDATED_SUCESSFULLY");
		return response;

	}

	/**
	 * Indicates whether document entity booked or expired status.
	 *
	 * @param documentEntity document entity used by is document entity booked or expired status
	 * @return is document entity booked or expired status result
	 */
	public boolean isDocumentEntityBookedOrExpiredStatus(DocumentEntity documentEntity) {
		return validationUtil.isStatusBookedOrExpired(documentEntity.getDemographicEntity().getStatusCode());
	}
}
