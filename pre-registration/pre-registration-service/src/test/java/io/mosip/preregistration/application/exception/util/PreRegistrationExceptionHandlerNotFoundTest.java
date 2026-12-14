package io.mosip.preregistration.application.exception.util;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import io.mosip.preregistration.application.controller.DemographicController;

@RunWith(JUnit4.class)
public class PreRegistrationExceptionHandlerNotFoundTest {

	@Test
	public void missingPridReturnsInternalServerError() throws Exception {
		MockMvcBuilders.standaloneSetup(new DemographicController())
				.setControllerAdvice(new PreRegistrationExceptionHandler())
				.build()
				.perform(get("/applications/prereg/status/"))
				.andExpect(status().isInternalServerError());
	}
}
