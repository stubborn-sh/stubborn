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
package sh.stubborn.oss.security;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import sh.stubborn.oss.TestcontainersConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * After a broker upgrade the browser must pick up the new UI without clearing its cache:
 * the SPA shell is always revalidated, content-hashed bundles are cached for good, and a
 * bundle from an older release is a plain {@code 404}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class SpaCachingE2ETest {

	private static final Pattern BUNDLE = Pattern.compile("src=\"(/assets/[^\"]+\\.js)\"");

	/**
	 * Later than any build timestamp. Release jars stamp every entry with 1980-01-01, so
	 * a browser holding an older {@code index.html} sends an equivalent date.
	 */
	private static final String LATER_THAN_ANY_BUILD = "Fri, 01 Jan 2100 00:00:00 GMT";

	@LocalServerPort
	int port;

	RestClient restClient;

	@BeforeEach
	void setUp() {
		this.restClient = RestClient.builder()
			.baseUrl("http://localhost:" + this.port)
			.defaultHeaders(headers -> headers.setBasicAuth("admin", "admin"))
			.defaultStatusHandler(HttpStatusCode::isError, (req, res) -> {
			})
			.build();
	}

	@ParameterizedTest
	@ValueSource(strings = { "/", "/dashboard", "/applications/some-app", "/index.html" })
	void should_make_the_browser_revalidate_the_spa_shell(String path) {
		// when
		ResponseEntity<String> response = get(path, null);

		// then
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).contains("<div id=\"root\">");
		assertThat(response.getHeaders().getCacheControl()).contains("no-cache");
		assertThat(response.getHeaders().getFirst(HttpHeaders.LAST_MODIFIED)).isNull();
	}

	@Test
	void should_not_answer_304_based_on_the_build_timestamp() {
		// when — the browser revalidates the index.html it cached from an older release
		ResponseEntity<String> response = get("/dashboard", LATER_THAN_ANY_BUILD);

		// then
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).contains("<div id=\"root\">");
	}

	@Test
	void should_cache_content_hashed_bundles_for_a_year() {
		// given
		String bundle = firstBundleOf(get("/dashboard", null).getBody());

		// when
		ResponseEntity<String> response = get(bundle, null);

		// then
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getHeaders().getCacheControl()).contains("max-age=31536000")
			.contains("public")
			.contains("immutable")
			.doesNotContain("no-store");
	}

	@Test
	void should_return_404_for_a_bundle_from_an_older_release() {
		// when
		ResponseEntity<String> response = get("/assets/index-C3e0X0Rx.js", null);

		// then
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	void should_return_404_for_an_unknown_api_path() {
		// when
		ResponseEntity<String> response = get("/api/v1/does-not-exist.json", null);

		// then
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	private ResponseEntity<String> get(String path, @Nullable String ifModifiedSince) {
		return this.restClient.get().uri(path).headers(headers -> {
			if (ifModifiedSince != null) {
				headers.set(HttpHeaders.IF_MODIFIED_SINCE, ifModifiedSince);
			}
		}).retrieve().toEntity(String.class);
	}

	private static String firstBundleOf(@Nullable String html) {
		Matcher matcher = BUNDLE.matcher(Objects.requireNonNull(html));
		assertThat(matcher.find()).as("index.html references a bundle under /assets").isTrue();
		return matcher.group(1);
	}

}
