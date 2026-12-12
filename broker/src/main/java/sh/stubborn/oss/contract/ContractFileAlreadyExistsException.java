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

public class ContractFileAlreadyExistsException extends RuntimeException {

	public ContractFileAlreadyExistsException(String applicationName, String version, String path) {
		super(message(applicationName, version, path));
	}

	public ContractFileAlreadyExistsException(String applicationName, String version, String path, Throwable cause) {
		super(message(applicationName, version, path), cause);
	}

	private static String message(String applicationName, String version, String path) {
		return "Contract file already exists: " + path + " for application " + applicationName + " version " + version;
	}

}
