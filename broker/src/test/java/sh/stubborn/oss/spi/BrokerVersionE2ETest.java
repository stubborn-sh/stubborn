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
package sh.stubborn.oss.spi;

import java.util.Map;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;
import sh.stubborn.oss.TestcontainersConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The build writes {@code META-INF/build-info.properties}, so a running broker reports
 * its own Maven version.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class BrokerVersionE2ETest {

	@LocalServerPort
	int port;

	@Test
	@SuppressWarnings("rawtypes")
	void should_report_the_project_version() {
		// when
		Map info = RestClient.create("http://localhost:" + this.port)
			.get()
			.uri("/api/v1/broker/info")
			.retrieve()
			.body(Map.class);

		// then
		assertThat(info).isNotNull().extractingByKey("version").asString().matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?");
	}

}
