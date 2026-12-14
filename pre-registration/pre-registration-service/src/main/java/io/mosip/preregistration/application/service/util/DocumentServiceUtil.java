package io.mosip.preregistration.application.service.util;

import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_ID;
import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_IDTYPE;
import static io.mosip.preregistration.application.constant.PreRegApplicationConstant.LOGGER_SESSIONID;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import io.mosip.preregistration.core.common.service.ApplicationIdentityMigrationService;
import io.mosip.preregistration.core.common.service.UserDetailsService;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.json.JSONException;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import io.mosip.commons.khazana.spi.ObjectStoreAdapter;
import io.mosip.kernel.core.exception.IOException;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.DateUtils2;
import io.mosip.kernel.core.util.JsonUtils;
import io.mosip.kernel.core.util.exception.JsonMappingException;
import io.mosip.kernel.core.util.exception.JsonParseException;
import io.mosip.kernel.core.virusscanner.exception.VirusScannerException;
import io.mosip.kernel.core.virusscanner.spi.VirusScanner;
import io.mosip.preregistration.application.dto.DocumentRequestDTO;
import io.mosip.preregistration.application.errorcodes.DocumentErrorCodes;
import io.mosip.preregistration.application.errorcodes.DocumentErrorMessages;
import io.mosip.preregistration.application.exception.DemographicGetDetailsException;
import io.mosip.preregistration.application.exception.DocumentNotValidException;
import io.mosip.preregistration.application.exception.DocumentSizeExceedException;
import io.mosip.preregistration.application.exception.FSServerException;
import io.mosip.preregistration.application.exception.InvalidDocumentIdExcepion;
import io.mosip.preregistration.core.code.StatusCodes;
import io.mosip.preregistration.core.common.dto.DemographicResponseDTO;
import io.mosip.preregistration.core.common.dto.MainRequestDTO;
import io.mosip.preregistration.core.common.dto.MainResponseDTO;
import io.mosip.preregistration.core.common.entity.DemographicEntity;
import io.mosip.preregistration.core.common.entity.DocumentEntity;
import io.mosip.preregistration.core.config.LoggerConfiguration;
import io.mosip.preregistration.core.exception.InvalidRequestException;
import io.mosip.preregistration.core.util.GenericUtil;
import io.mosip.preregistration.core.util.HashUtill;
import io.mosip.preregistration.core.util.UUIDGeneratorUtil;
import io.mosip.preregistration.core.util.ValidationUtil;

/**
 * This class provides the utility methods for DocumentService
 * 
 * @author Rajath KR
 * @author Tapaswini
 * @since 1.0.0
 */
@Component
public class DocumentServiceUtil {

	private static final AtomicBoolean pdfBox3Unavailable = new AtomicBoolean(false);

	/**
	 * Autowired reference for {@link #VirusScanner}
	 */
	@Autowired
	private VirusScanner<Boolean, InputStream> virusScan;

	/**
	 * Reference for ${max.file.size} from property file
	 */
	@Value("${max.file.size}")
	private int maxFileSize;

	/**
	 * Reference for ${file.extension} from property file
	 */
	@Value("${preregistration.document.extention}")
	private String fileExtension;

	@Value("${mosip.utc-datetime-pattern}")
	/**
	 * utc date time pattern used by this Pre-Registration type.
	 */
	private String utcDateTimePattern;

	@Autowired
	ValidationUtil validationUtil;

	@Autowired
	/**
	 * common service util used by this Pre-Registration type.
	 */
	private CommonServiceUtil commonServiceUtil;

	@Autowired
	/**
	 * user details service used by this Pre-Registration type.
	 */
	private UserDetailsService userDetailsService;

	@Autowired
	/**
	 * application identity migration service used by this Pre-Registration type.
	 */
	private ApplicationIdentityMigrationService applicationIdentityMigrationService;

	@Value("${mosip.prereg.pii.backward.compatibility:true}")
	/**
	 * pii backward compatibility used by this Pre-Registration type.
	 */
	private boolean piiBackwardCompatibility;

	/**
	 * Reference for ${demographic.resource.url} from property file
	 */
	@Value("${demographic.resource.url}")
	private String demographicResourceUrl;

// 	@Autowired
// 	private FileSystemAdapter fs;

