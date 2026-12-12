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

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileKeysTest {

	@Test
	void should_discover_the_file_keys_of_the_contract_specification() {
		// when
		List<String> keys = FileKeys.discover();

		// then
		assertThat(keys).contains("bodyFromFile", "bodyFromFileAsBytes", "fileContentFromFileAsBytes",
				"schemaFromFile");
	}

	@Test
	void should_skip_metadata_classes_whose_field_types_are_not_on_the_classpath() throws Exception {
		// given: AMQP metadata (stubborn-contract-verifier-spring) holds Spring AMQP
		// types,
		// which this module's test classpath does not have
		Class<?> amqpMessageMetadata = Class
			.forName("sh.stubborn.contract.verifier.messaging.amqp.AmqpMetadata$MessageAmqpMetadata");
		assertThatThrownBy(amqpMessageMetadata::getDeclaredFields).isInstanceOf(NoClassDefFoundError.class);

		// when
		List<String> keys = FileKeys.discover();

		// then
		assertThat(keys).contains("schemaFromFile");
	}

	@Test
	void should_list_each_file_key_once_in_order() {
		// when
		List<String> keys = FileKeys.discover();

		// then
		assertThat(keys).doesNotHaveDuplicates().isSorted();
	}

}
