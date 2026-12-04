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

package sh.stubborn.oss.e2e;

import java.io.File;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import sh.stubborn.contract.stubrunner.StubConfiguration;
import sh.stubborn.contract.stubrunner.StubRunnerOptionsBuilder;
import sh.stubborn.contract.stubrunner.StubsMode;
import sh.stubborn.oss.stubdownloader.BrokerStubDownloaderBuilder;
import sh.stubborn.oss.stubdownloader.scc.SccBrokerStubDownloaderBuilder;

import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LatestVersionStubResolutionE2ETest {

	private static final String OLDER_VERSION = "1.0.0-fff";

	private static final String NEWER_VERSION = "1.0.0-aaa";

	private final String app = "latest-" + UUID.randomUUID().toString().substring(0, 8);

	private final RestClient broker = RestClient.builder()
		.baseUrl(SharedContainers.BROKER_URL)
		.defaultHeaders(headers -> headers.setBasicAuth("admin", "admin"))
		.build();

	@BeforeAll
	void publishTwoVersionsWhoseStringOrderContradictsPublishOrder() {
		this.broker.post()
			.uri("/api/v1/applications")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", this.app, "owner", "e2e"))
			.retrieve()
			.toBodilessEntity();
		publish(OLDER_VERSION);
		publish(NEWER_VERSION);
	}

	@Test
	void application_response_exposes_the_most_recently_published_version() {
		String application = this.broker.get()
			.uri("/api/v1/applications/{app}", this.app)
			.retrieve()
			.body(String.class);

		assertThat(application).as("GET /api/v1/applications/%s", this.app)
			.contains("\"latestVersion\":\"" + NEWER_VERSION + "\"");
	}

	@Test
	void stubborn_downloader_resolves_plus_to_the_most_recently_published_version() {
		BrokerStubDownloaderBuilder builder = new BrokerStubDownloaderBuilder();
		var options = new StubRunnerOptionsBuilder().withUsername("admin")
			.withPassword("admin")
			.withStubsMode(StubsMode.REMOTE)
			.withStubRepositoryRoot(
					Objects.requireNonNull(builder.resolve("stubborn://" + SharedContainers.BROKER_URL)))
			.build();

		Map.Entry<StubConfiguration, File> stubs = Objects.requireNonNull(builder.build(options))
			.downloadAndUnpackStubJar(new StubConfiguration("e2e", this.app, "+", "stubs"));

		assertThat(stubs).as("stubs for %s:+", this.app).isNotNull();
		assertThat(stubs.getKey().getVersion()).isEqualTo(NEWER_VERSION);
		assertThat(new File(stubs.getValue(), "contracts"))
			.isDirectoryRecursivelyContaining(file -> file.getName().startsWith(contractName(NEWER_VERSION)));
	}

	@Test
	void legacy_scc_downloader_resolves_plus_to_the_most_recently_published_version() {
		SccBrokerStubDownloaderBuilder builder = new SccBrokerStubDownloaderBuilder();
		var options = new org.springframework.cloud.contract.stubrunner.StubRunnerOptionsBuilder().withUsername("admin")
			.withPassword("admin")
			.withStubsMode(StubRunnerProperties.StubsMode.REMOTE)
			.withStubRepositoryRoot(Objects.requireNonNull(
					builder.resolve("sccbroker://" + SharedContainers.BROKER_URL, new DefaultResourceLoader())))
			.build();

		Map.Entry<org.springframework.cloud.contract.stubrunner.StubConfiguration, File> stubs = Objects
			.requireNonNull(builder.build(options))
			.downloadAndUnpackStubJar(
					new org.springframework.cloud.contract.stubrunner.StubConfiguration("e2e", this.app, "+", "stubs"));

		assertThat(stubs).as("stubs for %s:+", this.app).isNotNull();
		assertThat(stubs.getKey().getVersion()).isEqualTo(NEWER_VERSION);
	}

	private void publish(String version) {
		this.broker.post()
			.uri("/api/v1/applications/{app}/versions/{version}/contracts", this.app, version)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("contractName", contractName(version), "contentType",
					"application/x-spring-cloud-contract+yaml", "content",
					"request:\n  method: GET\n  url: /orders/1\nresponse:\n  status: 200"))
			.retrieve()
			.toBodilessEntity();
	}

	private static String contractName(String version) {
		return "get-order-" + version;
	}

}
