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

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.ClassUtils;
import sh.stubborn.contract.spec.FileKey;
import sh.stubborn.contract.verifier.converter.YamlContract;
import sh.stubborn.contract.verifier.util.SpringCloudContractMetadata;

/**
 * The YAML keys whose value is a file referenced relative to the contract, read from the
 * contract specification: every field annotated with {@link FileKey}, in
 * {@link YamlContract} and in the contract metadata classes on the classpath. A key added
 * to the specification is picked up without changing the publisher.
 */
final class FileKeys {

	private static final Logger log = LoggerFactory.getLogger(FileKeys.class);

	private static final String SPECIFICATION_PACKAGE = "sh.stubborn.contract";

	private FileKeys() {
	}

	/**
	 * The file keys of the contract specification.
	 * @return each key once, sorted
	 */
	static List<String> discover() {
		Set<String> keys = new TreeSet<>();
		Set<Class<?>> visited = new HashSet<>();
		collect(YamlContract.class, keys, visited);
		for (Class<?> metadata : metadataClasses()) {
			collect(metadata, keys, visited);
		}
		return List.copyOf(keys);
	}

	/**
	 * Collects the file keys of a specification type and of the specification types its
	 * fields hold, directly or as the elements of a collection or map.
	 */
	private static void collect(Class<?> type, Set<String> keys, Set<Class<?>> visited) {
		if (!type.getName().startsWith(SPECIFICATION_PACKAGE) || type.isEnum() || !visited.add(type)) {
			return;
		}
		Field[] fields;
		try {
			fields = type.getDeclaredFields();
		}
		catch (LinkageError ex) {
			// e.g. AMQP metadata without Spring AMQP: a type that cannot load its own
			// fields
			// is not one this publisher can read contracts with either
			log.debug("Skipping {} while looking for file keys: {}", type.getName(), ex.toString());
			return;
		}
		for (Field field : fields) {
			if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
				continue;
			}
			if (field.isAnnotationPresent(FileKey.class)) {
				keys.add(field.getName());
			}
			collect(field.getType(), keys, visited);
			if (field.getGenericType() instanceof ParameterizedType parameterized) {
				for (Type argument : parameterized.getActualTypeArguments()) {
					if (argument instanceof Class<?> argumentType) {
						collect(argumentType, keys, visited);
					}
				}
			}
		}
	}

	/**
	 * The contract metadata classes on the classpath. Metadata is a map in
	 * {@link YamlContract}, keyed by each class's
	 * {@link SpringCloudContractMetadata#key()}, so these classes cannot be reached by
	 * walking its fields.
	 */
	private static List<Class<?>> metadataClasses() {
		ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
		scanner.addIncludeFilter(new AssignableTypeFilter(SpringCloudContractMetadata.class));
		return scanner.findCandidateComponents(SPECIFICATION_PACKAGE)
			.stream()
			.map(definition -> definition.getBeanClassName())
			.filter(Objects::nonNull)
			.<Class<?>>map(name -> ClassUtils.resolveClassName(name, FileKeys.class.getClassLoader()))
			.toList();
	}

}
