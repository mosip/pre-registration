package io.mosip.preregistration.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.MapperFeature;

import io.mosip.preregistration.application.config.OpenApiProperties;

/**
 * Issue #1134 (3): the OpenAPI spec of each group is committed under {@code docs/openapi/}
 * and this test fails when the controllers drift from it.
 * <p>
 * Regenerate after an intended API change:
 * {@code mvn -pl pre-registration-service test -Dtest=OpenApiSpecDriftTest -Dopenapi.update=true}
 */
@RunWith(SpringRunner.class)
@WebMvcTest
@ContextConfiguration(classes = OpenApiSpecDriftMocks.WebSlice.class)
@ImportAutoConfiguration({ SpringDocConfiguration.class, SpringDocConfigProperties.class,
		SpringDocWebMvcConfiguration.class, MultipleOpenApiSupportConfiguration.class })
@Import({ PreregOpenApiConfig.class, OpenApiProperties.class })
@WithMockUser
public class OpenApiSpecDriftTest extends OpenApiSpecDriftMocks {

	private static final List<String> GROUPS = List.of("application", "datasync", "captcha", "booking");

	/** {@code docs/openapi} at the repository root, relative to the module directory. */
	private static final Path SPEC_DIR = Paths.get("..", "..", "docs", "openapi");

	private static final ObjectMapper CANONICAL = JsonMapper.builder()
			.enable(SerializationFeature.INDENT_OUTPUT)
			.enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
			.enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
			.build();

	@Autowired
	private MockMvc mockMvc;

	@Test
	public void groupedSpecsMatchCommittedFiles() throws Exception {
		boolean update = Boolean.getBoolean("openapi.update");
		StringBuilder drift = new StringBuilder();
		for (String group : GROUPS) {
			String live = canonical(fetch("/v3/api-docs/" + group));
			Path file = SPEC_DIR.resolve(group + ".json");
			if (update) {
				Files.createDirectories(SPEC_DIR);
				Files.writeString(file, live, StandardCharsets.UTF_8);
				continue;
			}
			if (!Files.exists(file)) {
				drift.append("missing ").append(file).append('\n');
				continue;
			}
			String committed = Files.readString(file, StandardCharsets.UTF_8);
			if (!committed.equals(live)) {
				drift.append("drift in ").append(file).append('\n');
			}
		}
		assertEquals("OpenAPI spec drift. If the API change is intended, regenerate with "
				+ "-Dtest=OpenApiSpecDriftTest -Dopenapi.update=true and commit docs/openapi.\n" + drift, "",
				drift.toString());
	}

	@Test
	public void defaultSpecHasNoSwaggerUiRoutes() throws Exception {
		JsonNode paths = new ObjectMapper().readTree(fetch("/v3/api-docs")).path("paths");
		assertTrue("default spec should list API operations", paths.size() > 0);
		paths.fieldNames().forEachRemaining(
				p -> assertFalse("Swagger UI route in spec: " + p, p.contains("swagger-ui")));
	}

	private String fetch(String url) throws Exception {
		return mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
	}

	private static String canonical(String json) throws Exception {
		JsonNode node = CANONICAL.readTree(json);
		// MockMvc has no servlet context; record the real public base instead of "http://localhost".
		((com.fasterxml.jackson.databind.node.ObjectNode) node).putArray("servers").addObject().put("url",
				"/preregistration/v1");
		Object tree = CANONICAL.treeToValue(node, Object.class);
		return CANONICAL.writeValueAsString(tree).replace("\r\n", "\n") + "\n";
	}
}
