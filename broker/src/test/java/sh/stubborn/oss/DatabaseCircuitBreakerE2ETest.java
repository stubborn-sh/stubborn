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
package sh.stubborn.oss;

import java.util.Map;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.client.RestClient;
import sh.stubborn.oss.application.ApplicationNotFoundException;
import sh.stubborn.oss.contract.ContractAlreadyExistsException;
import sh.stubborn.oss.verification.VerificationAlreadyExistsException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code database} circuit breaker must only count database failures. Business
 * outcomes such as "already exists" or "not found" must neither open it nor turn into
 * {@code 503}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class DatabaseCircuitBreakerE2ETest {

	private static final int MORE_THAN_MINIMUM_CALLS = 12;

	@LocalServerPort
	int port;

	@Autowired
	CircuitBreakerRegistry circuitBreakerRegistry;

	RestClient restClient;

	@BeforeEach
	void setUp() {
		this.restClient = RestClient.builder()
			.baseUrl("http://localhost:" + this.port)
			.defaultHeaders(headers -> headers.setBasicAuth("admin", "admin"))
			.defaultStatusHandler(HttpStatusCode::isError, (req, res) -> {
			})
			.build();
		databaseBreaker().reset();
	}

	@Test
	void should_keep_returning_409_for_repeated_duplicate_contracts() {
		// given
		registerApplication("cb-dup-contract-app");
		assertThat(publishContract("cb-dup-contract-app", "existing")).isEqualTo(HttpStatus.CREATED);

		// when / then
		for (int i = 0; i < MORE_THAN_MINIMUM_CALLS; i++) {
			assertThat(publishContract("cb-dup-contract-app", "existing")).as("duplicate publish #%d", i + 1)
				.isEqualTo(HttpStatus.CONFLICT);
		}
		assertThat(publishContract("cb-dup-contract-app", "brand-new")).isEqualTo(HttpStatus.CREATED);
		assertThat(databaseBreaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
	}

	@Test
	void should_keep_returning_409_for_repeated_duplicate_verifications() {
		// given
		registerApplication("cb-dup-provider");
		registerApplication("cb-dup-consumer");
		assertThat(recordVerification()).isEqualTo(HttpStatus.CREATED);

		// when / then
		for (int i = 0; i < MORE_THAN_MINIMUM_CALLS; i++) {
			assertThat(recordVerification()).as("duplicate verification #%d", i + 1).isEqualTo(HttpStatus.CONFLICT);
		}
		assertThat(databaseBreaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
	}

	@Test
	void should_keep_returning_404_for_repeated_unknown_applications() {
		for (int i = 0; i < MORE_THAN_MINIMUM_CALLS; i++) {
			assertThat(publishContract("cb-unknown-app", "any")).as("unknown application #%d", i + 1)
				.isEqualTo(HttpStatus.NOT_FOUND);
		}
		assertThat(databaseBreaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
	}

	@Test
	void should_record_only_database_failures() {
		CircuitBreakerConfig config = databaseBreaker().getCircuitBreakerConfig();

		assertThat(config.getRecordExceptionPredicate().test(new DataAccessResourceFailureException("down"))).isTrue();
		assertThat(config.getRecordExceptionPredicate().test(new QueryTimeoutException("slow"))).isTrue();
		assertThat(config.getRecordExceptionPredicate().test(new CannotCreateTransactionException("no connection")))
			.isTrue();

		assertThat(config.getRecordExceptionPredicate()
			.test(new ContractAlreadyExistsException("app", "1.0.0", "contract"))).isFalse();
		assertThat(config.getRecordExceptionPredicate()
			.test(new VerificationAlreadyExistsException("provider", "1.0.0", "consumer", "1.0.0"))).isFalse();
		assertThat(config.getRecordExceptionPredicate().test(new ApplicationNotFoundException("app"))).isFalse();
		assertThat(config.getRecordExceptionPredicate().test(new IllegalArgumentException("bad version"))).isFalse();
	}

	private CircuitBreaker databaseBreaker() {
		return this.circuitBreakerRegistry.circuitBreaker("database");
	}

	private void registerApplication(String name) {
		this.restClient.post()
			.uri("/api/v1/applications")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("name", name, "description", "Circuit breaker test app", "owner", "team"))
			.retrieve()
			.toBodilessEntity();
	}

	private HttpStatusCode publishContract(String appName, String contractName) {
		return this.restClient.post()
			.uri("/api/v1/applications/" + appName + "/versions/1.0.0/contracts")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("contractName", contractName, "content", "request:\n  method: GET", "contentType",
					"application/x-spring-cloud-contract+yaml"))
			.retrieve()
			.toBodilessEntity()
			.getStatusCode();
	}

	private HttpStatusCode recordVerification() {
		return this.restClient.post()
			.uri("/api/v1/verifications")
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("providerName", "cb-dup-provider", "providerVersion", "1.0.0", "consumerName",
					"cb-dup-consumer", "consumerVersion", "1.0.0", "status", "SUCCESS"))
			.retrieve()
			.toBodilessEntity()
			.getStatusCode();
	}

}