	@Value("${mosip.kernel.objectstore.account-name}")
	/**
	 * object store account name used by this Pre-Registration type.
	 */
	private String objectStoreAccountName;

	@Qualifier("S3Adapter")
	@Autowired
	/**
	 * object store used by this Pre-Registration type.
	 */
	private ObjectStoreAdapter objectStore;

	/**
	 * Logger configuration for DocumentServiceUtil
	 */
	private static Logger log = LoggerConfiguration.logConfig(DocumentServiceUtil.class);

	/**
	 * This method is used to assign the input JSON values to DTO
	 * 
	 * @param documentJsonString pass the document json
	 * @return UploadRequestDTO
	 * @throws JSONException        on json error
	 * @throws JsonParseException   on json parsing error
	 * @throws JsonMappingException on json mapping error
	 * @throws IOException          on input error
	 * @throws ParseException       on parsing error
	 */
	public MainRequestDTO<DocumentRequestDTO> createUploadDto(String documentJsonString, String preRegistrationId)
			throws JSONException, JsonParseException, JsonMappingException, IOException, ParseException {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In createUploadDto method of document service util");
		MainRequestDTO<DocumentRequestDTO> uploadReqDto = new MainRequestDTO<>();
		JSONObject documentData = new JSONObject(documentJsonString);
		JSONObject docDTOData = (JSONObject) documentData.get("request");
		DocumentRequestDTO documentDto = (DocumentRequestDTO) JsonUtils.jsonStringToJavaObject(DocumentRequestDTO.class,
				docDTOData.toString());
		uploadReqDto.setId(documentData.get("id").toString());
		uploadReqDto.setVersion(documentData.get("version").toString());
		if (!(documentData.get("requesttime") == null || documentData.get("requesttime").toString().isEmpty())) {
			SimpleDateFormat requestTimeFormat = new SimpleDateFormat(utcDateTimePattern);
			requestTimeFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
			uploadReqDto.setRequesttime(requestTimeFormat.parse(documentData.get("requesttime").toString()));
		} else {
			uploadReqDto.setRequesttime(null);
		}
		uploadReqDto.setRequest(documentDto);
		return uploadReqDto;
	}

