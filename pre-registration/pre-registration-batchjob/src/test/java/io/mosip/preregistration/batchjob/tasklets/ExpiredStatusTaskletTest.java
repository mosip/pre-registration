package io.mosip.preregistration.batchjob.tasklets;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import io.mosip.preregistration.batchjob.impl.ApplicationExpiredStatusUpdater;

@RunWith(JUnit4.class)
public class ExpiredStatusTaskletTest {

	@InjectMocks
	private ExpiredStatusTasklet expiredStatusTasklet;

	@Mock
	private ApplicationExpiredStatusUpdater expiredStatusUpdater;

	@Mock
	private StepContribution contribution;

	@Mock
	private ChunkContext chunkContext;

	@Before
	public void setUp() {
		MockitoAnnotations.openMocks(this);
	}

	@Test
	public void finishesWhenUpdaterSucceeds() throws Exception {
		assertEquals(RepeatStatus.FINISHED, expiredStatusTasklet.execute(contribution, chunkContext));
		verify(expiredStatusUpdater).updateExpiredStatus();
	}

	@Test(expected = RuntimeException.class)
	public void rethrowsWhenUpdaterFails() throws Exception {
		doThrow(new RuntimeException("duplicated sql alias [cr_by]")).when(expiredStatusUpdater)
				.updateExpiredStatus();
		expiredStatusTasklet.execute(contribution, chunkContext);
	}
}
