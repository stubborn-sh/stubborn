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
package sh.stubborn.oss.stubdownloader;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.github.tomakehurst.wiremock.common.Json;
import com.github.tomakehurst.wiremock.stubbing.StubMapping;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sh.stubborn.contract.spec.Contract;
import sh.stubborn.contract.stubrunner.StubConfiguration;
import sh.stubborn.contract.stubrunner.StubDownloader;
import sh.stubborn.contract.stubrunner.StubRunnerOptions;
import sh.stubborn.contract.verifier.converter.YamlContractConverter;
import sh.stubborn.contract.verifier.dsl.wiremock.WireMockStubStrategy;
import sh.stubborn.contract.verifier.file.ContractMetadata;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * Downloads contracts from the Stubborn Broker REST API and writes them to a temp
 * directory structured as the stub runner expects ({@code contracts/} and
 * {@code mappings/} subdirectories).
 */
class BrokerStubDownloader implements StubDownloader {

	private static final Logger log = LoggerFactory.getLogger(BrokerStubDownloader.class);

	private static final int CONTRACTS_PAGE_SIZE = 100;

	private static final int FILES_PAGE_SIZE = 100;

	private final RestClient restClient;

	private final ObjectMapper objectMapper;

	private final @Nullable String consumerName;

	private final @Nullable String consumerVersion;

	BrokerStubDownloader(StubRunnerOptions options, BrokerResource resource) {
		RestClient.Builder builder = RestClient.builder().baseUrl(resource.getBrokerUrl());
		String username = resolveCredential(options, "username");
		String password = resolveCredential(options, "password");
		if (username != null && password != null) {
			log.info("Authenticating to broker as '{}'", username);
			builder.defaultHeaders(headers -> headers.setBasicAuth(username, password));
		}
		else {
			log.warn("No broker credentials configured — requests will be unauthenticated");
		}
		builder.defaultStatusHandler(HttpStatusCode::isError, (req, res) -> {
			log.error("Broker API error: {} {} for {}", res.getStatusCode(), res.getStatusText(), req.getURI());
		});
		this.restClient = builder.build();
		this.objectMapper = new ObjectMapper();
		this.consumerName = resolveProperty(options, "consumer.name");
		this.consumerVersion = resolveProperty(options, "consumer.version");
		if (this.consumerName == null || this.consumerVersion == null) {
			log.debug("No consumer identity configured — dependencies on resolved providers will not be recorded. "
					+ "Set stubborn.contract.stubrunner.consumer.name and .consumer.version to enable it.");
		}
	}

	@Override
	@SuppressWarnings("unchecked")
	public Map.@Nullable Entry<StubConfiguration, File> downloadAndUnpackStubJar(StubConfiguration config) {
		String appName = config.getArtifactId();
		String version = resolveVersion(config);
		if (version == null) {
			log.warn("Could not resolve version for {}", appName);
			return null;
		}
		log.info("Downloading contracts from broker for {}:{}", appName, version);
		List<Map<String, Object>> contracts = fetchContracts(appName, version);
		if (contracts == null) {
			return null;
		}
		recordDependencyOn(appName);
		if (contracts.isEmpty()) {
			log.warn("Empty contracts list for {}:{}", appName, version);
			return null;
		}
		try {
			Path tempDir = Files.createTempDirectory("broker-stubs-" + appName + "-" + version);
			Path contractsDir = tempDir.resolve("contracts");
			Files.createDirectories(contractsDir);
			Path mappingsDir = tempDir.resolve("mappings");
			Files.createDirectories(mappingsDir);
			// Referenced files first: converting a contract resolves its bodyFromFile
			// (and schemaFromFile) relative to the contract file.
			writeReferencedFiles(appName, version, contractsDir);
			for (Map<String, Object> contract : contracts) {
				String name = (String) contract.get("contractName");
				String content = (String) contract.get("content");
				if (name == null || content == null) {
					continue;
				}
				// A contract name that resolves outside the contracts directory is
				// skipped, as a referenced file's path is.
				Path contractFile = insideOf(contractsDir,
						contractFileName(name, (String) contract.get("contentType")));
				if (contractFile != null) {
					// contractName may carry a subdirectory (e.g.
					// "order/shouldCreateOrder"), so
					// create the parent directory before writing the nested contract
					// file.
					Path contractParent = contractFile.getParent();
					if (contractParent != null) {
						Files.createDirectories(contractParent);
					}
					Files.writeString(contractFile, content, StandardCharsets.UTF_8);
					convertToWireMockMapping(contractFile, name, mappingsDir);
				}
			}
			StubConfiguration resolved = new StubConfiguration(config.getGroupId(), config.getArtifactId(), version,
					config.getClassifier());
			log.info("Downloaded {} contracts to {}", contracts.size(), tempDir);
			return new AbstractMap.SimpleEntry<>(resolved, tempDir.toFile());
		}
		catch (IOException ex) {
			throw new IllegalStateException("Failed to write contracts to temp directory", ex);
		}
	}

