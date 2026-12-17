package io.mosip.preregistration.batchjob.impl;

import java.util.Date;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.mosip.kernel.core.logger.spi.Logger;
import io.mosip.kernel.core.util.DateUtils2;
import io.mosip.preregistration.batchjob.code.PreRegBatchContants;
import io.mosip.preregistration.batchjob.repository.utils.BatchJpaRepositoryImpl;
import io.mosip.preregistration.core.code.StatusCodes;
import io.mosip.preregistration.core.common.entity.ApplicationEntity;
import io.mosip.preregistration.core.common.entity.DemographicEntity;
import io.mosip.preregistration.core.config.LoggerConfiguration;
import io.mosip.preregistration.core.util.GenericUtil;

/**
 * Marks one overdue booked application as expired in its own transaction.
 *
 * <p>Runs {@link Propagation#REQUIRES_NEW} so each record commits (or rolls back) independently: one
 * record's failure cannot mark the batch step transaction rollback-only and discard the rest. Kept
 * in a separate bean from {@link ApplicationExpiredStatusUpdater} so the transactional proxy
 * actually applies (self-invocation would bypass it).
 */
@Component
public class ExpiredStatusTxHelper {

	/**
	 * Performs log config for MOSIP Pre-Registration.
	 *
	 * @return log config result
	 */
	private Logger logger = LoggerConfiguration.logConfig(ExpiredStatusTxHelper.class);

	@Autowired
	/**
	 * batch service dao used by this Pre-Registration type.
	 */
	private BatchJpaRepositoryImpl batchServiceDAO;

	/**
	 * Updates application and demographic status for one pre-registration id.
	 *
	 * @param preRegId pre-registration id to expire
	 * @param resolvedAuditUserId canonical actor uuid written to ownership columns
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void expireOne(String preRegId, String resolvedAuditUserId) {
		updateApplicationStatus(preRegId, resolvedAuditUserId);
		updateApplicantDemographicStatus(preRegId, resolvedAuditUserId);
	}

	/**
	 * Performs update application status for MOSIP Pre-Registration.
	 *
	 * @param preRegId pre reg id used by update application status
	 * @param resolvedAuditUserId resolved audit user id used by update application status
	 */
	private void updateApplicationStatus(String preRegId, String resolvedAuditUserId) {
		logger.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH,
				PreRegBatchContants.EXPIRED_STATUS_JOB,
				"Updating Expired status in Application for Pre Reg Id: " + GenericUtil.maskIdentifier(preRegId));

		ApplicationEntity applicationEntity = batchServiceDAO.getBookedApplicantEntityDetails(preRegId);
		if (Objects.isNull(applicationEntity)) {
			logger.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH,
					PreRegBatchContants.EXPIRED_STATUS_JOB,
					"No Application found to update expire status for Pre Reg Id: "
							+ GenericUtil.maskIdentifier(preRegId));
			return;
		}

		applicationEntity.setBookingStatusCode(StatusCodes.EXPIRED.getCode());
		applicationEntity.setUpdBy(resolvedAuditUserId);
		applicationEntity.setUpdDtime(DateUtils2.parseDateToLocalDateTime(new Date()));
		batchServiceDAO.updateApplicantEntity(applicationEntity);
		logger.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH,
				PreRegBatchContants.EXPIRED_STATUS_JOB,
				"Application updated as expire status for Pre Reg Id: " + GenericUtil.maskIdentifier(preRegId));
	}

	/**
	 * Performs update applicant demographic status for MOSIP Pre-Registration.
	 *
	 * @param preRegId pre reg id used by update applicant demographic status
	 * @param resolvedAuditUserId resolved audit user id used by update applicant demographic status
	 */
	private void updateApplicantDemographicStatus(String preRegId, String resolvedAuditUserId) {
		logger.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH,
				PreRegBatchContants.EXPIRED_STATUS_JOB, "Updating Expired status in Application Demograhpic for Pre Reg Id: "
						+ GenericUtil.maskIdentifier(preRegId));

		DemographicEntity demographicEntity = batchServiceDAO.getApplicantDemographicDetails(preRegId);
		if (Objects.isNull(demographicEntity)) {
			logger.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH,
					PreRegBatchContants.EXPIRED_STATUS_JOB,
					"No Applicant Demographic found to update expire status for Pre Reg Id: "
							+ GenericUtil.maskIdentifier(preRegId));
			return;
		}

		if (demographicEntity.getStatusCode().equals(StatusCodes.BOOKED.getCode())) {
			demographicEntity.setStatusCode(StatusCodes.EXPIRED.getCode());
			demographicEntity.setUpdatedBy(resolvedAuditUserId);
			demographicEntity.setUpdateDateTime(DateUtils2.parseDateToLocalDateTime(new Date()));
			batchServiceDAO.updateApplicantDemographic(demographicEntity);
			logger.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH,
					PreRegBatchContants.EXPIRED_STATUS_JOB, "Applicant Demographic updated as expire status for Pre Reg Id: "
							+ GenericUtil.maskIdentifier(preRegId));
			return;
		}
		logger.info(PreRegBatchContants.SESSIONID, PreRegBatchContants.PRE_REG_BATCH,
				PreRegBatchContants.EXPIRED_STATUS_JOB,
				"Applicant demographic status is not Booked status for Pre Reg Id: "
						+ GenericUtil.maskIdentifier(preRegId));
	}
}
