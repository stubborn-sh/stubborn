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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ContractScannerTest {

	@TempDir
	Path dir;

	@Test
	void should_collect_avro_schema_file_referenced_by_a_contract() throws IOException {
		// given
		write("book-returned.yaml", """
				metadata:
				  kafka:
				    avro:
				      schemaFromFile: avro/Book.avsc
				""");
		write("avro/Book.avsc", "{\"type\":\"record\"}");

		// when
		ContractScanner.Result result = ContractScanner.scan(this.dir);

		// then
		assertThat(result.contracts()).extracting(ContractFile::name).containsExactly("book-returned");
		assertThat(result.files())
			.extracting(ReferencedFile::path, f -> new String(f.content(), StandardCharsets.UTF_8))
			.containsExactly(tuple("avro/Book.avsc", "{\"type\":\"record\"}"));
	}

	@Test
	void should_collect_body_files_and_leave_them_out_of_the_contracts() throws IOException {
		// given
		write("orders/create.yml", """
				request:
				  method: POST
				  bodyFromFile: "request.json"
				  multipart:
				    named:
				      - paramName: file
				        fileContentFromFileAsBytes: 'upload.bin' # raw bytes
				response:
				  status: 200
				  bodyFromFileAsBytes: response.json
				""");
		write("orders/request.json", "{\"id\":1}");
		write("orders/response.json", "{\"ok\":true}");
		Files.write(this.dir.resolve("orders/upload.bin"), new byte[] { 0, 1, 2 });

		// when
		ContractScanner.Result result = ContractScanner.scan(this.dir);

		// then
		assertThat(result.contracts()).extracting(ContractFile::name).containsExactly("create");
		assertThat(result.files()).extracting(ReferencedFile::path)
			.containsExactly("request.json", "upload.bin", "response.json");
		assertThat(result.files().get(1).content()).containsExactly(0, 1, 2);
	}

	@Test
	void should_upload_a_file_referenced_by_several_contracts_once() throws IOException {
		// given
		write("a.yaml", "outputMessage:\n  bodyFromFile: shared.json\n");
		write("b.yaml", "outputMessage:\n  bodyFromFile: shared.json\n");
		write("shared.json", "{}");

		// when
		ContractScanner.Result result = ContractScanner.scan(this.dir);

		// then
		assertThat(result.contracts()).extracting(ContractFile::name).containsExactly("a", "b");
		assertThat(result.files()).extracting(ReferencedFile::path).containsExactly("shared.json");
	}

	@Test
	void should_fail_when_referenced_file_is_missing() throws IOException {
		// given
		write("book-returned.yaml", "metadata:\n  kafka:\n    avro:\n      schemaFromFile: Missing.avsc\n");

		// when/then
		assertThatThrownBy(() -> ContractScanner.scan(this.dir)).isInstanceOf(BrokerPublishException.class)
			.hasMessageContaining("Missing.avsc")
			.hasMessageContaining("book-returned.yaml");
	}

	@Test
	void should_fail_when_referenced_file_is_outside_the_contract_directory() throws IOException {
		// given
		write("orders/create.yaml", "request:\n  bodyFromFile: ../shared/request.json\n");
		write("shared/request.json", "{}");

		// when/then
		assertThatThrownBy(() -> ContractScanner.scan(this.dir)).isInstanceOf(BrokerPublishException.class)
			.hasMessageContaining("../shared/request.json");
	}

	@Test
	void should_fail_when_two_contracts_reference_different_files_under_the_same_path() throws IOException {
		// given — the publisher flattens contract names, so both land at the root
		write("orders/create.yaml", "request:\n  bodyFromFile: request.json\n");
		write("orders/request.json", "{\"order\":1}");
		write("payments/create-payment.yaml", "request:\n  bodyFromFile: request.json\n");
		write("payments/request.json", "{\"payment\":1}");

		// when/then
		assertThatThrownBy(() -> ContractScanner.scan(this.dir)).isInstanceOf(BrokerPublishException.class)
			.hasMessageContaining("request.json");
	}

	@Test
	void should_ignore_references_in_groovy_contracts() throws IOException {
		// given
		write("create.groovy", "Contract.make { request { bodyFromFile: 'x.json' } }");

		// when
		ContractScanner.Result result = ContractScanner.scan(this.dir);

		// then
		assertThat(result.contracts()).extracting(ContractFile::name).containsExactly("create");
		assertThat(result.files()).isEmpty();
	}

	private void write(String relativePath, String content) throws IOException {
		Path file = this.dir.resolve(relativePath);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}

}
