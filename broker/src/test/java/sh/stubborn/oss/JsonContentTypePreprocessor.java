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

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.restdocs.operation.OperationRequest;
import org.springframework.restdocs.operation.OperationRequestFactory;
import org.springframework.restdocs.operation.preprocess.OperationPreprocessor;
import org.springframework.restdocs.operation.preprocess.OperationPreprocessorAdapter;

/**
 * Documents JSON requests with a {@code Content-Type} that has no charset.
 * <p>
 * MockMvc appends the request encoding ({@code ;charset=UTF-8}), and the stubs generated
 * from the documented request match that header exactly. WireMock's Jetty 12.1 lowercases
 * the charset of the requests it receives, so such a stub never matches a client.
 * {@code application/json} defines no charset parameter (RFC 8259), so the stubs expect
 * plain {@code application/json}, which every Jetty version leaves as it is.
 */
public final class JsonContentTypePreprocessor extends OperationPreprocessorAdapter {

	private static final OperationRequestFactory REQUEST_FACTORY = new OperationRequestFactory();

	private JsonContentTypePreprocessor() {
	}

	public static OperationPreprocessor withoutJsonCharset() {
		return new JsonContentTypePreprocessor();
	}

	@Override
	public OperationRequest preprocess(OperationRequest request) {
		MediaType contentType = request.getHeaders().getContentType();
		if (contentType == null || contentType.getCharset() == null || !isJson(contentType)) {
			return request;
		}
		HttpHeaders headers = new HttpHeaders();
		headers.putAll(request.getHeaders());
		headers.setContentType(new MediaType(contentType.getType(), contentType.getSubtype()));
		return REQUEST_FACTORY.createFrom(request, headers);
	}

	private static boolean isJson(MediaType contentType) {
		return MediaType.APPLICATION_JSON.isCompatibleWith(contentType)
				|| "json".equals(contentType.getSubtypeSuffix());
	}

}