	/**
	 * Downloads every page of the files the version's contracts reference and writes each
	 * under the contracts directory at its path. A broker without the files endpoint
	 * (404) or one that fails to answer leaves the stubs without them: contracts that
	 * reference no file still work.
	 */
	@SuppressWarnings("unchecked")
	private void writeReferencedFiles(String appName, String version, Path contractsDir) throws IOException {
		int page = 0;
		boolean last = false;
		while (!last) {
			ResponseEntity<String> response = this.restClient.get()
				.uri("/api/v1/applications/{app}/versions/{ver}/files?page={page}&size={size}", appName, version, page,
						FILES_PAGE_SIZE)
				.retrieve()
				.toEntity(String.class);
			String json = response.getBody();
			if (response.getStatusCode().isError() || json == null || json.isBlank()) {
				if (response.getStatusCode().value() != HttpStatus.NOT_FOUND.value()) {
					log.warn("Could not download referenced files for {}:{} (HTTP {})", appName, version,
							response.getStatusCode().value());
				}
				return;
			}
			Map<String, Object> body;
			try {
				body = this.objectMapper.readValue(json, Map.class);
			}
			catch (JacksonException ex) {
				log.warn("Broker returned invalid JSON for referenced files of {}:{}", appName, version, ex);
				return;
			}
			if (!(body.get("content") instanceof List<?> files)) {
				return;
			}
			for (Object item : files) {
				if (item instanceof Map<?, ?> file && file.get("path") instanceof String path
						&& file.get("content") instanceof String content) {
					writeReferencedFile(contractsDir, path, content);
				}
			}
			last = files.isEmpty() || !Boolean.FALSE.equals(body.get("last"));
			page++;
		}
	}

	private static void writeReferencedFile(Path contractsDir, String path, String base64Content) throws IOException {
		Path target = insideOf(contractsDir, path);
		if (target == null) {
			return;
		}
		Path parent = target.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		try {
			Files.write(target, Base64.getDecoder().decode(base64Content));
		}
		catch (IllegalArgumentException ex) {
			log.warn("Ignoring broker file [{}]: its content is not valid Base64", path);
		}
	}

	/**
	 * Resolves a broker-supplied relative path under the given directory, or returns
	 * {@code null} (and warns) when it would land outside it.
	 */
	static @Nullable Path insideOf(Path directory, String relativePath) {
		Path root = directory.toAbsolutePath().normalize();
		Path target = root.resolve(relativePath).normalize();
		if (!target.startsWith(root) || target.equals(root)) {
			log.warn("Ignoring broker path [{}]: it resolves outside {}", relativePath, root);
			return null;
		}
		return target;
	}

