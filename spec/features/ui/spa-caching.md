---
feature: spa-caching
status: implemented
tests:
  - sh.stubborn.oss.security.SpaCachingE2ETest
---

# UI Loads After a Broker Upgrade Without Clearing the Browser Cache

## Problem

After upgrading the broker image, the UI rendered a blank page on every route until the user
cleared the browser cache (#188):

1. `index.html` (served for `/` and every SPA route) had no `Cache-Control`, so browsers
   cached it heuristically and kept the previous release's copy.
2. Release jars stamp every entry with `Last-Modified: Tue, 01 Jan 1980 00:00:01 GMT`. A
   revalidation with `If-Modified-Since` therefore got `304 Not Modified` even though the
   content had changed, so a reload didn't help either.
3. The stale `index.html` referenced content-hashed bundles (`/assets/index-<hash>.js`) that
   no longer exist. Those requests ended in the catch-all exception handler as
   `500 INTERNAL_ERROR` instead of `404`.

The hashed bundles meanwhile got Spring Security's default
`no-cache, no-store, max-age=0, must-revalidate`, so they were re-downloaded on every visit.

## Behavior

- `index.html`, whether requested directly or forwarded from `/` or an SPA route, is served
  with `Cache-Control: no-cache` and without `Last-Modified`, so the browser always fetches
  the current one.
- Files under `/assets/**` are served with
  `Cache-Control: max-age=31536000, public, immutable`. Their names change whenever their
  content does.
- A request for a static resource that doesn't exist (for example a bundle from an older
  release, or an unknown path under `/api`) returns `404` with code `NOT_FOUND`.

## What Changes

| Component | Before | After |
|-----------|--------|-------|
| `SpaForwardingConfig` | view controllers only | adds resource handlers for `/index.html` (no-cache, no `Last-Modified`) and `/assets/**` (one year, immutable) |
| `GlobalExceptionHandler` | `NoResourceFoundException` → `500 INTERNAL_ERROR` | `NoResourceFoundException` → `404 NOT_FOUND` |

## Tests

`SpaCachingE2ETest` (against the built UI):

- `/`, `/dashboard`, `/applications/some-app` and `/index.html` return the shell with
  `no-cache` and no `Last-Modified`.
- `/dashboard` with an `If-Modified-Since` later than any build returns `200`, not `304`.
- The bundle referenced by `index.html` is served with `max-age=31536000`, `public` and
  `immutable`.
- A bundle name from an older release and an unknown `/api` path return `404`.
