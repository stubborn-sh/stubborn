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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

/**
 * The users the broker accepts with HTTP Basic:
 * <ul>
 * <li>the users configured under {@code stubborn.broker.security.users}, in every
 * profile;</li>
 * <li>otherwise, outside the {@code production} profile, the development users
 * {@code reader}, {@code publisher} and {@code admin}, whose passwords are their
 * names;</li>
 * <li>otherwise none of ours, so Spring Boot's single {@code spring.security.user}
 * applies.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BrokerSecurityProperties.class)
class UserConfig {

	private static final Logger log = LoggerFactory.getLogger(UserConfig.class);

	@Bean
	@Conditional(UsersConfigured.class)
	UserDetailsService configuredUsers(BrokerSecurityProperties properties) {
		log.info("Using {} broker user(s) from stubborn.broker.security.users", properties.users().size());
		return new InMemoryUserDetailsManager(properties.users()
			.stream()
			.map(user -> User.withUsername(user.username())
				.password(user.password())
				.roles(user.roles().toArray(String[]::new))
				.build())
			.toArray(UserDetails[]::new));
	}

	@Bean
	@Profile("!production")
	@Conditional(NoUsersConfigured.class)
	UserDetailsService developmentUsers() {
		var reader = User.withDefaultPasswordEncoder().username("reader").password("reader").roles("READER").build();
		var publisher = User.withDefaultPasswordEncoder()
			.username("publisher")
			.password("publisher")
			.roles("PUBLISHER")
			.build();
		var admin = User.withDefaultPasswordEncoder().username("admin").password("admin").roles("ADMIN").build();
		return new InMemoryUserDetailsManager(reader, publisher, admin);
	}

	private static boolean usersConfigured(ConditionContext context) {
		return Binder.get(context.getEnvironment())
			.bind("stubborn.broker.security.users[0].username", String.class)
			.isBound();
	}

	static class UsersConfigured implements Condition {

		@Override
		public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
			return usersConfigured(context);
		}

	}

	static class NoUsersConfigured implements Condition {

		@Override
		public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
			return !usersConfigured(context);
		}

	}

}
