package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.data.entity.UserSession;
import dev.barrikeit.core.security.data.repository.UserSessionRepository;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import jakarta.persistence.EntityManagerFactory;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
    classes = TestApp.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "security.rate-limit.enabled=false")
class AuthHttpTest extends HttpTestBase {

  @Autowired UserSessionRepository sessions;
  @Autowired UserSessionService sessionService;
  @Autowired SecurityProperties properties;
  @Autowired JwtUtil jwtUtil;
  @Autowired TestApp.Users users;
  @Autowired EntityManagerFactory entityManagers;

  @BeforeEach
  void clean() {
    sessions.deleteAll();
    users.banned = false;
  }

  // --- tokens ---

  @Test
  void onlyTheAccessTokenOpensAProtectedAddress() throws Exception {
    JsonNode pair = login();
    assertThat(privateStatus(pair.get("token").asText())).isEqualTo(200);
    assertThat(privateStatus(pair.get("refreshToken").asText())).isEqualTo(401);
  }

  @Test
  void missingBrokenAndExpiredTokensAreUnauthorized() throws Exception {
    assertThat(send("GET", "/private", null).statusCode()).isEqualTo(401);
    assertThat(privateStatus("nonsense")).isEqualTo(401);
    assertThat(privateStatus(expiredSession(true).access)).isEqualTo(401);
    assertThat(send("GET", "/private", null, "Authorization", "Bearer  ").statusCode())
        .isEqualTo(401);
  }

  // --- refresh ---

  @Test
  void refreshWorksOnceTheAccessTokenHasExpired() throws Exception {
    Pair pair = expiredSession(true);
    assertThat(refresh(pair.access, pair.refresh)).isEqualTo(200);
    assertThat(refresh(pair.access, pair.refresh)).isEqualTo(401); // used up
  }

  @Test
  void refreshWorksAfterTheExpiredAccessRowWasCleanedUp() throws Exception {
    Pair pair = expiredSession(true);
    sessionService.deleteExpiredSessions();
    assertThat(refresh(pair.access, pair.refresh)).isEqualTo(200);
  }

  @Test
  void refreshRefusesMismatchedInvalidAndAccessTokens() throws Exception {
    Pair one = expiredSession(true);
    Pair two = expiredSession(true);
    assertThat(refresh(one.access, two.refresh)).isEqualTo(401);
    assertThat(refresh("nonsense", one.refresh)).isEqualTo(401);
    assertThat(refresh(one.access, "nonsense")).isEqualTo(401);
    sessions.deleteAll();
    JsonNode live = login();
    assertThat(refresh(live.get("token").asText(), live.get("token").asText())).isEqualTo(401);
  }

  @Test
  void aBannedUserCannotRefresh() throws Exception {
    Pair pair = expiredSession(true);
    users.banned = true;
    assertThat(refresh(pair.access, pair.refresh)).isEqualTo(401);
  }

  // --- logout ---

  @Test
  void logoutWorksWithAnExpiredTokenAndEndsTheWholeSession() throws Exception {
    Pair pair = expiredSession(true);
    sessionService.deleteExpiredSessions();
    assertThat(logout("Bearer " + pair.access)).isEqualTo(200);
    assertThat(sessions.count()).isZero();
    assertThat(logout("Bearer " + pair.access)).isEqualTo(200); // nothing left to end
  }

  @Test
  void logoutWithoutAUsableTokenIsUnauthorized() throws Exception {
    assertThat(send("POST", "/api/v1/auth/logout", null).statusCode()).isEqualTo(401);
    assertThat(logout("Bearer nonsense")).isEqualTo(401);
  }

  // --- session limit ---

  @Test
  void expiredSessionsNeitherCountNorAccumulate() throws Exception {
    for (int i = 0; i < 3; i++) expiredSession(false);
    login();
    assertThat(sessions.count()).isEqualTo(2);
  }

  @Test
  void atTheLimitALoginEndsTheOldestSession() throws Exception {
    String first = login().get("token").asText();
    String second = login().get("token").asText();
    String third = login().get("token").asText();
    assertThat(privateStatus(first)).isEqualTo(401);
    assertThat(privateStatus(second)).isEqualTo(200);
    assertThat(privateStatus(third)).isEqualTo(200);
    assertThat(sessions.count()).isEqualTo(4); // both tokens of each
  }

  // --- bulk deletes ---

  @Test
  void deletingSeveralSessionsTakesOneStatement() {
    for (int i = 0; i < 3; i++) expiredSession(false);
    assertThat(statementsOf(() -> sessionService.deleteExpiredSessions())).isEqualTo(1);
    assertThat(sessions.count()).isZero();

    for (int i = 0; i < 3; i++) expiredSession(false);
    assertThat(statementsOf(() -> sessionService.deleteExpiredSessions(TestApp.USER_ID)))
        .isEqualTo(1);
    assertThat(sessions.count()).isZero();

    for (int i = 0; i < 3; i++) expiredSession(true);
    assertThat(statementsOf(() -> sessionService.revokeAll(TestApp.USER_ID))).isEqualTo(1);
    assertThat(sessions.count()).isZero();
  }

