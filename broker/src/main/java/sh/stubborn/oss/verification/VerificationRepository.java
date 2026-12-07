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
package sh.stubborn.oss.verification;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface VerificationRepository extends JpaRepository<Verification, UUID> {

	List<Verification> findByProviderIdAndProviderVersion(UUID providerId, String providerVersion);

	Page<Verification> findByProviderIdAndProviderVersion(UUID providerId, String providerVersion, Pageable pageable);

	boolean existsByProviderIdAndProviderVersionAndConsumerIdAndConsumerVersion(UUID providerId, String providerVersion,
			UUID consumerId, String consumerVersion);

	boolean existsByProviderIdAndProviderVersionAndConsumerIdAndConsumerVersionAndStatus(UUID providerId,
			String providerVersion, UUID consumerId, String consumerVersion, VerificationStatus status);

	List<Verification> findByProviderId(UUID providerId);

	long deleteByProviderIdAndProviderVersion(UUID providerId, String providerVersion);

	List<Verification> findByConsumerId(UUID consumerId);

	@Query("SELECT DISTINCT v.consumerId FROM Verification v WHERE v.providerId = :providerId")
	List<UUID> findDistinctConsumerIdsByProviderId(@Param("providerId") UUID providerId);

	@Query("SELECT DISTINCT v.providerId FROM Verification v WHERE v.consumerId = :consumerId")
	List<UUID> findDistinctProviderIdsByConsumerId(@Param("consumerId") UUID consumerId);

	@Query("SELECT v FROM Verification v WHERE" + " LOWER(v.providerVersion) LIKE LOWER(CONCAT('%', :search, '%'))"
			+ " OR LOWER(v.consumerVersion) LIKE LOWER(CONCAT('%', :search, '%'))"
			+ " OR LOWER(CAST(v.status AS string)) LIKE LOWER(CONCAT('%', :search, '%'))"
			+ " OR LOWER(v.branch) LIKE LOWER(CONCAT('%', :search, '%'))"
			+ " OR v.providerId IN (SELECT a.id FROM Application a WHERE LOWER(a.name) LIKE LOWER(CONCAT('%', :search, '%')))"
			+ " OR v.consumerId IN (SELECT a.id FROM Application a WHERE LOWER(a.name) LIKE LOWER(CONCAT('%', :search, '%')))")
	Page<Verification> searchByProviderOrConsumer(@Param("search") String search, Pageable pageable);

}
