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

- **Reads** of the base services (`find`, `findAll`, `findByCode`, `search`...) run in a read-only
  transaction that includes the mapper, so a DTO can contain lazy relations with `open-in-view: false`.
  A method that overrides one of them and writes needs its own `@Transactional`: otherwise it
  inherits the read-only one and its changes may be lost. These services now get a Spring proxy even
  if they only read, so their classes cannot be `final`.
- **Conflicts:** breaking a unique or foreign key answers 409 instead of 500, without details of the
  database. An application can change the texts: `exception.data.duplicate`, `exception.data.related`.
- **Error messages** that start with `exception.` are translated to the language of the request, with
  the application's `MessageSource` first and the English and Spanish texts of core after it. Other
  languages get English. A 401 or 403 keeps its title and explains itself in `detail`. A key without
  a text is logged, and the client gets the name of the status.
- **Entity equality:** entities are equal if they have the same type and id; without an id, only to
  themselves. `hashCode` no longer changes when an entity is saved, and code entities no longer
  compare their code. Entities that override `equals` and `hashCode` keep their own rules: remove the
  overrides to get these.
- **`@Sanitize`** now trims the text when it is read from JSON, before validation. There is nothing to
  register.
- **`unpaged:true`** returns at most 1000 rows, or `core.search.unpaged-limit`. `totalElements` is
  the real total, and `size` is the limit.
- **Exact searches:** `name=Ana` finds only "Ana"; `name:ana` also finds "Mariana". `=` is case
  sensitive and also works on numbers, booleans, enums, UUIDs, `LocalDate` and `OffsetDateTime`. In
  a URL, write it as `%3D`.
- **Text searches** work on H2 and MySQL, ignoring case. Only PostgreSQL uses `unaccent`, to ignore
  accents as well, and it needs the extension, in a schema of the user's `search_path`:

  ```sql
  CREATE EXTENSION IF NOT EXISTS unaccent;
  ```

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
