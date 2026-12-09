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

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import sh.stubborn.oss.TestcontainersConfiguration;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole broker with users from {@code stubborn.broker.security.users}: they log in
 * with their own roles, and the development users are gone.
 */
@SpringBootTest(properties = { "stubborn.broker.security.users[0].username=ci-publisher",
		"stubborn.broker.security.users[0].password={noop}ci-secret",
		"stubborn.broker.security.users[0].roles[0]=PUBLISHER", "stubborn.broker.security.users[1].username=monitoring",
		"stubborn.broker.security.users[1].password={noop}watch", "stubborn.broker.security.users[1].roles[0]=READER" })
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ConfiguredUsersE2ETest {

	@Autowired
	MockMvc mockMvc;

	@Test
	void should_let_a_configured_publisher_read_and_publish_but_not_administer() throws Exception {
		this.mockMvc.perform(get("/api/v1/applications").with(httpBasic("ci-publisher", "ci-secret")))
			.andExpect(status().isOk());
		this.mockMvc
			.perform(post("/api/v1/verifications").with(httpBasic("ci-publisher", "ci-secret"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
			.andExpect(status().isBadRequest());
		this.mockMvc
			.perform(post("/api/v1/applications").with(httpBasic("ci-publisher", "ci-secret"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
			.andExpect(status().isForbidden());
	}

	@Test
	void should_let_a_configured_reader_only_read() throws Exception {
		this.mockMvc.perform(get("/api/v1/applications").with(httpBasic("monitoring", "watch")))
			.andExpect(status().isOk());
		this.mockMvc
			.perform(post("/api/v1/verifications").with(httpBasic("monitoring", "watch"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
			.andExpect(status().isForbidden());
	}

	@Test
	void should_reject_the_development_users() throws Exception {
		this.mockMvc.perform(get("/api/v1/applications").with(httpBasic("admin", "admin")))
			.andExpect(status().isUnauthorized());
		this.mockMvc.perform(get("/api/v1/applications").with(httpBasic("reader", "reader")))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void should_reject_a_wrong_password() throws Exception {
		this.mockMvc.perform(get("/api/v1/applications").with(httpBasic("ci-publisher", "wrong")))
			.andExpect(status().isUnauthorized());
	}

}
