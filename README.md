# core


## Using it

GitHub Packages asks for a login even to download. Create a token with the `read:packages` scope and
put it in `~/.m2/settings.xml`:

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>YOUR_GITHUB_USER</username>
      <password>YOUR_TOKEN</password>
    </server>
  </servers>
</settings>
```

To publish a version, set it in the poms, commit, and push a tag with the same number (`v2.0.0`). To
work without the repository, run `mvn install` here.

## 2.1.0

Built on Spring Boot 3.5.16.

### Login, sessions and WebSocket

No changes yet.

### Data, errors and search

No changes yet.

## 2.0.0

- **Packages** moved from `dev.barrikeit.*` to `dev.barrikeit.core.*`, so that library and
  application classes can no longer share a name. Maven coordinates are the same: only imports
  change.
- **`AuthController`** now works as the default. An application with a `BasicUserDetailsService` and
  no bean named `authController` starts serving `/api/v1/auth/**`.
- **Searches** in `FilterBaseController` no longer always answer 500. An application interface for the
  same endpoint must extend `FilterBaseApi`.
- **WebSocket applications** no longer accept HTTP Basic. HTTP paths outside `publicEndpoints()`
  always answer 401.
- **Rate limit:** forgets addresses that stopped calling, and warns once in the log if it ignores an
  `X-Forwarded-For` that may come from your proxy.
- Tokens are verified once per request instead of four times.

## 1.0.1

Security and error-handling fixes. What an application may notice when it upgrades:

- **Rate limit:** `X-Forwarded-For` is ignored unless the connection comes from one of
  `security.rate-limit.trusted-proxies` (addresses or CIDR ranges). Behind a reverse proxy, set it:
  otherwise all clients share the proxy's allowance. Applications that build `RateLimitingFilter`
  themselves must pass the list to its constructor.
- **Tokens:** REFRESH tokens no longer work as access tokens, over HTTP or STOMP.
- **Refresh and logout** accept an expired access token. Refresh is refused for disabled or banned
  users, and `UserSessionService.revokeTokenPair` returns `false` instead of throwing when there is
  nothing to revoke.
- **Session limit:** counts unexpired REFRESH tokens. Expired sessions are deleted at login, and
  every hour in applications with `@EnableScheduling`.
- **Validation errors** no longer include `rejected`, and login no longer checks the password format.
- **Client errors** (405, 415, malformed ids or bodies...) keep their 4xx status.
- An advice with `HIGHEST_PRECEDENCE` that extends `ExceptionController` inherits its catch-all, so
  it must handle `AuthenticationException` and `AccessDeniedException` itself or not extend it.
