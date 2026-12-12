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

/**
 * Summary of a contract publishing operation.
 *
 * @param appResult whether the application was newly created or already existed
 * @param publishedCount number of contracts newly published
 * @param skippedCount number of contracts skipped (already existed)
 * @param contractNames names of all contracts processed
 * @param publishedFileCount number of referenced files newly uploaded
 * @param skippedFileCount number of referenced files skipped (already existed)
 * @param filePaths paths of all referenced files processed
 */
public record PublishSummary(PublishResult appResult, int publishedCount, int skippedCount, List<String> contractNames,
		int publishedFileCount, int skippedFileCount, List<String> filePaths) {

	/**
	 * A summary of a publishing operation that uploaded no referenced files.
	 * @param appResult whether the application was newly created or already existed
	 * @param publishedCount number of contracts newly published
	 * @param skippedCount number of contracts skipped (already existed)
	 * @param contractNames names of all contracts processed
	 */
	public PublishSummary(PublishResult appResult, int publishedCount, int skippedCount, List<String> contractNames) {
		this(appResult, publishedCount, skippedCount, contractNames, 0, 0, List.of());
	}

}
