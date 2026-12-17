package io.mosip.preregistration.batchjob.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import io.mosip.kernel.core.exception.ExceptionUtils;
import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.preregistration.batchjob.code.PreRegBatchContants;
import io.mosip.preregistration.batchjob.helper.BatchIdentityResolver;
import io.mosip.preregistration.batchjob.helper.RestHelper;
import io.mosip.preregistration.batchjob.repository.utils.BatchJpaRepositoryImpl;
import io.mosip.preregistration.core.code.AuditLogVariables;
import io.mosip.preregistration.core.code.EventId;
import io.mosip.preregistration.core.code.EventName;
import io.mosip.preregistration.core.code.EventType;
import io.mosip.preregistration.core.common.entity.RegistrationBookingEntity;
import io.mosip.preregistration.core.config.LoggerConfiguration;
import io.mosip.preregistration.core.util.GenericUtil;

/**
 * Nightly job that moves overdue Booked appointments to Expired.
 *
 * <p>Each record is updated in its own transaction via {@link ExpiredStatusTxHelper}. Catching
 * errors in this loop is not enough: a repository exception in a shared step transaction marks it
 * rollback-only (and aborts it on Postgres), so Spring then throws UnexpectedRollbackException and
 * discards every update from the run.
 *
 * @author Mahammed Taheer
 * @since 1.2.0
 *
 */
@Component
public class ApplicationExpiredStatusUpdater {
    
    /**
     * Performs log config for MOSIP Pre-Registration.
     *
     * @return log config result
     */
    private Logger LOGGER = LoggerConfiguration.logConfig(ApplicationExpiredStatusUpdater.class);

    @Value("${mosip.batch.token.authmanager.userName}")
	/**
	 * audit username used by this Pre-Registration type.
	 */
	private String auditUsername;

	@Value("${mosip.batch.token.authmanager.appId}")
	/**
	 * audit user id used by this Pre-Registration type.
	 */
	private String auditUserId;

    @Autowired
	/**
	 * batch service dao used by this Pre-Registration type.
	 */
	private BatchJpaRepositoryImpl batchServiceDAO;

    @Autowired
	/**
	 * rest helper used by this Pre-Registration type.
	 */
	private RestHelper restHelper;

    @Autowired
	/**
	 * batch identity resolver used by this Pre-Registration type.
	 */
	private BatchIdentityResolver batchIdentityResolver;

    @Autowired
	/**
	 * expired status tx helper used by this Pre-Registration type.
	 */
	private ExpiredStatusTxHelper expiredStatusTxHelper;

    /**
     * Performs update expired status for MOSIP Pre-Registration.
     */
    public void updateExpiredStatus(){

        LOGGER.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH, PreRegBatchContants.EXPIRED_STATUS_JOB, 
		 			"Starting Application Expired Status updater Job.");
        
        List<RegistrationBookingEntity> bookedPreRegDetailsList = batchServiceDAO.getAllOldDateBooking();

        if (Objects.isNull(bookedPreRegDetailsList) || bookedPreRegDetailsList.size() == 0) {
            LOGGER.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH, PreRegBatchContants.EXPIRED_STATUS_JOB, 
		 			"No Booked Applications found which are expired.");
            restHelper.sendAuditDetails(EventId.PRE_413.toString(), EventName.EXPIREDSTATUS.toString(), EventType.BUSINESS.toString(),
                     "No Booked Application found to update status as Expired.", AuditLogVariables.PRE_REGISTRATION_ID.toString(), 
                     auditUserId, auditUsername, PreRegBatchContants.EMPTY, AuditLogVariables.BOOK.toString(), 
                     AuditLogVariables.EXPIRED_BATCH_SERVICE.toString());
            return;
        }

        LOGGER.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH, PreRegBatchContants.EXPIRED_STATUS_JOB, 
		 			"Total Number of application found to update as Expired: " + bookedPreRegDetailsList.size());
        // Resolved once per run, not per record: the actor is the same for every row this job
        // touches, and writing it raw would leave each updated row as a reconciliation candidate.
        /**
         * Performs resolve user uuid for MOSIP Pre-Registration.
         *
         * @return resolve user uuid result
         */
        final String resolvedAuditUserId = batchIdentityResolver.resolveUserUuid(auditUserId,
                PreRegBatchContants.EXPIRED_STATUS_JOB);

        List<String> errorredPreRegIds = new ArrayList<>();
        bookedPreRegDetailsList.forEach(bookedPreReg -> {
            String preRegId = bookedPreReg.getPreregistrationId();
            try {
                expiredStatusTxHelper.expireOne(preRegId, resolvedAuditUserId);
            } catch(Exception exp){
                errorredPreRegIds.add(preRegId);
                LOGGER.error(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH, PreRegBatchContants.EXPIRED_STATUS_JOB, 
                        "Errorred in updating expired status for pre reg id: " + GenericUtil.maskIdentifier(preRegId), ExceptionUtils.getStackTrace(exp));
            }
        });

        if (errorredPreRegIds.size() > 0) {
			String preRegIds = String.join(",", errorredPreRegIds);
			restHelper.sendAuditDetails(EventId.PRE_405.toString(), EventName.EXCEPTION.toString(), EventType.SYSTEM.toString(),
						"Updating Expired status Failed for Pre Reg id, List of Pre Reg Ids. ", AuditLogVariables.NO_ID.toString(), 
						auditUserId, auditUsername, preRegIds, AuditLogVariables.BAT.toString(), 
                        AuditLogVariables.EXPIRED_BATCH_SERVICE.toString());
			return;
		}

        // No Pre Reg Ids has resulted in Error.
		restHelper.sendAuditDetails(EventId.PRE_413.toString(), EventName.EXPIREDSTATUS.toString(), EventType.BUSINESS.toString(),
                    "Updated Expired status for all pre reg ids.", AuditLogVariables.PRE_REGISTRATION_ID.toString(), 
                    auditUserId, auditUsername, PreRegBatchContants.EMPTY, AuditLogVariables.BAT.toString(), 
                    AuditLogVariables.EXPIRED_BATCH_SERVICE.toString());
    }
}
