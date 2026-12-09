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

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Broker users from {@code stubborn.broker.security.users}. When any are configured they
 * replace the development users in every profile.
 *
 * @param users the users the broker accepts with HTTP Basic
 */
@ConfigurationProperties("stubborn.broker.security")
record BrokerSecurityProperties(List<User> users) {

	static final List<String> ROLES = List.of("READER", "PUBLISHER", "ADMIN");

	private static final PasswordEncoder PASSWORDS = PasswordEncoderFactories.createDelegatingPasswordEncoder();

	BrokerSecurityProperties(@Nullable List<User> users) {
		this.users = (users != null) ? List.copyOf(users) : List.of();
		Set<String> seen = new HashSet<>();
		for (User user : this.users) {
			if (!seen.add(user.username())) {
				throw new IllegalArgumentException(
						"stubborn.broker.security.users: user '" + user.username() + "' is configured more than once");
			}
		}
	}

	/**
	 * One broker user.
	 *
	 * @param username the login name
	 * @param password the password with its encoding prefix, such as
	 * {@code {bcrypt}$2a$10$...} or {@code {noop}secret}
	 * @param roles any of {@code READER}, {@code PUBLISHER} and {@code ADMIN}
	 */
	record User(String username, String password, List<String> roles) {

		User(@Nullable String username, @Nullable String password, @Nullable List<String> roles) {
			if (username == null || username.isBlank()) {
				throw new IllegalArgumentException("stubborn.broker.security.users: every user needs a username");
			}
			this.username = username;
			if (password == null || !password.matches("^\\{[^}]+}.+")) {
				throw new IllegalArgumentException("stubborn.broker.security.users: the password of '" + username
						+ "' needs an encoding prefix, such as {bcrypt}$2a$10$... or {noop}secret");
			}
			try {
				// an empty raw password short-circuits before the prefix is looked up
				PASSWORDS.matches("prefix-check", password);
			}
			catch (IllegalArgumentException ex) {
				throw new IllegalArgumentException("stubborn.broker.security.users: the password of '" + username
						+ "' has the unknown encoding prefix " + password.substring(0, password.indexOf('}') + 1)
						+ ", use {bcrypt}, {argon2}, {pbkdf2}, {scrypt} or {noop}");
			}
			this.password = password;
			if (roles == null || roles.isEmpty()) {
				throw new IllegalArgumentException("stubborn.broker.security.users: user '" + username
						+ "' needs at least one role, one of " + String.join(", ", ROLES));
			}
			this.roles = roles.stream().map(role -> normalizeRole(username, role)).distinct().toList();
		}

		private static String normalizeRole(String username, String role) {
			String normalized = role.strip().toUpperCase(Locale.ROOT);
			if (!ROLES.contains(normalized)) {
				throw new IllegalArgumentException("stubborn.broker.security.users: user '" + username
						+ "' has unknown role '" + role + "', expected one of " + String.join(", ", ROLES));
			}
			return normalized;
		}

	}

}