	/**
	 * This method assigns the values from DTO to entity
	 * 
	 * @param dto pass the document dto
	 * @return DocumentEntity
	 */
	public DocumentEntity dtoToEntity(MultipartFile file, DocumentRequestDTO dto, String userId,
			String preRegistrationId, DocumentEntity getentity) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In dtoToEntity method of document service util");
		DocumentEntity documentEntity = new DocumentEntity();
		documentEntity.setDocumentId(UUIDGeneratorUtil.generateId());
		documentEntity.setDocId(preRegistrationId + "/" + dto.getDocCatCode() + "_" + documentEntity.getDocumentId());
		DemographicEntity demographicEntity = new DemographicEntity();
		demographicEntity.setPreRegistrationId(preRegistrationId);
		documentEntity.setDemographicEntity(demographicEntity);
		documentEntity.setDocCatCode(dto.getDocCatCode());
		documentEntity.setDocTypeCode(dto.getDocTypCode());
		documentEntity.setDocFileFormat(FilenameUtils.getExtension(file.getOriginalFilename()));
		documentEntity.setStatusCode(StatusCodes.DOCUMENT_UPLOADED.getCode());
		documentEntity.setLangCode(dto.getLangCode());
		documentEntity.setCrDtime(LocalDateTime.now(ZoneId.of("UTC")));
		documentEntity.setCrBy(userId);
		documentEntity.setUpdBy(userId);
		documentEntity.setUpdDtime(LocalDateTime.now(ZoneId.of("UTC")));
		String effectiveUserId = resolveEffectiveUserId(userId);
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"Resolved effective user id for document write. preRegistrationId=" + GenericUtil.maskIdentifier(preRegistrationId)
						+ ", maskedUserId=" + GenericUtil.maskIdentifier(userId) + ", canonicalApplied="
						+ GenericUtil.isCanonicalApplied(GenericUtil.maskIdentifier(userId), effectiveUserId));
		documentEntity.setCrBy(effectiveUserId);
		documentEntity.setUpdBy(effectiveUserId);
		documentEntity.setRefNumber(dto.getRefNumber());
		// documentEntity.setEncryptedDateTime(LocalDateTime.now(ZoneId.of("UTC")));
		return documentEntity;
	}

	/**
	 * This method is used to check whether the key is null
	 * 
	 * @param key pass the key
	 * @return true if key is null, else false
	 */
	public boolean isNull(Object key) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In isNull method of document service util");
		if (key instanceof String) {
			if (key.equals(""))
				return true;
		} else if (key instanceof List<?>) {
			if (((List<?>) key).isEmpty())
				return true;
		} else {
			if (key == null)
				return true;
		}
		return false;

	}

	/**
	 * @return maximum file size defined.
	 */
	public long getMaxFileSize() {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In getMaxFileSize method of document service util");
		return Math.multiplyExact(this.maxFileSize, Math.multiplyExact(1024, 1024));
	}

	/**
	 * @return defined document extension.
	 *//*
		 * public String getFileExtension() { log.info(LOGGER_SESSIONID, LOGGER_IDTYPE,
		 * LOGGER_ID "In getFileExtension method of document service util"); return
		 * this.fileExtension; }
		 */

	public String getCurrentResponseTime() {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In getCurrentResponseTime method of document service util");
		return DateUtils2.formatDate(new Date(System.currentTimeMillis()), utcDateTimePattern);
	}

	/**
	 * Returns date string.
	 *
	 * @param date date used by get date string
	 * @return get date string result
	 */
	public String getDateString(Date date) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In getDateString method of document service util");
		return DateUtils2.formatDate(date, utcDateTimePattern);
	}

	/**
	 * Performs parse document id for MOSIP Pre-Registration.
	 *
	 * @param documentId document id used by parse document id
	 * @return parse document id result
	 */
	public Integer parseDocumentId(String documentId) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In parseDocumentId method of document service util");
		try {
			return Integer.parseInt(documentId);
		} catch (NumberFormatException ex) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In parseDocumentId method of document service util- " + ex.getMessage());

			throw new InvalidDocumentIdExcepion(DocumentErrorCodes.PRG_PAM_DOC_019.toString(),
					DocumentErrorMessages.INVALID_DOCUMENT_ID.getMessage());
		}
	}

	/**
	 * Indicates whether valid cat code.
	 *
	 * @param catCode cat code used by is valid cat code
	 * @return is valid cat code result
	 */
	public boolean isValidCatCode(String catCode) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In isValidCatCode method of document service util");
		if (catCode.equals("POA")) {
			return true;
		} else {
			throw new InvalidRequestException(
					io.mosip.preregistration.core.errorcodes.ErrorCodes.PRG_CORE_REQ_017.toString(),
					io.mosip.preregistration.core.errorcodes.ErrorMessages.INVALID_DOC_CAT_CODE.getMessage(), null);
		}
	}

	/**
	 * Performs document entity setter for MOSIP Pre-Registration.
	 *
	 * @param destinationPreId destination pre id used by document entity setter
	 * @param sourceEntity source entity used by document entity setter
	 * @param destEntity dest entity used by document entity setter
	 * @return document entity setter result
	 * @throws java.io.IOException when the operation cannot complete
	 */
	public DocumentEntity documentEntitySetter(String destinationPreId, DocumentEntity sourceEntity,
			DocumentEntity destEntity) throws java.io.IOException {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In documentEntitySetter method of document service util");
		DocumentEntity copyDocumentEntity = new DocumentEntity();
		if (destEntity != null) {
			copyDocumentEntity.setDocumentId(destEntity.getDocumentId());
		} else {
			copyDocumentEntity.setDocumentId(UUIDGeneratorUtil.generateId());
		}
		DemographicEntity demographicEntity = new DemographicEntity();
		demographicEntity.setPreRegistrationId(destinationPreId);
		copyDocumentEntity.setDemographicEntity(demographicEntity);
		copyDocumentEntity.setDocId(sourceEntity.getDocId());
		String key = sourceEntity.getDocCatCode() + "_" + sourceEntity.getDocumentId();
		byte[] fileBytes;
		// Khazana returns a SafeS3InputStream that holds the HTTP connection until close.
		// Copy then getObject+putObject on the same AmazonS3 client; an unclosed stream
		// makes that second call fail with COM-KZN-003 (TC_prereg_CopyDocument_01).
		try (InputStream file = objectStore.getObject(objectStoreAccountName,
				sourceEntity.getDemographicEntity().getPreRegistrationId(), null, null, key)) {
			if (file == null) {
				throw new FSServerException(DocumentErrorCodes.PRG_PAM_DOC_005.toString(),
						DocumentErrorMessages.DOCUMENT_FAILED_TO_FETCH.getMessage());
			}
			fileBytes = IOUtils.toByteArray(file);
		}
		copyDocumentEntity.setDocHash(HashUtill.hashUtill(fileBytes));
		copyDocumentEntity.setDocName(sourceEntity.getDocName());
		copyDocumentEntity.setDocTypeCode(sourceEntity.getDocTypeCode());
		copyDocumentEntity.setDocCatCode(sourceEntity.getDocCatCode());
		copyDocumentEntity.setDocFileFormat(sourceEntity.getDocFileFormat());
		copyDocumentEntity.setRefNumber(sourceEntity.getRefNumber());
		copyDocumentEntity.setCrBy(sourceEntity.getEffectiveCrBy());
		copyDocumentEntity.setUpdBy(sourceEntity.getEffectiveUpdBy());
		copyDocumentEntity.setLangCode(sourceEntity.getLangCode());
		copyDocumentEntity.setEncryptedDateTime(sourceEntity.getEncryptedDateTime());
		copyDocumentEntity.setCrDtime(LocalDateTime.now(ZoneId.of("UTC")));
		copyDocumentEntity.setUpdDtime(LocalDateTime.now(ZoneId.of("UTC")));
		copyDocumentEntity.setStatusCode(StatusCodes.DOCUMENT_UPLOADED.getCode());
		return copyDocumentEntity;
	}

	/**
	 * This method checks the size of uploaded file
	 * 
	 * @param uploadedFileSize pass uploaded file
	 * @return true if file size is within the limit, else false
	 */
	public boolean fileSizeCheck(long uploadedFileSize) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In fileSizeCheck method of document service util");
		long maxAllowedSize = getMaxFileSize();
		if (uploadedFileSize < maxAllowedSize) {
			return true;
		} else {
			throw new DocumentSizeExceedException(DocumentErrorCodes.PRG_PAM_DOC_007.toString(),
					DocumentErrorMessages.DOCUMENT_EXCEEDING_PREMITTED_SIZE.getMessage());
		}
	}

	/**
	 * This method checks the file extension
	 * 
	 * @param file pass uploaded file
	 * @throws DocumentNotValidException if uploaded document is not valid
	 */
	public boolean fileExtensionCheck(MultipartFile file) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In fileExtensionCheck method of document service util");
		// List<String> fileExtensionList =
		// Arrays.asList(fileExtension.split("\\s*,\\s*"));
		List<String> fileExtensionList = Arrays.asList(fileExtension.split(","));
		List<String> fileExtensionTrimmedList = new ArrayList<String>();
		fileExtensionList.forEach(str -> fileExtensionTrimmedList.add(str.trim()));
		if (fileExtensionTrimmedList.contains(FilenameUtils.getExtension(file.getOriginalFilename()).toUpperCase())) {
			return true;
		} else {
			throw new DocumentNotValidException(DocumentErrorCodes.PRG_PAM_DOC_004.toString(),
					DocumentErrorMessages.DOCUMENT_INVALID_FORMAT.getMessage());
		}

	}

	/**
	 * 
	 * @param documentDto DocumentRequestDTO
	 * @return boolean
	 */
	public boolean isValidRequest(DocumentRequestDTO documentDto, String preRegistrationId) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "In isValidRequest method of document service util");
		if (isNull(preRegistrationId)) {
			throw new InvalidRequestException(DocumentErrorCodes.PRG_PAM_DOC_018.toString(),
					DocumentErrorMessages.INVALID_PRE_ID.getMessage(), null);
		}
		return true;
	}

	/**
	 * This method checks the file extension
	 * 
	 * @param file pass uploaded file
	 * @throws java.io.IOException
	 * @throws DocumentNotValidException if uploaded document is not valid
	 */
	public void virusScanCheck(MultipartFile file) throws java.io.IOException {
		try {
			log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"In isVirusScanSuccess method of document service util");
			Boolean scanSuccess = virusScan.scanDocument(file.getBytes());
			if (!scanSuccess) {
				throw new VirusScannerException(DocumentErrorCodes.PRG_PAM_DOC_010.toString(),
						DocumentErrorMessages.DOCUMENT_FAILED_IN_VIRUS_SCAN.getMessage());
			}
		} catch (VirusScannerException e) {
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, ExceptionUtils.getStackTrace(e));
			log.error(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, e.getMessage());
			throw new VirusScannerException(DocumentErrorCodes.PRG_PAM_DOC_010.toString(),
					DocumentErrorMessages.DOCUMENT_FAILED_IN_VIRUS_SCAN.getMessage());
		}
	}

	/**
	 * Returns pre reg info rest service.
	 *
	 * @param preId pre id used by get pre reg info rest service
	 * @return get pre reg info rest service result
	 */
	public DemographicResponseDTO getPreRegInfoRestService(String preId) {
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
				"In callGetPreRegInfoRestService method of document service util");

		MainResponseDTO<DemographicResponseDTO> getDemographicData = commonServiceUtil.getDemographicData(preId);
		if (getDemographicData.getErrors() != null) {
			throw new DemographicGetDetailsException(getDemographicData.getErrors().get(0).getErrorCode(),
					getDemographicData.getErrors().get(0).getMessage());
		}
		return getDemographicData.getResponse();
	}

	/**
	 * Indicates whether mandatory document deleted.
	 *
	 * @param demographicEntity demographic entity used by is mandatory document deleted
	 * @return is mandatory document deleted result
	 * @throws org.json.simple.parser.ParseException when the operation cannot complete
	 */
	public boolean isMandatoryDocumentDeleted(DemographicEntity demographicEntity)
			throws org.json.simple.parser.ParseException {
		List<String> availableDocuments = demographicEntity.getDocumentEntity().stream().map(doc -> doc.getDocCatCode())
				.collect(Collectors.toList());
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "uploaded documents for user {"
				+ GenericUtil.maskIdentifier(demographicEntity.getPreRegistrationId()) + "} ----> {" + availableDocuments + "}");
		List<String> mandatoryDoc = validMandatoryDocuments(demographicEntity);
		log.info(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID, "mandatory documents for user {"
				+ GenericUtil.maskIdentifier(demographicEntity.getPreRegistrationId()) + "} ----> {" + mandatoryDoc + "}");
		return compareUploadedDocListAndValidMandatoryDocList(availableDocuments, mandatoryDoc);

	}

	/**
	 * Performs valid mandatory documents for MOSIP Pre-Registration.
	 *
	 * @param demographicEntity demographic entity used by valid mandatory documents
	 * @return valid mandatory documents result
	 * @throws org.json.simple.parser.ParseException when the operation cannot complete
	 */
	public List<String> validMandatoryDocuments(DemographicEntity demographicEntity)
			throws org.json.simple.parser.ParseException {
		return commonServiceUtil.validMandatoryDocumentsForApplicant(demographicEntity);
	}

	/**
	 * Performs compare uploaded doc list and valid mandatory doc list for MOSIP Pre-Registration.
	 *
	 * @param availableDocs available docs used by compare uploaded doc list and valid mandatory doc list
	 * @param validMandatoryDocForApplicant valid mandatory doc for applicant used by compare uploaded doc list and valid mandatory doc list
	 * @return compare uploaded doc list and valid mandatory doc list result
	 */
	private boolean compareUploadedDocListAndValidMandatoryDocList(List<String> availableDocs,
			List<String> validMandatoryDocForApplicant) {
		if (validMandatoryDocForApplicant.isEmpty()) {
			return false;
		}
		availableDocs.forEach(validMandatoryDocForApplicant::remove);
		return !validMandatoryDocForApplicant.isEmpty();
	}

	private boolean isPdfUpload(MultipartFile file) {
		List<String> supportedExtensions = Arrays.asList(fileExtension.split(","));
		if (!supportedExtensions.contains("PDF")) {
			return false;
		}
		String contentType = file.getContentType();
		if ("application/pdf".equals(contentType)) {
			return true;
		}
		String originalName = file.getOriginalFilename();
		return "application/octet-stream".equals(contentType) && originalName != null
				&& originalName.toLowerCase(Locale.ROOT).endsWith(".pdf");
	}

	/**
	 * Indicates whether password protected file.
	 *
	 * @param file file used by is password protected file
	 * @return is password protected file result
	 * @throws java.io.IOException when the operation cannot complete
	 */
	public boolean isPasswordProtectedFile(MultipartFile file) throws java.io.IOException {
		if (!isPdfUpload(file)) {
			return false;
		}
		byte[] bytes;
		try (InputStream inputStream = new BufferedInputStream(file.getInputStream())) {
			bytes = inputStream.readAllBytes();
		}
		if (pdfTrailerHasEncrypt(bytes)) {
			return true;
		}
		if (pdfBox3Unavailable.get()) {
			return false;
		}
		PDDocument document = null;
		try {
			document = Loader.loadPDF(bytes);
			return document.isEncrypted();
		} catch (InvalidPasswordException e) {
			log.error("Invalid password for PDF", file.getOriginalFilename(), e);
			return true;
		} catch (LinkageError e) {
			pdfBox3Unavailable.set(true);
			log.warn(LOGGER_SESSIONID, LOGGER_IDTYPE, LOGGER_ID,
					"PDFBox 3 APIs unavailable (loader.path PDFBox 2); using trailer /Encrypt check");
			return pdfTrailerHasEncrypt(bytes);
		} finally {
			if (document != null) {
				document.close();
			}
		}
	}

	/**
	 * Encrypted PDFs declare {@code /Encrypt} in the last trailer or the last
	 * cross-reference stream dictionary. Used when PDFBox 3 {@code Loader.loadPDF}
	 * cannot run because {@code loader.path} virus-scanner jars shadow PDFBox 2
	 * {@code IOUtils}. Only those structural dictionaries are inspected so
	 * {@code /Encrypt} in page content does not count.
	 */
	public static boolean pdfTrailerHasEncrypt(byte[] pdf) {
		if (pdf == null || pdf.length == 0) {
			return false;
		}
		String text = new String(pdf, StandardCharsets.ISO_8859_1);
		int startxref = text.lastIndexOf("startxref");
		if (startxref < 0) {
			return false;
		}
		if (dictHasEncryptName(trailerDictionaryBefore(text, startxref))) {
			return true;
		}
		int offset = parseStartxrefOffset(text, startxref + "startxref".length());
		if (offset < 0 || offset >= text.length()) {
			return false;
		}
		return dictHasEncryptName(xrefStreamDictionary(text, offset));
	}

	private static String trailerDictionaryBefore(String text, int startxref) {
		int from = Math.max(0, startxref - 16384);
		String before = text.substring(from, startxref);
		int trailer = before.lastIndexOf("trailer");
		if (trailer < 0) {
			return "";
		}
		return extractFirstDict(before.substring(trailer));
	}

	private static String xrefStreamDictionary(String text, int offset) {
		int end = Math.min(text.length(), offset + 32768);
		String window = text.substring(offset, end);
		int streamAt = indexOfPdfKeyword(window, "stream");
		if (streamAt >= 0) {
			window = window.substring(0, streamAt);
		}
		return extractFirstDict(window);
	}

	private static int parseStartxrefOffset(String text, int from) {
		int i = from;
		while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
			i++;
		}
		int begin = i;
		while (i < text.length() && text.charAt(i) >= '0' && text.charAt(i) <= '9') {
			i++;
		}
		if (begin == i) {
			return -1;
		}
		try {
			return Integer.parseInt(text.substring(begin, i));
		} catch (NumberFormatException ex) {
			return -1;
		}
	}

	private static String extractFirstDict(String text) {
		int open = text.indexOf("<<");
		if (open < 0) {
			return "";
		}
		int depth = 0;
		for (int i = open; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '(') {
				i = skipPdfLiteralString(text, i);
				continue;
			}
			if (c == '<') {
				if (i + 1 < text.length() && text.charAt(i + 1) == '<') {
					depth++;
					i++;
					continue;
				}
				i = skipPdfHexString(text, i);
				continue;
			}
			if (c == '>' && i + 1 < text.length() && text.charAt(i + 1) == '>') {
				depth--;
				i++;
				if (depth == 0) {
					return text.substring(open, i + 1);
				}
			}
		}
		return text.substring(open);
	}

	private static int skipPdfLiteralString(String text, int openParen) {
		int i = openParen + 1;
		int parenDepth = 1;
		while (i < text.length() && parenDepth > 0) {
			char c = text.charAt(i);
			if (c == '\\') {
				i++;
				if (i >= text.length()) {
					break;
				}
				char escaped = text.charAt(i);
				if (escaped == '\r') {
					i++;
					if (i < text.length() && text.charAt(i) == '\n') {
						i++;
					}
					continue;
				}
				i++;
				continue;
			}
			if (c == '(') {
				parenDepth++;
			} else if (c == ')') {
				parenDepth--;
			}
			i++;
		}
		return i - 1;
	}

	private static int skipPdfHexString(String text, int openLt) {
		int i = openLt + 1;
		while (i < text.length()) {
			if (text.charAt(i) == '>') {
				return i;
			}
			i++;
		}
		return text.length() - 1;
	}

	private static boolean dictHasEncryptName(String dict) {
		if (dict == null || dict.isEmpty()) {
			return false;
		}
		int i = 0;
		while ((i = dict.indexOf('/', i)) >= 0) {
			int start = i + 1;
			int end = start;
			while (end < dict.length() && isPdfNameChar(dict.charAt(end))) {
				end++;
			}
			if (end > start && "Encrypt".equals(decodePdfName(dict.substring(start, end)))) {
				return true;
			}
			i = Math.max(end, i + 1);
		}
		return false;
	}

	private static String decodePdfName(String raw) {
		StringBuilder decoded = new StringBuilder(raw.length());
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			if (c == '#' && i + 2 < raw.length()) {
				int hi = hexValue(raw.charAt(i + 1));
				int lo = hexValue(raw.charAt(i + 2));
				if (hi >= 0 && lo >= 0) {
					decoded.append((char) ((hi << 4) | lo));
					i += 2;
					continue;
				}
			}
			decoded.append(c);
		}
		return decoded.toString();
	}

	private static int hexValue(char c) {
		if (c >= '0' && c <= '9') {
			return c - '0';
		}
		if (c >= 'A' && c <= 'F') {
			return c - 'A' + 10;
		}
		if (c >= 'a' && c <= 'f') {
			return c - 'a' + 10;
		}
		return -1;
	}

	private static int indexOfPdfKeyword(String text, String keyword) {
		int from = 0;
		while (from < text.length()) {
			int at = text.indexOf(keyword, from);
			if (at < 0) {
				return -1;
			}
			boolean startOk = at == 0 || Character.isWhitespace(text.charAt(at - 1));
			int after = at + keyword.length();
			boolean endOk = after >= text.length() || Character.isWhitespace(text.charAt(after));
			if (startOk && endOk) {
				return at;
			}
			from = at + 1;
		}
		return -1;
	}

	private static boolean isPdfNameChar(char c) {
		return c > ' ' && "/%()<>[]{}".indexOf(c) < 0;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	/**
	 * Performs update application status to incomplete for MOSIP Pre-Registration.
	 *
	 * @param demographicEntity demographic entity used by update application status to incomplete
	 */
	public void updateApplicationStatusToIncomplete(DemographicEntity demographicEntity) {
		commonServiceUtil.updatePreRegistrationStatus(demographicEntity.getPreRegistrationId(),
				StatusCodes.APPLICATION_INCOMPLETE.getCode(), demographicEntity.getEffectiveCreatedBy());
	}

	/**
	 * Performs resolve effective user id for MOSIP Pre-Registration.
	 *
	 * @param userId user id used by resolve effective user id
	 * @return resolve effective user id result
	 */
	private String resolveEffectiveUserId(String userId) {
		try {
			return applicationIdentityMigrationService.resolveEffectiveUserId(userId);
		} catch (IllegalStateException ex) {
			throw new InvalidRequestException(DocumentErrorCodes.PRG_PAM_DOC_026.toString(),
					DocumentErrorMessages.IDENTITY_RESOLUTION_FAILED.getMessage(), null);
		}
	}
}
