package io.mosip.preregistration.batchjob.impl;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import io.mosip.preregistration.batchjob.repository.utils.BatchJpaRepositoryImpl;
import io.mosip.preregistration.core.code.StatusCodes;
import io.mosip.preregistration.core.common.entity.ApplicationEntity;
import io.mosip.preregistration.core.common.entity.DemographicEntity;

@RunWith(JUnit4.class)
public class ExpiredStatusTxHelperTest {

	@InjectMocks
	private ExpiredStatusTxHelper expiredStatusTxHelper;

	@Mock
	private BatchJpaRepositoryImpl batchServiceDAO;

	private static final String PRID = "12345678901234";

	private static final String RESOLVED_ACTOR = "11111111-1111-1111-1111-111111111111";

	@Before
	public void setUp() {
		MockitoAnnotations.openMocks(this);
	}

	@Test
	public void writesResolvedActorToApplicationAndDemographic() {
		ApplicationEntity application = new ApplicationEntity();
		when(batchServiceDAO.getBookedApplicantEntityDetails(PRID)).thenReturn(application);

		DemographicEntity demographic = new DemographicEntity();
		demographic.setStatusCode(StatusCodes.BOOKED.getCode());
		when(batchServiceDAO.getApplicantDemographicDetails(PRID)).thenReturn(demographic);

		expiredStatusTxHelper.expireOne(PRID, RESOLVED_ACTOR);

		assertEquals(RESOLVED_ACTOR, application.getUpdBy());
		assertEquals(RESOLVED_ACTOR, demographic.getUpdatedBy());
		assertEquals(StatusCodes.EXPIRED.getCode(), application.getBookingStatusCode());
		assertEquals(StatusCodes.EXPIRED.getCode(), demographic.getStatusCode());
		verify(batchServiceDAO).updateApplicantEntity(application);
		verify(batchServiceDAO).updateApplicantDemographic(demographic);
	}

	@Test
	public void skipsDemographicWhenNotBooked() {
		ApplicationEntity application = new ApplicationEntity();
		when(batchServiceDAO.getBookedApplicantEntityDetails(PRID)).thenReturn(application);

		DemographicEntity demographic = new DemographicEntity();
		demographic.setStatusCode(StatusCodes.EXPIRED.getCode());
		when(batchServiceDAO.getApplicantDemographicDetails(PRID)).thenReturn(demographic);

		expiredStatusTxHelper.expireOne(PRID, RESOLVED_ACTOR);

		verify(batchServiceDAO).updateApplicantEntity(application);
		verify(batchServiceDAO, never()).updateApplicantDemographic(any());
	}

	@Test
	public void skipsWhenApplicationAndDemographicMissing() {
		when(batchServiceDAO.getBookedApplicantEntityDetails(PRID)).thenReturn(null);
		when(batchServiceDAO.getApplicantDemographicDetails(PRID)).thenReturn(null);

		expiredStatusTxHelper.expireOne(PRID, RESOLVED_ACTOR);

		verify(batchServiceDAO, never()).updateApplicantEntity(any());
		verify(batchServiceDAO, never()).updateApplicantDemographic(any());
	}
}
