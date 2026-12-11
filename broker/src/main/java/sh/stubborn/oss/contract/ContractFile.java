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

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

/**
 * A file a contract references relative to itself, such as a {@code bodyFromFile} payload
 * or a {@code schemaFromFile} Avro schema, stored for an application version. Files are
 * immutable: they are created and deleted, never updated.
 */
@Entity
@Table(name = "contract_files")
class ContractFile {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "application_id", nullable = false)
	private UUID applicationId;

	@Column(nullable = false, length = 64)
	private String version;

	@Column(nullable = false, length = 512)
	private String path;

	@Column(nullable = false)
	private byte[] content;

	@Column(name = "content_hash", nullable = false, length = 64)
	private String contentHash;

	@Column(length = 128)
	private @Nullable String branch;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected ContractFile() {
	}

	private ContractFile(UUID applicationId, String version, String path, byte[] content, @Nullable String branch) {
		ContractVersion.of(version);
		ContractFilePath.of(path);
		if (branch != null) {
			BranchName.of(branch);
		}
		this.applicationId = applicationId;
		this.version = version;
		this.path = path;
		this.content = content.clone();
		this.contentHash = ContractService.computeContentHash(content);
		this.branch = branch;
		this.createdAt = Instant.now();
	}

	static ContractFile create(UUID applicationId, String version, String path, byte[] content,
			@Nullable String branch) {
		return new ContractFile(applicationId, version, path, content, branch);
	}

	UUID getId() {
		return this.id;
	}

	UUID getApplicationId() {
		return this.applicationId;
	}

	String getVersion() {
		return this.version;
	}

	String getPath() {
		return this.path;
	}

	byte[] getContent() {
		return this.content.clone();
	}

	String getContentHash() {
		return this.contentHash;
	}

	@Nullable String getBranch() {
		return this.branch;
	}

	Instant getCreatedAt() {
		return this.createdAt;
	}

}