	/**
	 * Every contract of the version, fetched page by page until the broker reports the
	 * last one. Returns {@code null} when the broker has no stubs to offer: the
	 * application or version is unknown (404), or the first page is empty-bodied.
	 */
	@SuppressWarnings("unchecked")
	private @Nullable List<Map<String, Object>> fetchContracts(String appName, String version) {
		List<Map<String, Object>> contracts = new ArrayList<>();
		int page = 0;
		boolean last = false;
		while (!last) {
			ResponseEntity<String> response = this.restClient.get()
				.uri("/api/v1/applications/{app}/versions/{ver}/contracts?page={page}&size={size}", appName, version,
						page, CONTRACTS_PAGE_SIZE)
				.retrieve()
				.toEntity(String.class);
			HttpStatusCode status = response.getStatusCode();
			if (page == 0 && status.value() == HttpStatus.NOT_FOUND.value()) {
				// The broker returns 404 (e.g. {"code":"APPLICATION_NOT_FOUND"}) when the
				// app or version is unknown. Treat it as "no stubs available" so the stub
				// runner can decide (fail fast per stubs-mode, or skip) instead of
				// failing
				// context loading with a misleading "unexpected response format" error.
				log.warn("Broker has no stubs for {}:{} (application or version not found)", appName, version);
				return null;
			}
			if (status.isError()) {
				throw new IllegalStateException("Broker returned " + status.value() + " for " + appName + ":" + version
						+ " (contracts page " + page + "): " + response.getBody());
			}
			String json = response.getBody();
			if (json == null || json.isBlank()) {
				if (page == 0) {
					log.warn("No contracts found for {}:{}", appName, version);
					return null;
				}
				break;
			}
			Map<String, Object> body;
			try {
				body = this.objectMapper.readValue(json, Map.class);
			}
			catch (JacksonException ex) {
				log.error("Failed to parse contracts JSON from broker (response was: {})", json, ex);
				throw new IllegalStateException("Broker returned invalid JSON for contracts: " + json, ex);
			}
			if (!(body.get("content") instanceof List<?> content)) {
				log.error("Unexpected response format from broker (missing 'content' field): {}", json);
				throw new IllegalStateException("Broker returned unexpected response format: " + json);
			}
			contracts.addAll((List<Map<String, Object>>) content);
			last = content.isEmpty() || !Boolean.FALSE.equals(body.get("last"));
			page++;
		}
		return contracts;
	}

	/**
	 * Converts a YAML contract file to a WireMock JSON mapping and writes it to the
	 * mappings directory. Uses Stubborn Contract's {@link YamlContractConverter} and
	 * {@link WireMockStubStrategy} for the conversion.
	 */
	private static void convertToWireMockMapping(Path contractFile, String contractName, Path mappingsDir) {
		try {
			Collection<Contract> parsed = YamlContractConverter.INSTANCE.convertFrom(contractFile.toFile());
			int index = 0;
			for (Contract contract : parsed) {
				ContractMetadata metadata = new ContractMetadata(contractFile, false, 1, null, contract);
				WireMockStubStrategy strategy = new WireMockStubStrategy(contractName, metadata, contract);
				StubMapping mapping = strategy.toWireMockClientStub();
				if (mapping != null) {
					String jsonFileName = parsed.size() == 1 ? contractName + ".json"
							: contractName + "_" + index + ".json";
					Path mappingFile = mappingsDir.resolve(jsonFileName);
					// contractName may carry a subdirectory, so create parent dirs before
					// writing.
					Path mappingParent = mappingFile.getParent();
					if (mappingParent != null) {
						Files.createDirectories(mappingParent);
					}
					Files.writeString(mappingFile, Json.write(mapping), StandardCharsets.UTF_8);
				}
				index++;
			}
		}
		catch (Exception | LinkageError ex) {
			// Best-effort conversion: contracts are still delivered even if the WireMock
			// mapping step fails or the converter is not classpath-compatible.
			log.warn("Failed to convert contract {} to WireMock mapping", contractName, ex);
		}
	}

