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

## Modules

Each module is a dependency `dev.barrikeit:<module>`. Import the pom `dev.barrikeit:core`, with `type` `pom` and
`scope` `import`, in `dependencyManagement`, to give them all the same version. A module brings along the ones in its
last column, and those bring theirs.

| Module | What it is for | When to add it | Brings along |
|--------|----------------|----------------|--------------|
| `exception` | The exceptions of core, such as `NotFoundException`, with a text or a key to translate | Comes with all the others | Nothing |
| `runtime` | Reads YAML and `.properties` files without Spring: `ConfigSource` | Programs without Spring | `exception` |
| `logger` | Sets up `java.util.logging` from `logger.yaml`, by itself or inside a server: `LoggerConfig` | To use this log and not Logback | `exception`, `runtime` |
| `database-api` | Entities, JDBC repositories and Hikari connection pools, without Spring | Programs without Spring | `exception`, `runtime`, `logger`, HikariCP |
| `database-h2` | `H2PoolConfig`, a pool for H2, in memory or in a file | Programs without Spring that use H2 | `database-api`, but not the driver |
| `database-mysql` | `MySqlPoolConfig`, a pool for MySQL | The same, with MySQL | `database-api`, but not the driver |
| `database-postgresql` | `PostgreSqlPoolConfig`, a pool for PostgreSQL | The same, with PostgreSQL | `database-api`, but not the driver |
| `database-spring-api` | Base JPA entities and Spring Data repositories | Entities of core without its services | `exception`, `logger`, `database-api`, but not Spring Data or Hibernate |
| `mapper` | `BaseDto`, and `BaseMapper` for MapStruct | DTOs without the services | `database-api`, but not MapStruct |
| `utils` | Dates, files, reflection, random values and `VerificationCode` | Only for these classes | `exception`, `logger`, `database-api`, `mapper` |
| `validation` | `@Password`, `@Alphanumeric`, `@SafeInput` and `@Sanitize` for the DTOs | DTOs that use them | `exception`, Jackson 3, but not a validator |
| `web` | Correlation ID, badly encoded parameters, JSON over HTTP, the language of each request, and `LoggedApplication`, a main class that uses `logger` | A web application without the base controllers | `exception`, `utils`, `logger`, Spring MVC |
| `filter-specification` | Searches such as `name:ana;age>18`, as JPA specifications, and `@SearchParams` | Searches without the base services | `exception`, `utils`, `mapper`, Spring Data JPA, Bean Validation |
| `service` | Base services: read, create, update, delete and search | Services without REST | `filter-specification`, `database-spring-api`, `mapper`, `exception`, `utils`, Spring Data JPA |
| `rest` | Base controllers, `Response`, the errors, method tracing and server status | A REST application without core's login | `service`, `web`, `exception`, `utils`, Spring MVC, Bean Validation, springdoc, AspectJ (`aspectjweaver`) |
| `security` | JWT login, sessions, permissions, CORS, rate limit and STOMP security | An application with login | `rest`, `validation`, `database-spring-api`, `exception`, `utils`, Spring Security, Spring MVC, Spring Data JPA, AspectJ, jjwt, Bucket4j |

What an application adds:

- **REST, such as `generic-boot`:** `security`, which already brings all it needs from core. `generic-boot` also names
  `rest`, `validation` and `logger`, because it uses their classes directly.
- **WebSocket, such as `generic-boot-ws`:** `security` too, with `validation` and `logger` named for the same reason.
  It also needs `spring-boot-starter-websocket` and `spring-security-messaging`, which `security` does not bring.
- **Both** add the driver of their database and MapStruct with its annotation processor. They don't need
  `database-h2`, `database-mysql` or `database-postgresql`: Spring Boot creates the pool.
- **To use `logger`**, also add `org.slf4j:slf4j-jdk14`, exclude `spring-boot-starter-logging` from the starters,
  also from those that come through core, and make the main class extend `LoggedApplication`, from `web`:

  ```java
  @SpringBootApplication
  public class Main extends LoggedApplication {
    public static void main(String[] args) {
      start(Main.class, args);
    }
  }
  ```

  It sets up the log with `java -jar` and in a separate Tomcat, puts the correlation id in the lines, and closes the
  file at the end. Leave `@Slf4j` and any static logger out of that class: Java would create the log before `main`, and
  the last lines of the application would be lost. A program without Spring calls `LoggerConfig.configure()` first.

