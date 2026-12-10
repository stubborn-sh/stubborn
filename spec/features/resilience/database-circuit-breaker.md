---
feature: database-circuit-breaker
status: implemented
tests:
  - sh.stubborn.oss.DatabaseCircuitBreakerE2ETest
---

# Database Circuit Breaker Counts Only Database Failures

## Problem

`ContractService` and `VerificationService` guard their writes and lookups with
`@CircuitBreaker(name = "database")`. The `database` instance had no `record-exceptions`,
so Resilience4j counted every exception as a failure, including business outcomes such as
`ContractAlreadyExistsException`, `VerificationAlreadyExistsException`,
`ApplicationNotFoundException` and version validation errors.

With `minimum-number-of-calls: 5` and `failure-rate-threshold: 50`, a handful of duplicate
publishes opened the breaker. For the next 30 seconds every guarded call from every client
returned `503 SERVICE_UNAVAILABLE`, including brand-new contracts. Re-running a publish for an
already-published version (a CI retry) therefore failed instead of skipping the existing
contracts (#187).

## Behavior

- The `database` breaker records only infrastructure failures:
  - `org.springframework.dao.DataAccessResourceFailureException` (database unreachable, no
    connection)
  - `org.springframework.dao.TransientDataAccessException` (query timeouts, lock and
    concurrency failures)
  - `org.springframework.dao.RecoverableDataAccessException`
  - `org.springframework.transaction.CannotCreateTransactionException` (connection lost when
    a transaction starts)
- Any other exception passes through unchanged. The breaker counts that call as successful,
  because the database answered.
- A duplicate contract or verification always returns `409`, and an unknown application always
  returns `404`, however often it is repeated.
- Duplicates from one client don't affect any other client's writes.

## What Changes

| Component | Before | After |
|-----------|--------|-------|
| `resilience4j.circuitbreaker.instances.database` | `base-config: default` only | adds `record-exceptions` for the database failures above |

## Tests

`DatabaseCircuitBreakerE2ETest` (PostgreSQL via Testcontainers):

- Publishing the same contract more times than `minimum-number-of-calls` returns `409` every
  time, a new contract still returns `201`, and the breaker stays `CLOSED`.
- The same for duplicate verifications.
- Publishing to an unknown application repeatedly returns `404` every time.
- The breaker's record predicate accepts the database exceptions above and rejects the
  business exceptions.
