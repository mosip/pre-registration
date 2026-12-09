package io.mosip.preregistration.application.exception.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.IOException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import io.mosip.kernel.core.exception.ServiceError;
import io.mosip.preregistration.core.common.dto.ResponseWrapper;
import io.mosip.preregistration.core.errorcodes.ErrorCodes;
import io.mosip.preregistration.core.errorcodes.ErrorMessages;
import jakarta.servlet.http.HttpServletRequest;

@RunWith(JUnit4.class)
public class PreRegistrationExceptionHandlerNotFoundTest {

	@Test
	public void notFoundHandlerReturns404WithDedicatedCode() throws IOException {
		PreRegistrationExceptionHandler handler = new PreRegistrationExceptionHandler();
		HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
		NoResourceFoundException ex = Mockito.mock(NoResourceFoundException.class);
		ResponseEntity<ResponseWrapper<ServiceError>> response = handler.notFoundHandler(request, ex);
		assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
		assertNotNull(response.getBody());
		assertEquals(ErrorCodes.PRG_CORE_REQ_025.getCode(), response.getBody().getErrors().get(0).getErrorCode());
		assertEquals(ErrorMessages.RESOURCE_NOT_FOUND.getMessage(),
				response.getBody().getErrors().get(0).getMessage());
	}
}