Spring finds most of core's classes by the component scan. An application whose main class is in the package
`dev.barrikeit` needs nothing else. Any other must add `dev.barrikeit.core` to its `scanBasePackages`, and with
`security` also `dev.barrikeit.core.security.data.entity` to `@EntityScan` and
`dev.barrikeit.core.security.data.repository` to `@EnableJpaRepositories`, next to its own packages. The sessions are
in the table `user_sessions`, which the application creates.

## Settings

### Security

These go in the `application.yaml` of an application with the module `security`. The application does not start with
a key under `security` that is not in this table, or with a value outside the ranges that say "checked".

| Setting | Type | Default | Meaning |
|---------|------|---------|---------|
| `security.enabled` | boolean | None: security is on | `false` turns it off, as explained below |
| `security.max-concurrent-sessions` | integer | None: no limit | Sessions that a user can have open. At the limit, a login ends the oldest. At least 1, checked |
| `security.jwt.issuer` | text | **Required** | Who issues the tokens. Those of any other are refused. Not blank, checked |
| `security.jwt.secret` | text | **Required** | What the tokens are signed with. At least 32 characters, checked |
| `security.jwt.expiration` | integer, in seconds | **Required** | How long an access token lasts. At least 1, checked |
| `security.jwt.expiration-refresh` | integer, in seconds | **Required** | How long a refresh token lasts, and so the session. At least 1, checked |
| `security.cors.enabled` | boolean | None: the same as `false` | Without `true`, every cross-origin request is refused |
| `security.cors.allowed.origins` | text, separated by commas | None: no origin is allowed | Allowed origins. They can be patterns, such as `https://*.example.com`, except with `SecurityConfiguration` |
| `security.cors.allowed.methods` | text, separated by commas | `GET` and `HEAD` | Allowed methods |
| `security.cors.allowed.headers` | text, separated by commas | None | Headers that a request can send. Without `Authorization` and `Content-Type`, a browser on another origin cannot send a token or JSON |
| `security.cors.path.pattern` | text | `/**` | Paths with these CORS rules |
| `security.app-validator-filter.app-header-name-validation-filter` | boolean | None: the same as `false` | `true` demands a header with the name of the application |
| `security.app-validator-filter.app-header-name` | text | None | Name of that header |
| `security.app-validator-filter.app-self-name` | text | None | Value that it must have |
| `security.app-validator-filter.app-security-name` | text | None | Accepted, but core does not use it |
| `security.rate-limit.enabled` | boolean | `true` | Limits the requests of each address to the login, registration and refresh |
| `security.rate-limit.capacity` | integer | `5` | Requests that an address can make at once. At least 1, checked |
| `security.rate-limit.refill-tokens` | integer | `5` | Requests that it gets back in each period. At least 1, checked |
| `security.rate-limit.refill-period-minutes` | integer, in minutes | `1` | Length of the period. At least 1, checked |
| `security.rate-limit.trusted-proxies` | list | Empty: `X-Forwarded-For` is ignored | Addresses or CIDR ranges of the reverse proxies. Behind one, set it, or all its users share one allowance |
| `security.websocket.topics` | list | Empty: only `/user/queue/**` | Other destinations that clients can subscribe to. Ant patterns work |
| `security.websocket.session-check-interval` | duration | `30s` | How often the open sockets are checked for ended sessions. A plain number is in seconds. At least 100 ms, checked |

- **The four `jwt` settings** are also required in a WebSocket application. A wrong secret is not printed in the error.
- **The header with the name of the application:** if it is demanded, set its name and its value. The startup does not
  check them, and without them requests are refused. Over STOMP the check works by itself. Over HTTP, the application
  has to add `AppHeaderValidatorFilter` to its security configuration.
- **The rate limit** belongs to `SecurityConfiguration`. An application with a security configuration of its own has to
  add `RateLimitingFilter`, as `generic-boot` does, and `WebSocketSecurityConfiguration` has no rate limit. Its
  numbers are not checked while it is off.

