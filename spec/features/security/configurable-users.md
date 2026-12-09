---
feature: configurable-users
status: implemented
tests:
  - sh.stubborn.oss.security.UserConfigTest
  - sh.stubborn.oss.security.ConfiguredUsersE2ETest
  - sh.stubborn.oss.security.SecurityRbacTest
  - sh.stubborn.oss.security.SecurityMatrixE2ETest
---

# Broker Users From Configuration

## Problem

`docs/features/security.md` documented `stubborn.broker.security.users` for configuring the broker's users,
but nothing bound it (#196). The broker always used the hard-coded development users `reader`, `publisher`
and `admin` (passwords equal to the names) outside the `production` profile, and Spring Boot's single
`spring.security.user` in it. There was no way to give the broker several users with their own passwords,
such as one publisher per CI pipeline and a reader for monitoring.

## Behavior

- `stubborn.broker.security.users` is a list of users, each with `username`, `password` and `roles`.
  Relaxed binding applies, so `STUBBORN_BROKER_SECURITY_USERS_0_USERNAME` and the like work too.
- When at least one user is configured, the broker accepts exactly those users, in every profile. The
  development users are not created.
- Passwords need a Spring Security encoding prefix (`{bcrypt}`, `{argon2}`, `{pbkdf2}`, `{scrypt}`,
  `{noop}`). Roles are `READER`, `PUBLISHER` and `ADMIN`, case-insensitive.
- The broker fails to start, naming the user and the problem but never the password, when a user has no
  username, a password without a known prefix, no role, an unknown role, or a username that appears twice.
- With no users configured, nothing changes: the development users outside `production`, and none of the
  broker's own in `production`, so Spring Boot's `spring.security.user` applies.

## What Changes

| Component | Before | After |
|-----------|--------|-------|
| `BrokerSecurityProperties` | — | new `@ConfigurationProperties("stubborn.broker.security")` record with validation |
| `UserConfig` | development users, `@Profile("!production")` | configured users in every profile; development users only outside `production` when none are configured |
| `docs/features/security.md` | documented `users` and `enabled`, neither bound | documents `users` as implemented; drops `enabled`, which never existed |

## Tests

- `UserConfigTest` (`ApplicationContextRunner`): configured users replace the development users; they work in
  `production`; bcrypt and several roles; binding from environment variables; development users without
  configuration; no users of ours in `production` without configuration; startup fails for an unknown role,
  a missing or unknown password prefix, no roles, and a duplicate username.
- `ConfiguredUsersE2ETest`: the full broker with a configured publisher and reader. Each gets its role's
  access, the development users get `401`, and a wrong password gets `401`.
- `SecurityRbacTest` and `SecurityMatrixE2ETest` keep passing with the development users.
