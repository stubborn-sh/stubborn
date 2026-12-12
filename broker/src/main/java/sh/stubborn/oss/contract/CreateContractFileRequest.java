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

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * Request to store a file a contract references.
 *
 * @param path path relative to the version's contracts root
 * @param content the file's bytes, Base64-encoded (at most 1 MiB once decoded)
 * @param branch optional branch the file was published from
 */
record CreateContractFileRequest(@NotBlank @Size(max = 512) String path,
		@NotBlank @Size(max = 1_398_104) String content, @Nullable @Size(max = 128) String branch) {
}