With `security.enabled=false`, every request is accepted without a login, there is no CSRF protection, STOMP messages
are not checked and the log has a warning. The `jwt` settings can be missing, but without them no token can be issued or
read. The other checks, also the one of unknown keys, stay. An application's own security configuration has to be off
too: put `@ConditionalOnProperty(name = "security.enabled", havingValue = "true", matchIfMissing = true)` on it, also
if it extends one of core's. Use it only for development, for tests, or behind something else that checks the requests.

### Searches and time zone

| Setting | Type | Default | Meaning |
|---------|------|---------|---------|
| `core.search.unpaged-limit` | integer | `1000` | Rows that a search with `unpaged:true` returns at most. At least 1, checked when a search service is created |
| `user.timezone` | time zone, such as `Europe/Madrid` | The zone of the server | The zone of `TimeUtil` |

`user.timezone` is a Java system property, set with `-Duser.timezone=...` and not in `application.yaml`. If nobody
sets it, Java fills it in with the zone of the server. It is read once, when `TimeUtil` is first used: in a program
without Spring that has not used any date before, it is still empty then, and the zone is `UTC`. `TimeUtil.setZone`
changes it from the code.

### Log

`LoggerConfig` reads these from `logger.yml`, `logger.yaml` or `logger.properties`, the first that exists.
It looks in the classpath, and then in the working directory and its `src/main/resources`. The file is not Spring's: it
has no profiles or `${...}`, and `application.yaml` does not change it. All are optional.

| Setting | Type | Default | Meaning |
|---------|------|---------|---------|
| `logging.level` | level | `INFO` | For the packages without a level of their own |
| `logging.levels.<package>` | level | None: `logging.level` | For a package and those inside it |
| `logging.console` | boolean | `true` | Writes in the console, with colors |
| `logging.file.enabled` | boolean | `false` | Writes in files too |
| `logging.file.path` | text | `logs` | Folder, created if missing. A relative one starts at the working directory |
| `logging.file.name` | text | `application` | Start of the name: `application-0.log` is the current file |
| `logging.file.max-size-mb` | integer | `200` | Size at which another file starts. 0 is no limit |
| `logging.file.max-files` | integer | `30` | Files that are kept. Less than 1 is 1 |
| `logging.format.date` | date pattern | `yyyy-MM-dd HH:mm:ss.SSS` | Date of each line. A wrong pattern is ignored |
| `logging.format.logger.width` | integer | `40` | Minimum width of the logger's name, from 1 |

The levels are `OFF`, `ERROR` (or `FATAL`), `WARN` (or `WARNING`), `INFO`, `DEBUG`, `TRACE` and `ALL`. Any other text is
`INFO`. If several libraries have the same file, their settings are joined and the first one in the classpath wins.

The levels hold until the application stops. With `LoggedApplication`, the lines written during a request have its
correlation id after the thread, and the others have nothing there:

```
2026-12-28 10:11:12.345 INFO  --- [main] dev.barrikeit.Main                       - outside a request
2026-12-28 10:11:13.456 DEBUG --- [http-nio-9891-exec-1] [550e8400-e29b-41d4-a716-446655440000] dev.barrikeit.rest.UserCrudController    - inside one
```

Work that a request hands to another thread keeps the id if it is wrapped in `CorrelationIdFilter.withCurrentId`.

In a separate Tomcat, each application has its own files, levels and format, and its lines are not in Tomcat's files.
Tomcat's own log does not change. A relative `logging.file.path` starts at the folder that Tomcat was started from, the
same one for all its applications: give each a different `logging.file.name`. In a server that has one log for all its
applications, which Tomcat's own start scripts avoid, `LoggerConfig` changes nothing and writes a warning.

### Files read with `runtime`

The `runtime` module has no settings of its own. `ConfigSource` reads the file that the program asks for, and its YAML
is a simple one: keys inside keys, with a value on the same line, and no lists.

`HikariPoolConfig.from(config)`, in `database-api`, takes a pool from one of those files. It is for programs without
Spring. `datasource` can be another prefix, given as the second argument.