	/**
	 * Tells the broker that this consumer depends on the provider whose stubs it just
	 * resolved, so can-i-deploy knows about the relationship before any verification has
	 * been recorded. Requires the consumer's identity to be configured; without it there
	 * is nothing to attribute the dependency to and the call is skipped.
	 * <p>
	 * Strictly best effort. Resolving stubs is what the caller asked for, and it must not
	 * fail because the broker rejected, or never received, a bookkeeping call.
	 */
	private void recordDependencyOn(String providerName) {
		if (this.consumerName == null || this.consumerVersion == null) {
			return;
		}
		try {
			this.restClient.post()
				.uri("/api/v1/applications/{app}/versions/{ver}/dependencies", this.consumerName, this.consumerVersion)
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("provider", providerName))
				.retrieve()
				.toBodilessEntity();
			log.debug("Recorded dependency {}:{} -> {}", this.consumerName, this.consumerVersion, providerName);
		}
		catch (RuntimeException ex) {
			log.debug("Could not record dependency {}:{} -> {}: {}", this.consumerName, this.consumerVersion,
					providerName, ex.getMessage());
		}
	}

	/**
	 * Resolves an arbitrary stub runner property, checking the Stubborn prefix first,
	 * then the legacy Spring Cloud Contract prefix, then the bare {@code stubrunner.} one
	 * — the same order {@link #resolveCredential} uses.
	 */
	private static @Nullable String resolveProperty(StubRunnerOptions options, String key) {
		Map<String, String> props = options.getProperties();
		if (props == null) {
			return null;
		}
		String value = props.get("stubborn.contract.stubrunner." + key);
		if (value != null) {
			return value;
		}
		value = props.get("spring.cloud.contract.stubrunner." + key);
		if (value != null) {
			return value;
		}
		return props.get("stubrunner." + key);
	}

	/**
	 * Resolves a credential (username or password) from StubRunnerOptions. Checks
	 * options.getUsername()/getPassword() first, then falls back to the properties map
	 * with keys like {@code stubborn.contract.stubrunner.username} (or the legacy
	 * {@code spring.cloud.contract.stubrunner.username}) or {@code stubrunner.username}.
	 */
	private static @Nullable String resolveCredential(StubRunnerOptions options, String key) {
		String value = "username".equals(key) ? options.getUsername() : options.getPassword();
		if (value != null) {
			return value;
		}
		Map<String, String> props = options.getProperties();
		if (props == null) {
			return null;
		}
		value = props.get("stubborn.contract.stubrunner." + key);
		if (value != null) {
			return value;
		}
		// Legacy Spring Cloud Contract prefix, still accepted for backward compatibility.
		value = props.get("spring.cloud.contract.stubrunner." + key);
		if (value != null) {
			return value;
		}
		return props.get("stubrunner." + key);
	}

	@SuppressWarnings("unchecked")
	private @Nullable String resolveVersion(StubConfiguration config) {
		if (!config.isVersionChanging()) {
			return config.getVersion();
		}
		log.info("Resolving latest version for {} from broker", config.getArtifactId());
		String json = this.restClient.get()
			.uri("/api/v1/applications/{app}", config.getArtifactId())
			.retrieve()
			.body(String.class);
		if (json == null) {
			return null;
		}
		try {
			Map<String, Object> app = this.objectMapper.readValue(json, Map.class);
			Object latestVersion = app.get("latestVersion");
			return latestVersion != null ? latestVersion.toString() : null;
		}
		catch (JacksonException ex) {
			log.warn("Failed to resolve latest version for {}", config.getArtifactId(), ex);
			return null;
		}
	}

	/**
	 * The file a downloaded contract is written to. Publishers send the contract name
	 * without its extension, so the content type decides it: a Groovy contract must stay
	 * {@code .groovy} to be read as Groovy, everything else is YAML.
	 * @param name the contract name from the broker
	 * @param contentType the contract's content type, if any
	 * @return the file name, relative to the contracts directory
	 */
	static String contractFileName(String name, @Nullable String contentType) {
		if (name.endsWith(".yaml") || name.endsWith(".yml") || name.endsWith(".groovy")) {
			return name;
		}
		boolean groovy = contentType != null && contentType.toLowerCase(Locale.ROOT).contains("groovy");
		return name + (groovy ? ".groovy" : ".yaml");
	}

}
