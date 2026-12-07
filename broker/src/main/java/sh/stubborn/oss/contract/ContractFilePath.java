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

import java.util.regex.Pattern;

/**
 * Path of a file a contract references, relative to the root of an application version's
 * contracts. Only plain relative paths are accepted: {@code /}-separated, no empty,
 * {@code .} or {@code ..} segments, no leading {@code /}, no {@code \}, no drive letter
 * and no control characters — so a stub downloader can write the file under its contracts
 * directory without it ever landing outside.
 *
 * @param value the relative path
 */
public record ContractFilePath(String value) {

	private static final int MAX_LENGTH = 512;

	private static final Pattern FORBIDDEN_CHARACTERS = Pattern.compile("[\\\\:\\p{Cntrl}]");

	public ContractFilePath {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("File path must not be blank");
		}
		if (value.length() > MAX_LENGTH) {
			throw new IllegalArgumentException(
					"File path must not exceed " + MAX_LENGTH + " characters, got " + value.length());
		}
		if (value.startsWith("/") || FORBIDDEN_CHARACTERS.matcher(value).find()) {
			throw new IllegalArgumentException("File path must be a relative path with '/' separators: " + value);
		}
		for (String segment : value.split("/", -1)) {
			if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
				throw new IllegalArgumentException("File path must not contain empty, '.' or '..' segments: " + value);
			}
		}
	}

	public static ContractFilePath of(String value) {
		return new ContractFilePath(value);
	}

}