| Setting | Type | Default | Meaning |
|---------|------|---------|---------|
| `datasource.url` | text | **Required** | JDBC address |
| `datasource.username` | text | **Required** | User |
| `datasource.password` | text | **Required** | Password |
| `datasource.driver-class-name` | text | None: core sets no driver | Class of the driver |
| `datasource.hikari.pool-name` | text | `HikariPool` | Name of the pool |
| `datasource.hikari.auto-commit` | boolean | `false` | Commits after each statement |
| `datasource.hikari.minimum-idle` | integer | `2` | Free connections that are kept |
| `datasource.hikari.maximum-pool-size` | integer | `10` | Connections at most |
| `datasource.hikari.connection-timeout` | integer, in ms | `30000` | Wait for a connection |
| `datasource.hikari.idle-timeout` | integer, in ms | `600000` | Time that a free connection is kept |
| `datasource.hikari.max-lifetime` | integer, in ms | `1800000` | Life of a connection |

## 3.1.0

Nothing was removed. To use the new log, make the main class extend `LoggedApplication`, as explained in "Modules". An
application that still calls `LoggerConfig.configure()` in `main` works as before, without the id in the lines.

- **A separate Tomcat uses the log of `logger`** if the main class extends `LoggedApplication`. Until now it only did
  when the application was started from its main class.
- **The correlation id is in every line of a request**, and not only in the one that says which it is. That includes
  the errors of the filters and what Tomcat logs of a request that failed. If something reads these files, note that
  the id is between the thread and the logger.
- **`X-Correlation-ID` from a client** is only accepted with letters, digits, `-` and `_`, 64 at most. Any other gets a
  new id. It is written in the log, and could forge lines.
- **STOMP:** each frame from a client, except the heartbeats, has an id of its own in the lines it causes. The client
  does not receive it.
- **The levels of the packages last.** After a garbage collection, those of packages that nothing was using went back to
  `logging.level`, and the log filled with lines of Hibernate or Hikari.
- **The last lines before stopping** are written, and so is the reason of an application that cannot start.
- **`logging.file.max-size-mb`** can be more than 2047.
- **Rate limit:** `capacity`, `refill-tokens` or `refill-period-minutes` under 1 stop the application at the start, with
  the name of the setting. Until now it started, and every login was refused.

## 3.0.0

For Spring Boot 4.2. Every application that uses core has to move with it: 3.0.0 does not work on Spring
Boot 3, nor 2.3.0 on Spring Boot 4. To update an application:

1. In the `pom.xml`, use Spring Boot 4.2.1 and springdoc 3.3.1, and delete any fixed version of Tomcat or
   Jackson.
2. Rename the starters: `spring-boot-starter-web` is now `spring-boot-starter-webmvc`, and
   `spring-boot-starter-aop` is `spring-boot-starter-aspectj`. In a WAR for a separate Tomcat, the provided
   `spring-boot-starter-tomcat` is `spring-boot-starter-tomcat-runtime`.
3. **If it uses Flyway, add `spring-boot-starter-flyway`.** With only the Flyway libraries, the application
   starts without a warning and no migration runs.
4. If it does not use logback, exclude `spring-boot-starter-logging` from each starter again, also from the
   renamed and the new ones. `mvn dependency:tree` shows whether logback came back. As in 2.3.0, the starters
   that an application only gets through core also bring logback: exclude it from core's modules too.
5. For the JSON over HTTP, replace `new MappingJackson2HttpMessageConverter()` with the new
   `dev.barrikeit.core.web.JsonHttpMessageConverter`. It keeps the answers as they were: dates as numbers,
   the properties in the same order, and `null` accepted for a `boolean`. "What is different" below has the
   exceptions.
6. For the messages over STOMP, which use Spring Boot's own JSON, set `spring.jackson.use-jackson2-defaults`
   and `spring.jackson.mapper.detect-parameter-names` to `true`, and `spring.jackson.visibility.creator` to `any`.
7. Move its own serializers, deserializers and `ObjectMapper` to Jackson 3: the packages `com.fasterxml.jackson`
   are now `tools.jackson`, except the annotations. `@Sanitize` only works with Jackson 3: a Jackson 2
   `ObjectMapper` ignores it and trims nothing.
8. Rename `server.servlet.encoding` to `spring.servlet.encoding`, and `enabled` of an actuator endpoint to
   `access`. An application with a class for all of `server`, which refuses unknown settings, does not start
   while the old `encoding` is there.
