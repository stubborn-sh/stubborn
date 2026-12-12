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

import java.net.URI;
import java.util.Base64;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API for the files contracts reference relative to themselves. A file is addressed
 * by its path relative to the version's contracts root, which may contain {@code /}.
 */
@RestController
@RequestMapping("/api/v1/applications/{name}/versions/{version}/files")
class ContractFileController {

	private final ContractFileService contractFileService;

	ContractFileController(ContractFileService contractFileService) {
		this.contractFileService = contractFileService;
	}

	@PostMapping
	ResponseEntity<ContractFileResponse> publish(@PathVariable String name, @PathVariable String version,
			@Valid @RequestBody CreateContractFileRequest request) {
		byte[] content = Base64.getDecoder().decode(request.content());
		ContractFile file = this.contractFileService.publish(name, version, request.path(), content, request.branch());
		URI location = URI.create("/api/v1/applications/" + name + "/versions/" + version + "/files/" + request.path());
		return ResponseEntity.created(location).body(ContractFileResponse.from(file));
	}

	@GetMapping
	ResponseEntity<Page<ContractFileResponse>> list(@PathVariable String name, @PathVariable String version,
			Pageable pageable) {
		return ResponseEntity.ok(this.contractFileService.findByApplicationAndVersion(name, version, pageable)
			.map(ContractFileResponse::from));
	}

	@GetMapping("/{*path}")
	ResponseEntity<ContractFileResponse> getByPath(@PathVariable String name, @PathVariable String version,
			@PathVariable String path) {
		return ResponseEntity.ok(ContractFileResponse
			.from(this.contractFileService.findByApplicationAndVersionAndPath(name, version, relative(path))));
	}

	@DeleteMapping("/{*path}")
	ResponseEntity<Void> delete(@PathVariable String name, @PathVariable String version, @PathVariable String path) {
		this.contractFileService.delete(name, version, relative(path));
		return ResponseEntity.noContent().build();
	}

	/**
	 * A {@code {*path}} capture keeps the leading {@code /}; files are stored without.
	 */
	private static String relative(String capturedPath) {
		return capturedPath.startsWith("/") ? capturedPath.substring(1) : capturedPath;
	}

}
