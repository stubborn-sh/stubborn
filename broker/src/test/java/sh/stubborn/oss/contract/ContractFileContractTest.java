/*
 * Copyright 2026-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package sh.stubborn.oss.contract;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.restdocs.test.autoconfigure.AutoConfigureRestDocs;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.restdocs.mockmvc.RestDocumentationResultHandler;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import sh.stubborn.oss.audit.AuditService;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.restdocs.mockmvc.MockMvcRestDocumentation.document;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static sh.stubborn.contract.wiremock.restdocs.SpringCloudContractRestDocs.dslContract;
import static sh.stubborn.oss.JsonContentTypePreprocessor.withoutJsonCharset;
import static org.springframework.restdocs.operation.preprocess.Preprocessors.preprocessRequest;

@Tag("generate-stubs")
@WebMvcTest(ContractFileController.class)
@AutoConfigureTracing
@AutoConfigureRestDocs
@WithMockUser(roles = "PUBLISHER")
class ContractFileContractTest {

	/** The schema file {@link ContractContractTest#BOOK_RETURNED} references. */
	static final byte[] BOOK_SCHEMA = "{\"type\":\"record\",\"name\":\"Book\",\"fields\":[]}"
		.getBytes(StandardCharsets.UTF_8);

	private static final String BOOK_SCHEMA_BASE64 = Base64.getEncoder().encodeToString(BOOK_SCHEMA);

	@Autowired
	MockMvc mockMvc;

	@MockitoBean
	ContractFileService contractFileService;

	@SuppressWarnings("unused")
	@MockitoBean
	AuditService auditService;

	@Test
	void should_publish_file() throws Exception {
		// given
		ContractFile file = ContractFile.create(UUID.randomUUID(), "1.0.0", "avro/Book.avsc", BOOK_SCHEMA, null);
		given(this.contractFileService.publish("order-service", "1.0.0", "avro/Book.avsc", BOOK_SCHEMA, null))
			.willReturn(file);

		// when/then
		this.mockMvc
			.perform(post("/api/v1/applications/order-service/versions/1.0.0/files")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"path": "avro/Book.avsc", "content": "%s"}
						""".formatted(BOOK_SCHEMA_BASE64)))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location",
					"/api/v1/applications/order-service/versions/1.0.0/files/avro/Book.avsc"))
			.andDo(contractDocument("publish-file"));
	}

	@Test
	void should_return_409_when_file_already_exists() throws Exception {
		// given
		given(this.contractFileService.publish("existing-service", "1.0.0", "avro/Book.avsc", BOOK_SCHEMA, null))
			.willThrow(new ContractFileAlreadyExistsException("existing-service", "1.0.0", "avro/Book.avsc"));

		// when/then
		this.mockMvc
			.perform(post("/api/v1/applications/existing-service/versions/1.0.0/files")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"path": "avro/Book.avsc", "content": "%s"}
						""".formatted(BOOK_SCHEMA_BASE64)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CONTRACT_FILE_ALREADY_EXISTS"))
			.andDo(contractDocument("publish-file-conflict"));
	}

	@Test
	void should_list_files_for_version() throws Exception {
		// given
		ContractFile file = ContractFile.create(UUID.randomUUID(), "1.0.0", "avro/Book.avsc", BOOK_SCHEMA, null);
		given(this.contractFileService.findByApplicationAndVersion(eq("order-service"), eq("1.0.0"),
				any(Pageable.class)))
			.willReturn(new PageImpl<>(List.of(file)));

		// when/then
		this.mockMvc.perform(get("/api/v1/applications/order-service/versions/1.0.0/files"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content", hasSize(1)))
			.andExpect(jsonPath("$.content[0].path").value("avro/Book.avsc"))
			.andDo(contractDocument("list-files"));
	}

	private static RestDocumentationResultHandler contractDocument(String identifier) {
		return document(identifier, preprocessRequest(withoutJsonCharset()), dslContract());
	}

}
