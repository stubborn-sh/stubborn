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

import java.util.Map;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Which users the broker accepts: the ones configured under
 * {@code stubborn.broker.security.users} in every profile, otherwise the development
 * users outside {@code production}, otherwise none of ours (Spring Boot's single
 * {@code spring.security.user} then applies).
 */
class UserConfigTest {

	private static final PasswordEncoder PASSWORDS = PasswordEncoderFactories.createDelegatingPasswordEncoder();

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(UserConfig.class);

	@Test
	void should_use_configured_users_instead_of_the_development_users() {
		this.runner
			.withPropertyValues("stubborn.broker.security.users[0].username=ci-publisher",
					"stubborn.broker.security.users[0].password={noop}ci-secret",
					"stubborn.broker.security.users[0].roles[0]=PUBLISHER",
					"stubborn.broker.security.users[1].username=monitoring",
					"stubborn.broker.security.users[1].password={noop}watch",
					"stubborn.broker.security.users[1].roles[0]=READER")
			.run(context -> {
				UserDetailsService users = context.getBean(UserDetailsService.class);
				assertUser(users.loadUserByUsername("ci-publisher"), "ci-secret", "ROLE_PUBLISHER");
				assertUser(users.loadUserByUsername("monitoring"), "watch", "ROLE_READER");
				assertThatExceptionOfType(UsernameNotFoundException.class)
					.isThrownBy(() -> users.loadUserByUsername("admin"));
			});
	}

	@Test
	void should_use_configured_users_in_the_production_profile() {
		this.runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("production"))
			.withPropertyValues("stubborn.broker.security.users[0].username=ops",
					"stubborn.broker.security.users[0].password={noop}ops-secret",
					"stubborn.broker.security.users[0].roles[0]=ADMIN")
			.run(context -> assertUser(context.getBean(UserDetailsService.class).loadUserByUsername("ops"),
					"ops-secret", "ROLE_ADMIN"));
	}

	@Test
	void should_accept_bcrypt_passwords_and_several_roles() {
		String hash = "{bcrypt}" + new BCryptPasswordEncoder().encode("s3cret");
		this.runner
			.withPropertyValues("stubborn.broker.security.users[0].username=lead",
					"stubborn.broker.security.users[0].password=" + hash,
					"stubborn.broker.security.users[0].roles=reader,publisher")
			.run(context -> assertUser(context.getBean(UserDetailsService.class).loadUserByUsername("lead"), "s3cret",
					"ROLE_READER", "ROLE_PUBLISHER"));
	}

	@Test
	void should_bind_users_from_environment_variables() {
		this.runner
			.withInitializer(context -> context.getEnvironment()
				.getPropertySources()
				.addFirst(new SystemEnvironmentPropertySource(
						"test-" + StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
						Map.of("STUBBORN_BROKER_SECURITY_USERS_0_USERNAME", "ci-publisher",
								"STUBBORN_BROKER_SECURITY_USERS_0_PASSWORD", "{noop}ci-secret",
								"STUBBORN_BROKER_SECURITY_USERS_0_ROLES_0", "PUBLISHER"))))
			.run(context -> assertUser(context.getBean(UserDetailsService.class).loadUserByUsername("ci-publisher"),
					"ci-secret", "ROLE_PUBLISHER"));
	}

	@Test
	void should_keep_the_development_users_when_none_are_configured() {
		this.runner.run(context -> {
			UserDetailsService users = context.getBean(UserDetailsService.class);
			assertUser(users.loadUserByUsername("admin"), "admin", "ROLE_ADMIN");
			assertUser(users.loadUserByUsername("publisher"), "publisher", "ROLE_PUBLISHER");
			assertUser(users.loadUserByUsername("reader"), "reader", "ROLE_READER");
		});
	}

	@Test
	void should_leave_production_without_users_to_spring_boot() {
		this.runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("production"))
			.run(context -> assertThat(context).doesNotHaveBean(UserDetailsService.class));
	}

	@Test
	void should_reject_an_unknown_role() {
		this.runner
			.withPropertyValues("stubborn.broker.security.users[0].username=ci",
					"stubborn.broker.security.users[0].password={noop}x",
					"stubborn.broker.security.users[0].roles[0]=SUPERUSER")
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("SUPERUSER")
				.hasMessageContaining("READER, PUBLISHER, ADMIN"));
	}

	@Test
	void should_reject_a_password_without_an_encoding_prefix() {
		this.runner
			.withPropertyValues("stubborn.broker.security.users[0].username=ci",
					"stubborn.broker.security.users[0].password=plain-text",
					"stubborn.broker.security.users[0].roles[0]=READER")
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("'ci'")
				.hasMessageContaining("{bcrypt}")
				.hasMessageNotContaining("plain-text"));
	}

	@Test
	void should_reject_an_unknown_encoding_prefix() {
		this.runner
			.withPropertyValues("stubborn.broker.security.users[0].username=ci",
					"stubborn.broker.security.users[0].password={rot13}frperg",
					"stubborn.broker.security.users[0].roles[0]=READER")
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("{rot13}")
				.hasMessageNotContaining("frperg"));
	}

	@Test
	void should_reject_a_user_without_roles() {
		this.runner
			.withPropertyValues("stubborn.broker.security.users[0].username=ci",
					"stubborn.broker.security.users[0].password={noop}x")
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("'ci'")
				.hasMessageContaining("role"));
	}

	@Test
	void should_reject_duplicate_usernames() {
		this.runner.withPropertyValues("stubborn.broker.security.users[0].username=ci",
				"stubborn.broker.security.users[0].password={noop}a",
				"stubborn.broker.security.users[0].roles[0]=READER", "stubborn.broker.security.users[1].username=ci",
				"stubborn.broker.security.users[1].password={noop}b",
				"stubborn.broker.security.users[1].roles[0]=ADMIN")
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("'ci'")
				.hasMessageContaining("more than once"));
	}

	private static void assertUser(UserDetails user, String rawPassword, String... authorities) {
		assertThat(PASSWORDS.matches(rawPassword, user.getPassword())).as("password of %s", user.getUsername())
			.isTrue();
		assertThat(user.getAuthorities()).extracting(Object::toString).containsExactlyInAnyOrder(authorities);
	}

}
