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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContractFilePathTest {

	@ParameterizedTest
	@ValueSource(
			strings = { "Book.avsc", "avro/Book.avsc", "orders/payloads/request.json", "a-b_c.d/e f.bin", ".hidden" })
	void should_accept_relative_paths(String path) {
		// when
		ContractFilePath result = ContractFilePath.of(path);

		// then
		assertThat(result.value()).isEqualTo(path);
	}

	@ParameterizedTest
	@ValueSource(strings = { "/etc/passwd", "../Book.avsc", "avro/../../Book.avsc", "avro/..", "./Book.avsc",
			"avro//Book.avsc", "avro/", "avro\\Book.avsc", "C:/Book.avsc", "avro/\u0000.avsc" })
	void should_reject_paths_that_are_not_plain_relative_paths(String path) {
		assertThatThrownBy(() -> ContractFilePath.of(path)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void should_reject_blank_path() {
		assertThatThrownBy(() -> ContractFilePath.of(" ")).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("must not be blank");
	}

	@Test
	void should_reject_path_exceeding_max_length() {
		String path = "a".repeat(513);

		assertThatThrownBy(() -> ContractFilePath.of(path)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("must not exceed");
	}

}
