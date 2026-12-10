---
feature: unknown-routes
status: implemented
tests:
  - ui/tests/unit/App.test.tsx
---

# Authenticated Users Never Land on a Blank Page

## Problem

`App.tsx` renders `<LoginPage />` for every URL while the user is logged out. Once logged in,
it renders `<Routes>` with only the known feature routes: no `login` route and no catch-all.
React Router then matches nothing and renders `null`, so `/login`, a stale bookmark or a typo
showed a fully white page with `No routes matched location "/login"` in the console (#189).

The same happened right after logging in from such a URL: the login form disappeared and
nothing replaced it. The backend forwards every extension-less path to `index.html`, so any
unknown URL reaches this code.

## Behavior

- An authenticated user who opens a path the UI doesn't know (including `/login`) is
  redirected to `/dashboard`, replacing the history entry.
- Known routes render as before.
- A logged-out user still sees the login form on every path.

## What Changes

| Component | Before | After |
|-----------|--------|-------|
| `ui/src/App.tsx` | no route for unknown paths | `<Route path="*">` redirects to `/dashboard` |

## Tests

`ui/tests/unit/App.test.tsx`:

- Authenticated at `/login`, `/does-not-exist` and `/applications/unknown/deeper` → dashboard,
  URL is `/dashboard`.
- Authenticated at `/settings` → settings page, URL unchanged.
- Logged out at `/does-not-exist` → login form.