9. A separate Tomcat has to be Tomcat 11.
10. If an entity has a JSON column (`@JdbcTypeCode(SqlTypes.JSON)`) with dates of `java.time` inside, add
    `com.fasterxml.jackson.datatype:jackson-datatype-jsr310`. Without it, saving fails. With it, the stored text
    is the same as before.

What is different, and cannot or should not be avoided:

- **Parameters that Tomcat refuses** are a 400 with the usual error, on any address. They are the ones that are
  not well encoded, such as `?search=%`, `?x=%FF` or `?&&=&`, more than 1000 parameters, and a form over
  `server.tomcat.max-http-form-post-size`. Before, the request went on: Tomcat ignored the wrong ones and those
  after the first 1000, and the large form arrived empty. Tomcat 11 throws an exception to whoever reads the
  first parameter, and `BadParametersFilter` turns it into the 400. It is found by the component scan, like
  `CorrelationIdFilter`. Without a login, a protected address still answers 401.
- **JSON over HTTP**: a `java.time.Month` is a number and not its name, and a getter that starts with two
  capitals, such as `getURL()`, gives `URL` and not `url`. Set those names with `@JsonProperty`.
- **Errors of a controller** have the `Content-Type` `application/problem+json`, without `;charset=UTF-8`. The text
  is still UTF-8.
- **STOMP**: an emoji is sent as it is and not as `\ud83d\ude00`, which is the same text for a JSON reader. A
  message with a repeated field is accepted, and the last value counts. Before, it was refused.
- **Entities that declare `id` again with both `@Id` and `@GeneratedValue`**, on top of the one in `GenericEntity`, do
  not let the application start. With only one of the two, it starts. In 2.3.0 some of them started and could be read.
  Saving them failed, unless Bean Validation was off. Remove the entity's own `id`, or do not extend `GenericEntity`.
  The rule is Hibernate 7's own: it refuses such an entity without core too.
- **Log at the start**: Hibernate warns twice, and not once, of each sequence whose increment is not the one of the
  entity (HHH090205, before HHH000116), and springdoc warns that its addresses are open.
- **MariaDB**: Hibernate writes some searches in JSON columns with other SQL. They have not been tried on a real
  MariaDB or MySQL. On PostgreSQL and H2, searches with a text find the same rows. On H2, `>` and `<` on a JSON
  column with a value that is not text are now an error. Only code can ask for that, because a search in the
  address always has text.
- **From Spring Boot, Tomcat and springdoc:**
  - `TRACE` is a 401 with the usual error. It was a 400 without a body.
  - `HEAD` sends `Content-Length`, `OPTIONS` sends an empty `Accept-Query`, and successful JSON answers have
    `Content-Length` and are not chunked.
  - `/actuator/health` with details: `groups` comes after `components`, and `ssl` has a new `expiringChains`.
  - `/actuator/metrics`: `http.server.requests.active` is gone, so check the dashboards that use it. To get it back,
    set `management.metrics.observations.include-active-long-task-timer` to `true`.
    `jvm.classes.loaded.count` and `jvm.memory.used_after_last_gc` are new, and the `uri` tags of the Swagger
    addresses differ.
  - The OpenAPI document: errors are `application/problem+json`, there are new `required` lists and
    `format: email`, and some `type: object` are gone. It matters to whoever generates a client from it.
  - Swagger UI is newer, and its page is sent with `Cache-Control: no-store`.
  - A form that stops arriving half way: Tomcat 11 closes the connection without an answer. Tomcat 10 answered
    408.

What core keeps as it was, although Spring or Hibernate changed: the errors 413 and 422 have the same `type` and
`title`, `type` is still sent when it is `about:blank`, and saving a `GenericMappedEntity` also saves a new
`owner`.

## 2.3.0

Fixes in two areas. The first one can need changes in an application before it updates.

### Login, sessions and permissions

Before updating, check these, which can stop an application from compiling or starting, or change who is
let in:

- **Token lifetimes are required:** `security.jwt.expiration` and `security.jwt.expiration-refresh` must
  be at least 1 second, or the application does not start and says which one is wrong. A missing one used
  to be 0, so the tokens were born expired. WebSocket applications need both too, although they issue no
  tokens. With `security.enabled=false` they can still be missing.
