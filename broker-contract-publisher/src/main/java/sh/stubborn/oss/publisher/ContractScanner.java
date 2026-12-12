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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the contracts in a directory and the files their YAML references relative to
 * themselves.
 *
 * <p>
 * The publisher publishes a contract under its bare file name, so the broker's stub
 * downloader writes every contract at the root of its contracts directory. A referenced
 * file is therefore uploaded under its reference as written, normalised (e.g.
 * {@code avro/Book.avsc}), which the downloader writes next to the contract so the
 * reference resolves again. A referenced file is never published as a contract itself.
 *
 * <p>
 * References are found line by line in block-style YAML, as contracts are written, and as
 * the JS publisher finds them; Groovy and Kotlin contracts are not scanned. The keys that
 * hold a reference are the contract specification's {@code @FileKey} fields, see
 * {@link FileKeys}.
 */
final class ContractScanner {

	/** Read from the contract specification's {@code @FileKey} fields. */
	private static final List<String> FILE_KEYS = FileKeys.discover();

	private static final Pattern DOUBLE_QUOTED = Pattern.compile("^\"((?:[^\"\\\\]|\\\\.)*)\"");

	private static final Pattern SINGLE_QUOTED = Pattern.compile("^'((?:[^']|'')*)'");

	private static final Pattern TRAILING_COMMENT = Pattern.compile("[ \\t]+#.*$");

	private ContractScanner() {
	}

	/**
	 * The contracts and referenced files of a directory.
	 *
	 * @param contracts contracts in path order, without the files they reference
	 * @param files referenced files, each once, in the order first referenced
	 */
	record Result(List<ContractFile> contracts, List<ReferencedFile> files) {
	}

	static Result scan(Path directory) {
		List<Path> candidates = contractCandidates(directory);
		Set<Path> referencedOnDisk = new HashSet<>();
		Map<String, ReferencedFile> files = new LinkedHashMap<>();
		for (Path contract : candidates) {
			if (isYaml(contract)) {
				for (String reference : referencedFiles(read(contract))) {
					ReferencedFile file = resolve(directory, contract, reference);
					referencedOnDisk.add(directoryOf(contract).resolve(reference).normalize());
					ReferencedFile existing = files.putIfAbsent(file.path(), file);
					if (existing != null && !Arrays.equals(existing.content(), file.content())) {
						throw new BrokerPublishException("Contracts reference different files under the same path ["
								+ file.path() + "]; contracts are published by file name, so referenced files with"
								+ " the same relative path must have the same content");
					}
				}
			}
		}
		List<ContractFile> contracts = new ArrayList<>();
		for (Path candidate : candidates) {
			if (!referencedOnDisk.contains(candidate.normalize())) {
				String filename = candidate.getFileName().toString();
				String contentType = ContractContentType.fromExtension(filename);
				if (contentType != null) {
					contracts.add(new ContractFile(ContractContentType.stripExtension(filename), read(candidate),
							contentType));
				}
			}
		}
		return new Result(List.copyOf(contracts), List.copyOf(files.values()));
	}

	private static List<Path> contractCandidates(Path directory) {
		try (Stream<Path> walk = Files.walk(directory)) {
			return walk.filter(Files::isRegularFile)
				.filter(file -> ContractContentType.fromExtension(file.getFileName().toString()) != null)
				.sorted()
				.toList();
		}
		catch (IOException ex) {
			throw new BrokerPublishException("Failed to scan contracts directory: " + directory, ex);
		}
	}

	private static ReferencedFile resolve(Path root, Path contract, String reference) {
		Path relative = Path.of(reference).normalize();
		if (relative.isAbsolute() || relative.startsWith("..") || reference.contains("\\")) {
			throw new BrokerPublishException("Contract " + root.relativize(contract) + " references [" + reference
					+ "] outside its own directory; referenced files must sit next to or below the contract");
		}
		Path onDisk = directoryOf(contract).resolve(relative);
		if (!Files.isRegularFile(onDisk)) {
			throw new BrokerPublishException(
					"Contract " + root.relativize(contract) + " references [" + reference + "], which does not exist");
		}
		try {
			return new ReferencedFile(relative.toString().replace('\\', '/'), Files.readAllBytes(onDisk));
		}
		catch (IOException ex) {
			throw new BrokerPublishException("Failed to read referenced file: " + onDisk, ex);
		}
	}

	private static Path directoryOf(Path file) {
		Path parent = file.getParent();
		return (parent != null) ? parent : Path.of("");
	}

	private static String read(Path file) {
		try {
			return Files.readString(file);
		}
		catch (IOException ex) {
			throw new BrokerPublishException("Failed to read contract file: " + file, ex);
		}
	}

	private static boolean isYaml(Path file) {
		String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
		return name.endsWith(".yaml") || name.endsWith(".yml");
	}

	/** The files a YAML contract references, as written in it. */
	static List<String> referencedFiles(String content) {
		List<String> paths = new ArrayList<>();
		for (String line : content.lines().toList()) {
			String entry = line.stripLeading();
			if (entry.startsWith("- ")) {
				entry = entry.substring(2).stripLeading();
			}
			for (String key : FILE_KEYS) {
				if (entry.startsWith(key)) {
					String rest = entry.substring(key.length()).stripLeading();
					if (rest.startsWith(":")) {
						String path = scalar(rest.substring(1).strip());
						if (!path.isEmpty()) {
							paths.add(path);
						}
					}
				}
			}
		}
		return paths;
	}

	/**
	 * The value of a single-line YAML scalar: quoted, or plain with an optional comment.
	 */
	private static String scalar(String value) {
		if (value.startsWith("\"")) {
			Matcher matcher = DOUBLE_QUOTED.matcher(value);
			return matcher.find() ? matcher.group(1).replace("\\\"", "\"").replace("\\\\", "\\") : "";
		}
		if (value.startsWith("'")) {
			Matcher matcher = SINGLE_QUOTED.matcher(value);
			return matcher.find() ? matcher.group(1).replace("''", "'") : "";
		}
		return TRAILING_COMMENT.matcher(value).replaceFirst("");
	}

}
