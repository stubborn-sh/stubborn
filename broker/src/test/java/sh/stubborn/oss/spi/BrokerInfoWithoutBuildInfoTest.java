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
package sh.stubborn.oss.spi;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import sh.stubborn.oss.audit.AuditService;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Without {@code META-INF/build-info.properties} (for example when started from an IDE)
 * the version is unknown and reported as {@code null}, never as a made-up value.
 */
@WebMvcTest(BrokerInfoController.class)
@AutoConfigureTracing
@WithMockUser(roles = "ADMIN")
class BrokerInfoWithoutBuildInfoTest {

	@Autowired
	MockMvc mockMvc;

	@MockitoBean
	BrokerLicenseChecker licenseChecker;

	@SuppressWarnings("unused")
	@MockitoBean
	AuditService auditService;

	@Test
	void infoReturnsNullVersionWithoutBuildInfo() throws Exception {
		given(this.licenseChecker.isProEnabled()).willReturn(false);
		given(this.licenseChecker.edition()).willReturn("community");

		this.mockMvc.perform(get("/api/v1/broker/info"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.version").value(nullValue()));
	}

}
