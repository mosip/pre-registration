package io.mosip.preregistration.application.exception.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;

import io.mosip.preregistration.core.common.dto.MainResponseDTO;
import io.mosip.preregistration.core.errorcodes.ErrorCodes;
import io.mosip.preregistration.core.errorcodes.ErrorMessages;

public class DemographicExceptionCatcherTest {

	@Test
	public void unmappedNullPointerExceptionIsLoggedAndNotRethrown() {
		MainResponseDTO<?> response = new MainResponseDTO<>();
		new DemographicExceptionCatcher().handle(new NullPointerException("requiredFields"), response);
		assertNotNull(response.getErrors());
		assertEquals(ErrorCodes.PRG_CORE_REQ_016.getCode(), response.getErrors().get(0).getErrorCode());
		assertEquals(ErrorMessages.INTERNAL_SERVER_ERROR.getMessage(), response.getErrors().get(0).getMessage());
	}

	@Test
	public void unmappedExceptionWithNullResponseIsLoggedAndNotRethrown() {
		new DemographicExceptionCatcher().handle(new NullPointerException("requiredFields"), null);
	}
}
