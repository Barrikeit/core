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

Every application:

- **Settings are checked at startup.** `security.jwt.issuer` and a `security.jwt.secret` of at least
  32 characters are required, and `security.max-concurrent-sessions` must be at least 1 if set. With
  `security.enabled=false` the JWT settings can be missing.
- **Session limit:** at the limit, a login ends the user's oldest session instead of answering 400
  `exception.auth.max-sessions`.
- **CORS:** origins, methods and headers can all be comma-separated lists. Without
  `security.cors.enabled=true` every cross-origin request gets 403; it used to allow every origin in
  REST applications. Behind a reverse proxy, forward the original scheme and host
  (`server.forward-headers-strategy`), or same-origin requests can look cross-origin.
- **Banning or disabling a user** must call `UserSessionService.revokeAll(userId)`. Until then, the
  user's access token and sockets keep working.
- Expired sessions, and all the sessions of a user, are deleted with a single statement.

Applications with a STOMP broker (`@EnableWebSocketMessageBroker`) are now secured without code. REST
applications need no WebSocket dependency. What to do:

1. Add the dependency `org.springframework.security:spring-security-messaging`. Without it the
   application does not start.
2. List the topics that clients may subscribe to. None are allowed by default:

   ```yaml
   security:
     websocket:
       topics: /topic/news, /topic/rooms/**  # Ant patterns
       session-check-interval: 30s           # the default; minimum 100ms
   ```

3. Remove `JwtChannelInterceptor` and `AppHeaderValidatorInterceptor` from
   `configureClientInboundChannel`. If they stay, they still run only once.
4. Keep `/app` as the application prefix, `/user` as the user prefix, and `/queue` in the broker.

What changes:

- **Login:** a `STOMP` frame is checked like `CONNECT`: it used to skip the login. Any other frame
  before a successful connect is refused.
- **The access token is no longer in the socket user's details**, because Spring writes them to the log:
  `getDetails()` on the `Principal` of a `@MessageMapping` method returns null. The name and the
  authorities are the same.
- **Handlers no longer receive an `Authorization` header** from client frames, for the same reason. It
  is also removed from the connect once the login has read it, so the application's interceptors and
  `SessionConnectEvent` listeners do not see it either.
- **Destinations:** clients can only SEND to `/app/**`, and SUBSCRIBE to `/user/queue/**` and the
  listed topics. Wildcards in a subscription are refused, and a destination that contains `-user` must
  be listed literally. `@SubscribeMapping` under `/app` cannot be reached.
- **`@PreAuthorize`** works on `@MessageMapping` methods. Role codes have no prefix, so use
  `hasAuthority('ADM')`. A refused call is only logged: to tell the client, handle
  `AccessDeniedException` with `@MessageExceptionHandler`.
- **Refused frames** get an ERROR frame with a code in its `message` header, and the socket closes with
  status 1002. An application can set its own handler with `StompEndpointRegistry.setErrorHandler`.

  | Code              | Meaning                                                               |
  |-------------------|-----------------------------------------------------------------------|
  | `TOKEN_EXPIRED`   | Connecting with an expired access token                               |
  | `SESSION_REVOKED` | Connecting with a token whose session has ended                       |
  | `AUTH_FAILED`     | No valid access token, wrong application header, or not connected yet |
  | `ACCESS_DENIED`   | Destination or frame not allowed                                      |
  | `SERVER_ERROR`    | Anything else. The details are only in the server's log               |

- **Sockets end with the login:** within a second of the access token's expiry, and within
  `session-check-interval` of the session being revoked. `@EnableScheduling` is not needed. Only that
  socket receives, if it is subscribed to `/user/queue/errors`, a message with the time in epoch
  milliseconds:

  ```json
  {"code": "TOKEN_EXPIRED", "message": "The access token has expired", "timestamp": 1767225600000}
  ```

  Half a second later it closes with status 4401 and the code, `TOKEN_EXPIRED` or `SESSION_REVOKED`,
  as the reason.
- **Refreshing ends the old session**, so its socket closes with `SESSION_REVOKED`: clients must
  reconnect with the new access token after each refresh.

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