- **`adminEndpoints()` now requires `ADM`**, the documented role code, and not `ADMIN`. An application
  whose administrators have another code must override the new `adminAuthority()`:

  ```java
  @Override
  protected String adminAuthority() {
    return "ADMIN";
  }
  ```

- **Fine-grained permissions work:** the authorities of `BasicUserDetails.getAuthorities()`, such as
  `ADM_SEC`, are loaded next to the roles, over HTTP and STOMP. Until now they were in the token but
  `hasAuthority('ADM_SEC')` always refused. Check that none of them has the name of a role, because it
  would now pass the rules of that role. `JwtUtil.authorities` and `extractAuthorities` return them too;
  `extractRoles` still returns only roles.
- **The rate limit is on by default:** without a `security.rate-limit` block, 5 requests a minute for each
  address to the login, registration and refresh. To turn it off, set `security.rate-limit.enabled` to
  `false`. Behind a reverse proxy, set `security.rate-limit.trusted-proxies`, or all of its users share
  one allowance.
- **`AuthService.openSession(BasicUserDetails)` is new and protected.** A subclass that has a private
  method with that name and parameter no longer compiles: delete it and use this one.

What else changes:

- **Rate limit with IPv6:** all the addresses of a /64 network share one allowance, because a single
  customer has at least that many. An IPv4 address has the same allowance when it arrives as
  `::ffff:1.2.3.4`. `trusted-proxies` still compares complete addresses. IPv4 clients that arrive through
  NAT64 (`64:ff9b::/96`) are all in the same /64, so they share one allowance.
- **A login or a refresh saves everything or nothing.** If the new session cannot be saved, the old one
  stays open. The password is checked outside the transaction. `loadDetailsByCode` is now called inside
  the one of the refresh.
- **Unit tests that mock `UserSessionService`:** `login` returns null unless the mock's new `inTransaction`
  runs the `Supplier` it is given, because the session is now opened inside it.
- **An unknown username takes as long as a wrong password.** An application that overrides
  `BasicUserDetailsService.authenticate` must call `checkUnknownUser(password)` when it does not find the
  user.

**Banning during a login:** a ban that arrives between loading the user and saving the session does not end
that session. Core does not know how the application stores its users, so closing that gap is up to it.
Whatever blocks a user must lock the account and call `UserSessionService.revokeAll` in the same
transaction. For the refresh, lock the account in `loadDetailsByCode`. For the login, override it:

```java
@Override
public JwtDto login(LoginDto dto) {
  // Slow, so before the transaction
  BasicUserDetails checked = users.authenticate(dto.getUsername(), dto.getPassword());
  return transactionTemplate.execute(
      status -> {
        BasicUserDetails locked = users.lock(checked.getId()); // reads it again, with a row lock
        if (!locked.isEnabled()
            || !locked.isAccountNonLocked()
            || !locked.getPassword().equals(checked.getPassword())) {
          throw new UnauthorizedException("exception.auth.bad-credentials");
        }
        return openSession(locked); // joins this transaction
      });
}
```

### Searches, create and update, and validation texts

An application only needs changes here if it relied on something described below.

**Create and update**, with `GenericCrudController`, `GenericCodeCrudController` and their services:

- **PUT validates its body** like POST: a body that breaks a constraint of its DTO is now a 400. This also
  applies to a method that overrides `update` or `updateByCode` without repeating `@Valid`.
- **`save(dto)` only creates**, so a POST never changes an existing row. An id that already exists is a 409
  (`exception.data.duplicate`). Any other id is a 400 when the database generates it, as `GenericEntity`
  declares, with the new key `exception.data.generated-id`. It was a 500.
- **An id that the client chooses** still works if the entity's mapping has no generator. Of two simultaneous
  creates with the same id, one gets a 409.
- **A code that already exists** is still a 409, because of the unique constraint of its column.
- **`save(entity)` has not changed.** An application that used `save(dto)` to change existing rows needs
  `update(id, dto)` or `save(entity)`.

