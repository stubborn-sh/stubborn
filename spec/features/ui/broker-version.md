---
feature: broker-version
status: implemented
tests:
  - sh.stubborn.oss.spi.BrokerInfoControllerTest
  - sh.stubborn.oss.spi.BrokerInfoWithoutBuildInfoTest
  - sh.stubborn.oss.spi.BrokerVersionE2ETest
  - ui/tests/unit/shared/BrokerVersion.test.tsx
---

# UI Shows the Running Broker's Version

## Problem

The sidebar footer showed `v0.1.0-SNAPSHOT` and the Settings page showed `0.1.0-SNAPSHOT`
on every release, because both were string literals in the UI (#190). Users couldn't tell
which broker version they were on, and `GET /api/v1/broker/info` didn't report a version
either, so neither could scripts or operators.

## Behavior

- The broker build writes `META-INF/build-info.properties` (`spring-boot-maven-plugin`
  `build-info` goal), which Spring Boot exposes as `BuildProperties`.
- `GET /api/v1/broker/info` returns a `version` field with the broker's Maven version, for
  example `"0.5.0"`. It is `null` when the broker runs without build info, for example when
  started from an IDE.
- The sidebar footer shows `v<version>`, and Settings → General → Version shows `<version>`.
- With no version reported, the footer shows nothing and Settings shows `unknown`. The UI
  never shows a made-up version.

## What Changes

| Component | Before | After |
|-----------|--------|-------|
| `broker/pom.xml` | no build info | `build-info` execution of `spring-boot-maven-plugin` |
| `BrokerInfoResponse` | `edition`, `proEnabled`, `activeFeatures` | adds nullable `version` |
| `Layout.tsx`, `SettingsPage.tsx` | hard-coded `0.1.0-SNAPSHOT` | `useBrokerInfo().data.version` |

## Tests

- `BrokerInfoControllerTest`: with `BuildProperties` version `1.2.3`, `$.version` is `1.2.3`.
- `BrokerInfoWithoutBuildInfoTest`: without `BuildProperties`, `$.version` is `null`.
- `BrokerVersionE2ETest`: the full application reports a version such as `0.5.0-SNAPSHOT`.
- `BrokerVersion.test.tsx`: the footer shows `v1.2.3` and Settings shows `1.2.3` when the
  broker reports `1.2.3`; with `null`, Settings shows `unknown` and the footer shows no
  version.
