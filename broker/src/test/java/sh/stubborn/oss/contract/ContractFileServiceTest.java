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
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import sh.stubborn.oss.application.ApplicationNotFoundException;
import sh.stubborn.oss.application.ApplicationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

@ExtendWith(MockitoExtension.class)
class ContractFileServiceTest {

	private static final byte[] SCHEMA = "{\"type\":\"record\",\"name\":\"Book\",\"fields\":[]}"
		.getBytes(StandardCharsets.UTF_8);

	@Mock
	ContractFileRepository contractFileRepository;

	@Mock
	ApplicationService applicationService;

	ContractFileService contractFileService;

	UUID applicationId;

	@BeforeEach
	void setUp() {
		this.contractFileService = new ContractFileService(this.contractFileRepository, this.applicationService);
		this.applicationId = UUID.randomUUID();
	}

	@Test
	void should_publish_file_with_its_content_hash() {
		// given
		given(this.applicationService.findIdByName("order-service")).willReturn(this.applicationId);
		given(this.contractFileRepository.existsByApplicationIdAndVersionAndPath(this.applicationId, "1.0.0",
				"avro/Book.avsc"))
			.willReturn(false);
		given(this.contractFileRepository.save(any(ContractFile.class)))
			.willAnswer(invocation -> invocation.getArgument(0));

		// when
		ContractFile result = this.contractFileService.publish("order-service", "1.0.0", "avro/Book.avsc", SCHEMA,
				"main");

		// then
		assertThat(result.getApplicationId()).isEqualTo(this.applicationId);
		assertThat(result.getVersion()).isEqualTo("1.0.0");
		assertThat(result.getPath()).isEqualTo("avro/Book.avsc");
		assertThat(result.getContent()).isEqualTo(SCHEMA);
		assertThat(result.getBranch()).isEqualTo("main");
		assertThat(result.getContentHash()).isEqualTo(ContractService.computeContentHash(SCHEMA));
		then(this.contractFileRepository).should().save(any(ContractFile.class));
	}

	@Test
	void should_reject_path_escaping_the_contracts_root() {
		assertThatThrownBy(
				() -> this.contractFileService.publish("order-service", "1.0.0", "../Book.avsc", SCHEMA, null))
			.isInstanceOf(IllegalArgumentException.class);
		then(this.contractFileRepository).shouldHaveNoInteractions();
	}

	@Test
	void should_reject_invalid_version() {
		assertThatThrownBy(() -> this.contractFileService.publish("order-service", "latest", "Book.avsc", SCHEMA, null))
			.isInstanceOf(IllegalArgumentException.class);
		then(this.contractFileRepository).shouldHaveNoInteractions();
	}

	@Test
	void should_reject_empty_content() {
		byte[] empty = new byte[0];

		assertThatThrownBy(() -> this.contractFileService.publish("order-service", "1.0.0", "Book.avsc", empty, null))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("must not be empty");
	}

	@Test
	void should_reject_content_larger_than_one_mebibyte() {
		byte[] tooLarge = new byte[1024 * 1024 + 1];

		assertThatThrownBy(
				() -> this.contractFileService.publish("order-service", "1.0.0", "Book.avsc", tooLarge, null))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("must not exceed");
	}

	@Test
	void should_throw_when_file_already_exists() {
		// given
		given(this.applicationService.findIdByName("order-service")).willReturn(this.applicationId);
		given(this.contractFileRepository.existsByApplicationIdAndVersionAndPath(this.applicationId, "1.0.0",
				"Book.avsc"))
			.willReturn(true);

		// when/then
		assertThatThrownBy(() -> this.contractFileService.publish("order-service", "1.0.0", "Book.avsc", SCHEMA, null))
			.isInstanceOf(ContractFileAlreadyExistsException.class)
			.hasMessageContaining("Book.avsc");
	}

	@Test
	void should_throw_already_exists_when_concurrent_insert_violates_unique_constraint() {
		// given
		given(this.applicationService.findIdByName("order-service")).willReturn(this.applicationId);
		given(this.contractFileRepository.existsByApplicationIdAndVersionAndPath(this.applicationId, "1.0.0",
				"Book.avsc"))
			.willReturn(false);
		given(this.contractFileRepository.save(any(ContractFile.class)))
			.willThrow(new DataIntegrityViolationException("uq_contract_files_app_version_path"));

		// when/then
		assertThatThrownBy(() -> this.contractFileService.publish("order-service", "1.0.0", "Book.avsc", SCHEMA, null))
			.isInstanceOf(ContractFileAlreadyExistsException.class);
	}

	@Test
	void should_throw_when_application_not_found() {
		// given
		given(this.applicationService.findIdByName("unknown")).willThrow(new ApplicationNotFoundException("unknown"));

		// when/then
		assertThatThrownBy(() -> this.contractFileService.publish("unknown", "1.0.0", "Book.avsc", SCHEMA, null))
			.isInstanceOf(ApplicationNotFoundException.class);
	}

	@Test
	void should_list_files_of_a_version() {
		// given
		PageRequest pageable = PageRequest.of(0, 20);
		ContractFile file = ContractFile.create(this.applicationId, "1.0.0", "Book.avsc", SCHEMA, null);
		given(this.applicationService.findIdByName("order-service")).willReturn(this.applicationId);
		given(this.contractFileRepository.findByApplicationIdAndVersion(this.applicationId, "1.0.0", pageable))
			.willReturn(new PageImpl<>(List.of(file)));

		// when
		Page<ContractFile> result = this.contractFileService.findByApplicationAndVersion("order-service", "1.0.0",
				pageable);

		// then
		assertThat(result.getContent()).containsExactly(file);
	}

	@Test
	void should_find_file_by_path() {
		// given
		ContractFile file = ContractFile.create(this.applicationId, "1.0.0", "avro/Book.avsc", SCHEMA, null);
		given(this.applicationService.findIdByName("order-service")).willReturn(this.applicationId);
		given(this.contractFileRepository.findByApplicationIdAndVersionAndPath(this.applicationId, "1.0.0",
				"avro/Book.avsc"))
			.willReturn(Optional.of(file));

		// when
		ContractFile result = this.contractFileService.findByApplicationAndVersionAndPath("order-service", "1.0.0",
				"avro/Book.avsc");

		// then
		assertThat(result).isSameAs(file);
	}

	@Test
	void should_throw_when_file_not_found() {
		// given
		given(this.applicationService.findIdByName("order-service")).willReturn(this.applicationId);
		given(this.contractFileRepository.findByApplicationIdAndVersionAndPath(this.applicationId, "1.0.0",
				"Book.avsc"))
			.willReturn(Optional.empty());

		// when/then
		assertThatThrownBy(() -> this.contractFileService.findByApplicationAndVersionAndPath("order-service", "1.0.0",
				"Book.avsc"))
			.isInstanceOf(ContractFileNotFoundException.class)
			.hasMessageContaining("Book.avsc");
	}

	@Test
	void should_delete_file() {
		// given
		ContractFile file = ContractFile.create(this.applicationId, "1.0.0", "Book.avsc", SCHEMA, null);
		given(this.applicationService.findIdByName("order-service")).willReturn(this.applicationId);
		given(this.contractFileRepository.findByApplicationIdAndVersionAndPath(this.applicationId, "1.0.0",
				"Book.avsc"))
			.willReturn(Optional.of(file));

		// when
		this.contractFileService.delete("order-service", "1.0.0", "Book.avsc");

		// then
		then(this.contractFileRepository).should().delete(file);
	}

}
