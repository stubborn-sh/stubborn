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

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import sh.stubborn.oss.application.ApplicationNotFoundException;
import sh.stubborn.oss.audit.AuditService;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ContractFileController.class)
@AutoConfigureTracing
@WithMockUser(roles = "ADMIN")
class ContractFileControllerTest {

	private static final byte[] SCHEMA = "{\"type\":\"record\",\"name\":\"Book\",\"fields\":[]}"
		.getBytes(StandardCharsets.UTF_8);

	private static final String SCHEMA_BASE64 = Base64.getEncoder().encodeToString(SCHEMA);

	@Autowired
	MockMvc mockMvc;

	@MockitoBean
	ContractFileService contractFileService;

	@SuppressWarnings("unused")
	@MockitoBean
	AuditService auditService;

	@Test
	void should_publish_file_and_return_201() throws Exception {
		// given
		ContractFile file = ContractFile.create(UUID.randomUUID(), "1.0.0", "avro/Book.avsc", SCHEMA, null);
		given(this.contractFileService.publish("order-service", "1.0.0", "avro/Book.avsc", SCHEMA, null))
			.willReturn(file);

		// when/then
		this.mockMvc
			.perform(post("/api/v1/applications/order-service/versions/1.0.0/files")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"path": "avro/Book.avsc", "content": "%s"}
						""".formatted(SCHEMA_BASE64)))
			.andExpect(status().isCreated())
			.andExpect(header().string("Location",
					"/api/v1/applications/order-service/versions/1.0.0/files/avro/Book.avsc"))
			.andExpect(jsonPath("$.path").value("avro/Book.avsc"))
			.andExpect(jsonPath("$.version").value("1.0.0"))
			.andExpect(jsonPath("$.content").value(SCHEMA_BASE64))
			.andExpect(jsonPath("$.contentHash").value(ContractService.computeContentHash(SCHEMA)));
	}

	@Test
	void should_return_400_when_content_is_not_base64() throws Exception {
		this.mockMvc
			.perform(post("/api/v1/applications/order-service/versions/1.0.0/files")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"path": "Book.avsc", "content": "not base64!"}
						"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		then(this.contractFileService).shouldHaveNoInteractions();
	}

	@Test
	void should_return_400_when_path_is_missing() throws Exception {
		this.mockMvc
			.perform(post("/api/v1/applications/order-service/versions/1.0.0/files")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"content": "%s"}
						""".formatted(SCHEMA_BASE64)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	void should_return_400_when_path_escapes_the_contracts_root() throws Exception {
		// given
		given(this.contractFileService.publish(eq("order-service"), eq("1.0.0"), eq("../Book.avsc"), any(), any()))
			.willThrow(new IllegalArgumentException("File path must be relative"));

		// when/then
		this.mockMvc
			.perform(post("/api/v1/applications/order-service/versions/1.0.0/files")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"path": "../Book.avsc", "content": "%s"}
						""".formatted(SCHEMA_BASE64)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	void should_return_404_when_application_not_found() throws Exception {
		// given
		given(this.contractFileService.publish(eq("unknown"), eq("1.0.0"), eq("Book.avsc"), any(), any()))
			.willThrow(new ApplicationNotFoundException("unknown"));

		// when/then
		this.mockMvc
			.perform(post("/api/v1/applications/unknown/versions/1.0.0/files").contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"path": "Book.avsc", "content": "%s"}
						""".formatted(SCHEMA_BASE64)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("APPLICATION_NOT_FOUND"));
	}

	@Test
	void should_return_409_when_file_already_exists() throws Exception {
		// given
		given(this.contractFileService.publish(eq("order-service"), eq("1.0.0"), eq("Book.avsc"), any(), any()))
			.willThrow(new ContractFileAlreadyExistsException("order-service", "1.0.0", "Book.avsc"));

		// when/then
		this.mockMvc
			.perform(post("/api/v1/applications/order-service/versions/1.0.0/files")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"path": "Book.avsc", "content": "%s"}
						""".formatted(SCHEMA_BASE64)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CONTRACT_FILE_ALREADY_EXISTS"));
	}

	@Test
	void should_list_files_of_a_version() throws Exception {
		// given
		ContractFile file = ContractFile.create(UUID.randomUUID(), "1.0.0", "avro/Book.avsc", SCHEMA, null);
		given(this.contractFileService.findByApplicationAndVersion(eq("order-service"), eq("1.0.0"),
				any(Pageable.class)))
			.willReturn(new PageImpl<>(List.of(file)));

		// when/then
		this.mockMvc.perform(get("/api/v1/applications/order-service/versions/1.0.0/files"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content", hasSize(1)))
			.andExpect(jsonPath("$.content[0].path").value("avro/Book.avsc"))
			.andExpect(jsonPath("$.content[0].content").value(SCHEMA_BASE64));
	}

	@Test
	void should_get_file_by_nested_path() throws Exception {
		// given
		ContractFile file = ContractFile.create(UUID.randomUUID(), "1.0.0", "avro/Book.avsc", SCHEMA, null);
		given(this.contractFileService.findByApplicationAndVersionAndPath("order-service", "1.0.0", "avro/Book.avsc"))
			.willReturn(file);

		// when/then
		this.mockMvc.perform(get("/api/v1/applications/order-service/versions/1.0.0/files/avro/Book.avsc"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.path").value("avro/Book.avsc"))
			.andExpect(jsonPath("$.content").value(SCHEMA_BASE64));
	}

	@Test
	void should_return_404_when_file_not_found() throws Exception {
		// given
		given(this.contractFileService.findByApplicationAndVersionAndPath("order-service", "1.0.0", "Book.avsc"))
			.willThrow(new ContractFileNotFoundException("order-service", "1.0.0", "Book.avsc"));

		// when/then
		this.mockMvc.perform(get("/api/v1/applications/order-service/versions/1.0.0/files/Book.avsc"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("CONTRACT_FILE_NOT_FOUND"));
	}

	@Test
	void should_delete_file_by_nested_path() throws Exception {
		this.mockMvc.perform(delete("/api/v1/applications/order-service/versions/1.0.0/files/avro/Book.avsc"))
			.andExpect(status().isNoContent());

		then(this.contractFileService).should().delete("order-service", "1.0.0", "avro/Book.avsc");
	}

}
