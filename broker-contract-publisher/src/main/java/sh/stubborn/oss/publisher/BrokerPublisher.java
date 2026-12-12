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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Public facade for publishing contracts to the SCC Broker. Scans a directory for
 * contract files and publishes each one via the broker REST API.
 *
 * <p>
 * Usage: <pre>{@code
 * BrokerPublisher publisher = BrokerPublisher.create("http://localhost:8080", "admin", "admin");
 * PublishSummary summary = publisher.publish("my-app", "1.0.0",
 *     Path.of("src/test/resources/contracts"), "My App", "team");
 * }</pre>
 */
public final class BrokerPublisher {

	private static final Logger log = LoggerFactory.getLogger(BrokerPublisher.class);

	private final BrokerContractPublisher delegate;

	private BrokerPublisher(BrokerContractPublisher delegate) {
		this.delegate = delegate;
	}

	/**
	 * Creates a new publisher targeting the given broker URL with HTTP Basic credentials.
	 * @param brokerUrl broker base URL (e.g. {@code http://localhost:8080})
	 * @param username HTTP Basic username
	 * @param password HTTP Basic password
	 * @return a configured publisher
	 */
	public static BrokerPublisher create(String brokerUrl, String username, String password) {
		return new BrokerPublisher(new BrokerContractPublisher(brokerUrl, username, password));
	}

	/**
	 * Publishes all contract files found in the given directory to the broker, followed
	 * by the files their YAML references relative to themselves ({@code bodyFromFile},
	 * {@code bodyFromFileAsBytes}, {@code fileContentFromFileAsBytes},
	 * {@code kafka.avro.schemaFromFile}). Auto-registers the application if it does not
	 * already exist.
	 * @param applicationName broker application name
	 * @param applicationVersion version to publish contracts under
	 * @param contractsDirectory directory containing contract files
	 * @param description optional application description
	 * @param owner application owner
	 * @return summary of the publishing operation
	 */
	public PublishSummary publish(String applicationName, String applicationVersion, Path contractsDirectory,
			@Nullable String description, String owner) {
		log.info("Publishing contracts for {}:{} from {}", applicationName, applicationVersion, contractsDirectory);
		// Scan first, so a contract with a broken file reference publishes nothing
		ContractScanner.Result scanned = Files.isDirectory(contractsDirectory)
				? ContractScanner.scan(contractsDirectory) : null;
		PublishResult appResult = this.delegate.registerApplication(applicationName, description, owner);
		if (scanned == null) {
			log.warn("Contracts directory does not exist: {}", contractsDirectory);
			return new PublishSummary(appResult, 0, 0, List.of());
		}
		if (scanned.contracts().isEmpty()) {
			log.warn("No contract files found in {}", contractsDirectory);
			return new PublishSummary(appResult, 0, 0, List.of());
		}
		int published = 0;
		int skipped = 0;
		List<String> names = new ArrayList<>();
		for (ContractFile contract : scanned.contracts()) {
			names.add(contract.name());
			if (this.delegate.publishContract(applicationName, applicationVersion, contract) == PublishResult.CREATED) {
				published++;
			}
			else {
				skipped++;
			}
		}
		int publishedFiles = 0;
		int skippedFiles = 0;
		List<String> paths = new ArrayList<>();
		for (ReferencedFile file : scanned.files()) {
			paths.add(file.path());
			if (this.delegate.publishFile(applicationName, applicationVersion, file) == PublishResult.CREATED) {
				publishedFiles++;
			}
			else {
				skippedFiles++;
			}
		}
		log.info("Published {} contracts ({} skipped) and {} referenced files ({} skipped) for {}:{}", published,
				skipped, publishedFiles, skippedFiles, applicationName, applicationVersion);
		return new PublishSummary(appResult, published, skipped, List.copyOf(names), publishedFiles, skippedFiles,
				List.copyOf(paths));
	}

}