  private long statementsOf(Runnable action) {
    Statistics statistics = entityManagers.unwrap(SessionFactory.class).getStatistics();
    long before = statistics.getPrepareStatementCount();
    action.run();
    return statistics.getPrepareStatementCount() - before;
  }

  // --- input ---

  @Test
  void aPasswordThatRegistrationAcceptsCanLogIn() throws Exception {
    assertThat(loginStatus(TestApp.PASSWORD)).isEqualTo(200);
  }

  @Test
  void rejectedValuesAreNeitherReturnedNorLogged(CapturedOutput output) throws Exception {
    var invalid =
        send(
            "POST",
            "/api/v1/auth/register",
            "{\"username\":\"typed@mail.example\",\"email\":\"a@b.c\",\"password\":\"typedsecret\"}");
    assertThat(invalid.statusCode()).isEqualTo(400);
    assertThat(invalid.body()).contains("password").doesNotContain("typedsecret", "typed@mail");

    send("POST", "/api/v1/auth/login", credentials("typedname", "typedsecret"));
    send("GET", "/private", null, "Authorization", "Bearer typedtoken");
    send("GET", "/open/typedid", null);
    send("POST", "/api/v1/auth/login", "{\"username\": typedjson}");
    assertThat(output.getAll()).contains("dev.barrikeit"); // the detailed log is on
    assertThat(output.getAll())
        .doesNotContain(
            "typedsecret", "typed@mail", "typedname", "typedtoken", "typedid", "typedjson");
  }

  @Test
  void badRequestsAreNotServerErrors(CapturedOutput output) throws Exception {
    String login = "/api/v1/auth/login";
    var method = send("DELETE", login, null);
    assertThat(method.statusCode()).isEqualTo(405);
    assertThat(method.headers().firstValue("Allow")).hasValue("POST");
    assertThat(send("POST", login, "x", "Content-Type", "text/plain").statusCode()).isEqualTo(415);
    assertThat(send("GET", "/open/not-an-id", null).statusCode()).isEqualTo(400);
    assertThat(send("GET", "/open/" + UUID.randomUUID() + "/none", null).statusCode())
        .isEqualTo(404);
    assertThat(send("POST", login, "{broken").statusCode()).isEqualTo(400);
    assertThat(send("POST", "/api/v1/auth/refresh", null).statusCode()).isEqualTo(400);
    assertThat(output.getAll()).doesNotContain("UnhandledException", "\tat ");
  }

  // --- helpers ---

  private record Pair(String access, String refresh) {}

  /** A stored session whose access token has expired and whose refresh token may have. */
  private Pair expiredSession(boolean refreshAlive) {
    SecurityProperties.JwtProperties jwt = new SecurityProperties.JwtProperties();
    jwt.setIssuer(properties.getJwt().getIssuer());
    jwt.setSecret(properties.getJwt().getSecret());
    jwt.setExpiration(-60);
    jwt.setExpirationRefresh(refreshAlive ? 600 : -60);
    SecurityProperties past = new SecurityProperties();
    past.setJwt(jwt);
    JwtUtil issuer = new JwtUtil(past);
    String accessJti = UUID.randomUUID().toString();
    String refreshJti = UUID.randomUUID().toString();
    OffsetDateTime now = OffsetDateTime.now();
    store(accessJti, refreshJti, now.minusMinutes(1), "ACCESS");
    store(refreshJti, accessJti, now.plusMinutes(refreshAlive ? 10 : -1), "REFRESH");
    return new Pair(
        issuer.generateAccessToken(TestApp.user(false), accessJti),
        issuer.generateRefreshToken(TestApp.user(false), refreshJti));
  }

  private void store(String jti, String pair, OffsetDateTime expiry, String type) {
    sessions.save(
        UserSession.builder()
            .userId(TestApp.USER_ID)
            .jti(jti)
            .jtiPair(pair)
            .issuedAt(OffsetDateTime.now().minusMinutes(5))
            .expiresAt(expiry)
            .tokenType(type)
            .build());
  }

  private JsonNode login() throws Exception {
    var response =
        send("POST", "/api/v1/auth/login", credentials("alice", TestApp.PASSWORD));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return new ObjectMapper().readTree(response.body()).get("content");
  }

  private int loginStatus(String password) throws Exception {
    return send("POST", "/api/v1/auth/login", credentials("alice", password)).statusCode();
  }

  private int privateStatus(String token) throws Exception {
    return send("GET", "/private", null, "Authorization", "Bearer " + token).statusCode();
  }

  private int refresh(String access, String refresh) throws Exception {
    return send(
            "POST",
            "/api/v1/auth/refresh",
            null,
            "Authorization",
            "Bearer " + access,
            "X-Refresh-Token",
            refresh)
        .statusCode();
  }

  private int logout(String header) throws Exception {
    return send("POST", "/api/v1/auth/logout", null, "Authorization", header).statusCode();
  }
}
