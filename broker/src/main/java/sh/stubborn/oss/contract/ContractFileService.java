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

import java.util.UUID;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.micrometer.observation.annotation.Observed;
import org.jspecify.annotations.Nullable;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import sh.stubborn.oss.application.ApplicationService;

/**
 * Stores the files contracts reference relative to themselves ({@code bodyFromFile},
 * {@code bodyFromFileAsBytes}, {@code fileContentFromFileAsBytes},
 * {@code kafka.avro.schemaFromFile}) for an application version.
 */
@Service
public class ContractFileService {

	static final int MAX_CONTENT_BYTES = 1024 * 1024;

	private final ContractFileRepository contractFileRepository;

	private final ApplicationService applicationService;

	ContractFileService(ContractFileRepository contractFileRepository, ApplicationService applicationService) {
		this.contractFileRepository = contractFileRepository;
		this.applicationService = applicationService;
	}

	@CircuitBreaker(name = "database")
	@Observed(name = "broker.contract-file.publish")
	@Transactional
	ContractFile publish(String applicationName, String version, String path, byte[] content, @Nullable String branch) {
		ContractVersion.of(version);
		ContractFilePath.of(path);
		if (branch != null) {
			BranchName.of(branch);
		}
		if (content.length == 0) {
			throw new IllegalArgumentException("File content must not be empty");
		}
		if (content.length > MAX_CONTENT_BYTES) {
			throw new IllegalArgumentException(
					"File content must not exceed " + MAX_CONTENT_BYTES + " bytes, got " + content.length);
		}
		UUID applicationId = this.applicationService.findIdByName(applicationName);
		if (this.contractFileRepository.existsByApplicationIdAndVersionAndPath(applicationId, version, path)) {
			throw new ContractFileAlreadyExistsException(applicationName, version, path);
		}
		try {
			return this.contractFileRepository.save(ContractFile.create(applicationId, version, path, content, branch));
		}
		catch (DataIntegrityViolationException ex) {
			throw new ContractFileAlreadyExistsException(applicationName, version, path, ex);
		}
	}

	Page<ContractFile> findByApplicationAndVersion(String applicationName, String version, Pageable pageable) {
		UUID applicationId = this.applicationService.findIdByName(applicationName);
		return this.contractFileRepository.findByApplicationIdAndVersion(applicationId, version, pageable);
	}

	ContractFile findByApplicationAndVersionAndPath(String applicationName, String version, String path) {
		UUID applicationId = this.applicationService.findIdByName(applicationName);
		return this.contractFileRepository.findByApplicationIdAndVersionAndPath(applicationId, version, path)
			.orElseThrow(() -> new ContractFileNotFoundException(applicationName, version, path));
	}

	@Transactional
	void delete(String applicationName, String version, String path) {
		this.contractFileRepository.delete(findByApplicationAndVersionAndPath(applicationName, version, path));
	}

}
