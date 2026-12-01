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
package sh.stubborn.oss.publisher;

import java.util.Arrays;
import java.util.Objects;

/**
 * A file a contract references relative to itself ({@code bodyFromFile},
 * {@code bodyFromFileAsBytes}, {@code fileContentFromFileAsBytes},
 * {@code kafka.avro.schemaFromFile}), to be uploaded next to the contracts.
 *
 * @param path path relative to the published contracts' root, with {@code /} separators
 * @param content the file's bytes
 */
record ReferencedFile(String path, byte[] content) {

	ReferencedFile {
		content = content.clone();
	}

	@Override
	public byte[] content() {
		return this.content.clone();
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof ReferencedFile that && this.path.equals(that.path)
				&& Arrays.equals(this.content, that.content);
	}

	@Override
	public int hashCode() {
		return Objects.hash(this.path, Arrays.hashCode(this.content));
	}

	@Override
	public String toString() {
		return "ReferencedFile[path=" + this.path + ", size=" + this.content.length + "]";
	}

}
