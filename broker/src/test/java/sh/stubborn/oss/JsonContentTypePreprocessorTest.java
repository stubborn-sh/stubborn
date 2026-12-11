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
package sh.stubborn.oss;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.restdocs.operation.OperationRequest;
import org.springframework.restdocs.operation.OperationRequestFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.CONTENT_TYPE;
import static sh.stubborn.oss.JsonContentTypePreprocessor.withoutJsonCharset;

class JsonContentTypePreprocessorTest {

	@Test
	void should_drop_the_charset_of_a_json_request() {
		// given
		OperationRequest request = request("application/json;charset=UTF-8");

		// when
		OperationRequest preprocessed = withoutJsonCharset().preprocess(request);

		// then
		assertThat(preprocessed.getHeaders().get(CONTENT_TYPE)).containsExactly("application/json");
		assertThat(preprocessed.getContentAsString()).isEqualTo("{}");
	}

	@Test
	void should_drop_the_charset_of_a_json_based_request() {
		// given
		OperationRequest request = request("application/vnd.stubborn+json;charset=UTF-8");

		// when
		OperationRequest preprocessed = withoutJsonCharset().preprocess(request);

		// then
		assertThat(preprocessed.getHeaders().get(CONTENT_TYPE)).containsExactly("application/vnd.stubborn+json");
	}

	@Test
	void should_keep_the_charset_of_a_request_that_is_not_json() {
		// given
		OperationRequest request = request("text/plain;charset=UTF-8");

		// when
		OperationRequest preprocessed = withoutJsonCharset().preprocess(request);

		// then
		assertThat(preprocessed).isSameAs(request);
	}

	@Test
	void should_keep_a_request_without_a_content_type() {
		// given
		OperationRequest request = new OperationRequestFactory().create(URI.create("http://localhost/api"),
				HttpMethod.GET, new byte[0], new HttpHeaders(), List.of());

		// when
		OperationRequest preprocessed = withoutJsonCharset().preprocess(request);

		// then
		assertThat(preprocessed).isSameAs(request);
	}

	private static OperationRequest request(String contentType) {
		HttpHeaders headers = new HttpHeaders();
		headers.add(CONTENT_TYPE, contentType);
		return new OperationRequestFactory().create(URI.create("http://localhost/api"), HttpMethod.POST,
				"{}".getBytes(), headers, List.of());
	}

}