**Text searches:** `%`, `_` and `\` are ordinary characters in `:` and `!`, also in relations. Before,
`name:_` found every row that had a name. The queries now have `escape '#'`.

**Dates and times:** `LocalDateTime`, `ZonedDateTime`, `Instant` and `LocalTime` can be searched. Any value
for them was a 400. These are the formats, without fractions of a second:

| Attribute | Formats |
|-----------|---------|
| `OffsetDateTime`, `ZonedDateTime`, `Instant` | `2026-01-31T10:00:00Z`, `2026-01-31T10:00:00+02:00`, `2026-01-31` |
| `LocalDateTime` | `2026-01-31T10:00:00`, `2026-01-31T10:00`, `2026-01-31` |
| `LocalDate` | `2026-01-31`, or a date and time with its offset, whose time is ignored |
| `LocalTime` | `10:00:00`, `10:00` |

- `:` and `=` find the same moment, `!` the others, and `>` and `<` include the moment itself.
- A date without a time is the start of that day. For the types in the first row, it is that of the time zone
  of `TimeUtil`: the one of the server, unless the application calls `TimeUtil.setZone`.
- With an offset, the types in the first row compare the instant. `LocalDateTime` ignores the offset and uses
  the date and time as they are written.
- In a URL, write `+` as `%2B`.
- A day from 29 to 31 that its month does not have is read as the last day of that month, not refused:
  `2026-02-30` is 28 February. `24:00` is `00:00` in a `LocalTime`, and `00:00` of the next day in a date and
  time.
- Any other text, or a date that the database cannot hold, is a 400. A blank one finds nothing.
- Attributes with an `AttributeConverter` are compared as before.

**Inherited searches:** a service that extends another search service, or a filter builder that extends
another builder, can search and sort. It was a 500.

**Texts of `@Password`, `@Alphanumeric` and `@SafeInput`:** the `validation` module has them in English and
Spanish. Before, clients got the key, such as `{validation.password.invalid}`, unless the application had the
text. Those in the application's `ValidationMessages` still win. A request in another language gets the text in
the server's language, or in English if there is none. With `RequestLocaleResolver`, it gets the
application's default language.

## 2.2.0

Code that applications used to copy from each other is now here. Nothing is switched on by itself, so
an application that uses none of it needs no changes.

- **Method tracing:** `LoggingAspect`, in the `rest` module, logs at DEBUG level `Enter: x()` and
  `Exit: x()` for the repositories, services and REST controllers in the packages that the application
  chooses. Each line has the name of their class. `@Aspect` must be repeated:

  ```java
  @Aspect
  @Component
  @Profile({"dev", "prod"})
  public class ApplicationLoggingAspect extends LoggingAspect {
    @Override
    @Pointcut("within(com.example.service..*) || within(com.example.rest..*)")
    public void applicationPackages() {}
  }
  ```

- **Server status:** `@Import(ServerStatusConfiguration.class)`, also from `rest`, logs every 15 minutes
  that the application is up and, every hour, the state of the database, the memory and the disk. It
  needs a `DataSource`, and defines the bean `taskScheduler`, whose single thread runs all the
  `@Scheduled` methods. It includes `@EnableScheduling`, but add that to the application as well: the
  hourly deletion of expired sessions must not stop when the import is removed.
- **Language of each request:** `new RequestLocaleResolver(Locale.ENGLISH, Locale.of("es"))`, in `web`, as
  the bean `localeResolver`. It reads `?language=`, or else `Accept-Language`. The first language is the
  one for requests that ask for any other.
- **Codes that people type:** `VerificationCode`, in `utils`, creates them (`random`), cleans what the user
  typed (`parse`) and gives the SHA-256 to store (`hash`).
- **CORS and security headers**, in `security`, for applications whose security configuration does not
  extend the ones here:

  ```java
  http.cors(cors -> cors.configurationSource(corsConfigurationSource()))
      .headers(SecurityHeaders.strictExceptSwaggerUi("/api/v1/public/swagger-ui/**"));

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    return CorsSupport.source(securityProperties.getCors(), true); // true: with credentials
  }
  ```

  Without Swagger UI, use `SecurityHeaders.strict()`. `WebSocketSecurityConfiguration` already does, with
  the same headers as before.

An application that replaces its copies may notice:

- **`LoggingAspect`:** the older copies, such as the one in `generic-boot-ws`, wrote an ERROR line for each
  exception in a component. Now there is only a DEBUG line with its class:
  `Exit: x() with exception = NotFoundException`.
- **The logger of the server status** is now `dev.barrikeit.core.monitoring.ServerStatusTask`.
- **CORS:** if its settings are missing, cross-origin requests are refused. The copies stopped the
  application from starting. When CORS is disabled, they are refused in every path, and not only in those
  of `security.cors.path.pattern`.

## 2.1.2

A search, sort or page that cannot work answers 400 instead of 500, except in the cases under "As
before", "Attributes stored as JSON", "Embedded objects" and "Still a 500". Applications need no changes.

- **Wrong values** are refused with every operator, not only `=`: `age:x`, `seen>x`, `unpaged:zz`. So
  are relations, collections and null characters (`%00`; on H2 they were a 200).
- **Values that do not fit in the database** are refused too: dates later than it can hold, and
  decimals with more than 16,383 decimal places on PostgreSQL, or more than 100,000 digits or decimal
  places on H2. On PostgreSQL, a few of these decimals found nothing before, such as `price=1e-65536`.
- **More searches work:** `:`, `!`, `>` and `<` on dates, UUIDs, booleans and enums, the `id` of
  `GenericEntity`, a blank date (it finds nothing), and thousands of conditions at once.
- **As before:** attributes with an `AttributeConverter`, and values that the application gives already
  converted, with `setValue` or `with`, are compared as in 2.1.1. Some still answer 500, mostly on
  PostgreSQL, such as `cents:500` with an own class stored as a number. Only the texts that
  cannot be the attribute's type, such as a wrong date, are now a 400. A `String` with `@Lob` has not
  changed either.
- **Attributes stored as JSON**, whatever their type, are also compared as in 2.1.1, and some of their
  searches still answer 500, such as `=` on a `List<Integer>`. Others that were a 500, mostly on
  PostgreSQL, are now a 400.
- **Embedded objects with a single column** are compared by it as in 2.1.1, and `=` is a 400. If the
  column is not a text one, `:`, `!`, `>` and `<` still answer 500: on H2, with a value that the column
  cannot hold; on PostgreSQL, with any value. With more columns, all the operators are a 400.
- **A list or set in an array column**, without `@ElementCollection`: when its elements are not texts,
  such as `List<Integer>` or a list of enums, any text is a 400. It was a 500. `List<String>` still
  compares the whole list with `=`.
- **An enum stored as text in a varchar column on H2:** a text that is not one of its constants is now a
  400 with `:`, `!`, `>` and `<`. It was a 200, and still is on PostgreSQL.
- **Still a 500:** a `String` stored as a number with `@JdbcTypeCode`; on PostgreSQL, a list stored as a
  BLOB, with `:`, `!` and `=`; and a filter that the application points at a collection inside a
  relation, such as `parent.tags`, except with `=`.
- **Pages:** one so high that its first row is beyond 2,147,483,647 is refused, with the new key
  `exception.search.page-too-high`. Any other page past the end is still a 200 without rows.
- **A sort that cannot be decoded**, such as `%25s`, is refused like any other wrong sort. The same
  exception thrown by the application is still a 500.
- **A search with the wrong format** was already a 400: now its `detail` has the text of
  `@SearchParams`.

## 2.1.1

Core no longer sends texts that exist only in Spanish. They are in English or Spanish, by the language
of the request, and in English for other languages. Applications need no changes, except those that
compare these texts.

- **Search errors** (wrong filter, operator, sort field or value) are still a 400 with the name of the
  wrong field or operator. The exceptions now carry the keys `exception.search.invalid-filter`,
  `exception.search.invalid-operator` and `exception.search.invalid-sort`, which `ExceptionController`
  translates. An application that handles `BadRequestException` itself must translate the key, with
  `getMessageArgs()`: `getFormattedMessage()` returns the key.
- **Deleting** with the base controllers answers a translated `message`, with the key
  `response.deleted`.
- An application changes any of those texts by defining the key in its `MessageSource`.
- **`@SearchParams`** has a translated text unless the annotation sets its own `message`.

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
