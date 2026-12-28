package example.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.security.interceptor.JwtChannelInterceptor;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(
    classes = WsApp.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.datasource.url=jdbc:h2:mem:ws",
      "spring.main.lazy-initialization=true",
      "test.interceptors-by-hand=true",
      "security.websocket.session-check-interval=300ms",
      "security.websocket.topics=/topic/news,/topic/rooms/**,/topic/new-users",
      "security.app-validator-filter.app-header-name-validation-filter=true",
      "security.app-validator-filter.app-header-name=app",
      "security.app-validator-filter.app-self-name=ws"
    })
class WebSocketSecurityTest {

  private static final UUID ALICE = UUID.randomUUID();
  private static final String APP = "app:ws";

  @LocalServerPort int port;
  @Autowired JwtUtil jwtUtil;
  @Autowired SecurityProperties properties;
  @Autowired SimpMessagingTemplate messages;
  @Autowired @Qualifier("clientInboundChannel") AbstractMessageChannel inbound;
  @MockitoSpyBean UserSessionService sessions;

  private final List<StompSocket> open = new ArrayList<>();

  @AfterEach
  void close() {
    open.forEach(StompSocket::close);
  }

  // --- connect ---

  @ParameterizedTest
  @ValueSource(strings = {"CONNECT", "STOMP"})
  void bothConnectFramesNeedALiveAccessToken(String command) throws Exception {
    String live = token("US", 600);
    assertThat(socket().send(command, "", "accept-version:1.2", APP, bearer(live)).next())
        .startsWith("CONNECTED");

    assertRejected(socket().send(command, "", "accept-version:1.2", APP), "AUTH_FAILED");
    assertRejected(socket().send(command, "", APP, bearer("nonsense")), "AUTH_FAILED");
    assertRejected(socket().send(command, "", bearer(live)), "AUTH_FAILED"); // no app header
    assertRejected(socket().send(command, "", APP, bearer(token("US", -5))), "TOKEN_EXPIRED");
    String refresh = jwtUtil.generateRefreshToken(user("US"), UUID.randomUUID().toString());
    assertRejected(socket().send(command, "", APP, bearer(refresh)), "AUTH_FAILED");
    sessions.revokeAll(ALICE);
    assertRejected(socket().send(command, "", APP, bearer(live)), "SESSION_REVOKED");
  }

  @Test
  void aSocketConnectsOnlyOnce() throws Exception {
    StompSocket socket = connected("US").send("CONNECT", "", APP, bearer(token("US", 600)));
    assertThat(socket.next()).startsWith("ERROR");
    assertThat(socket.next()).startsWith("CLOSED 1002");
  }

  /** Spring processes the rest of a message after one of its frames was rejected. */
  @Test
  void framesSentTogetherWithARejectedConnectAreRejectedToo() throws Exception {
    StompSocket victim = connected("US");
    subscribe(victim, "/topic/news");
    socket().raw("STOMP\n\n\0SEND\ndestination:/app/news\n\nfake\0");
    assertThat(victim.next(500)).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"SEND", "SUBSCRIBE", "UNSUBSCRIBE", "MESSAGE", "ACK", "BEGIN"})
  void nothingElseWorksBeforeConnecting(String command) throws Exception {
    assertRejected(
        socket().send(command, "", "destination:/app/news", "id:1", "transaction:1"),
        "AUTH_FAILED");
  }

  @Test
  void heartbeatsAndDisconnectWork() throws Exception {
    StompSocket socket = connected("US").raw("\n");
    subscribe(socket, "/user/queue/answers");
    assertThat(socket.send("DISCONNECT", "", "receipt:bye").next()).startsWith("RECEIPT");
  }

  // --- destinations ---

  @Test
  void allowedDestinationsWork() throws Exception {
    StompSocket socket = connected("US");
    subscribe(socket, "/topic/news");
    socket.send("SEND", "hello", "destination:/app/news");
    assertThat(socket.next()).startsWith("MESSAGE").contains("hello");
    subscribe(socket, "/user/queue/answers");
    socket.send("SEND", "", "destination:/app/me");
    assertThat(socket.next()).contains("destination:/user/queue/answers", "alice");
    subscribe(socket, "/topic/rooms/5");
    subscribe(socket, "/topic/new-users"); // listed as it is
    messages.convertAndSend("/topic/rooms/5", "room");
    assertThat(socket.next()).contains("room");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/topic/other", "/topic/*", "/topic/**", "/topic/rooms/*", "/topic/rooms/{a}", "/**", "/app/news",
        "/queue/answers", "/queue/errors-user1", "/topic/rooms/x-user1", "/user/topic/news",
        "/user/queue/*", "/user/queue/{a:.*}", "/user/alice/queue/answers", "/user/queue", "x"
      })
  void otherSubscriptionsAreDenied(String destination) throws Exception {
    assertRejected(
        connected("US").send("SUBSCRIBE", "", "id:1", "destination:" + destination),
        "ACCESS_DENIED");
  }

  @ParameterizedTest
  @ValueSource(strings = {"SEND", "MESSAGE"})
  void aClientCannotPassForTheServer(String command) throws Exception {
    StompSocket victim = connected("US");
    subscribe(victim, "/topic/news");
    for (String destination : List.of("/topic/news", "/queue/x", "/user/alice/queue/answers")) {
      assertRejected(
          connected("US").send(command, "fake", "destination:" + destination), "ACCESS_DENIED");
    }
    assertRejected(connected("US").send(command, "fake"), "ACCESS_DENIED");
    assertThat(victim.next(300)).isNull();
  }

  // --- roles ---

  @Test
  void preAuthorizeWorksOnMessageHandlers() throws Exception {
    StompSocket admin = connected("ADM");
    StompSocket user = connected("US");
    for (StompSocket socket : List.of(admin, user)) {
      subscribe(socket, "/user/queue/answers");
      socket.send("SEND", "", "destination:/app/admin");
    }
    assertThat(admin.next()).contains("secret");
    assertThat(user.next(500)).isNull();
    assertThat(user.send("SEND", "", "destination:/app/me").next()).contains("alice"); // still open
  }

  @Test
  void aFineGrainedAuthorityOfTheTokenCountsToo() throws Exception {
    StompSocket allowed = connect(token(user("USR", "ADM_SEC"), 600));
    StompSocket denied = connect(token(user("ADM", "ADM_EV"), 600));
    for (StompSocket socket : List.of(allowed, denied)) {
      subscribe(socket, "/user/queue/answers");
      socket.send("SEND", "", "destination:/app/security");
    }
    assertThat(allowed.next()).contains("fine-grained");
    assertThat(denied.next(500)).isNull();
  }

  // --- end of the login ---

  @Test
  void aSocketClosesWhenItsTokenExpires() throws Exception {
    StompSocket other = connected("US");
    subscribe(other, "/user/queue/errors");
    StompSocket expiring = connect(token("US", 2));
    subscribe(expiring, "/user/queue/errors");
    assertEnds(expiring, "TOKEN_EXPIRED");
    assertThat(other.next(500)).isNull();
    subscribe(other, "/topic/news"); // still open
  }

  @Test
  void aSocketClosesSoonAfterItsSessionIsRevoked() throws Exception {
    StompSocket other = connected("US");
    subscribe(other, "/user/queue/errors");
    String token = token("US", 600);
    StompSocket revoked = connect(token);
    subscribe(revoked, "/user/queue/errors");
    StompSocket notListening = connect(token);

    // one query for the three
    verify(sessions, timeout(3000).atLeastOnce())
        .findExistingJtis(argThat(jtis -> jtis.size() == 3));
    sessions.revokeTokenPair(ALICE, jwtUtil.extractJti(token));
    assertEnds(revoked, "SESSION_REVOKED");
    assertThat(notListening.next()).isEqualTo("CLOSED 4401 SESSION_REVOKED");
    assertThat(other.next(500)).isNull();
    subscribe(other, "/topic/news"); // still open
  }

  // --- wiring ---

  /** This application still registers them by hand. */
  @Test
  void theChecksRunOnceAndFirst() {
    assertThat(inbound.getInterceptors())
        .filteredOn(JwtChannelInterceptor.class::isInstance)
        .hasSize(1);
    assertThat(inbound.getInterceptors())
        .extracting(interceptor -> interceptor.getClass().getSimpleName())
        .containsSubsequence(
            "AppHeaderValidatorInterceptor",
            "JwtChannelInterceptor",
            "StompDestinationInterceptor",
            "SecurityContextChannelInterceptor");
  }

  // --- helpers ---

  private StompSocket socket() {
    StompSocket socket = new StompSocket(port);
    open.add(socket);
    return socket;
  }

  private StompSocket connected(String role) throws Exception {
    return connect(token(role, 600));
  }

  private StompSocket connect(String token) throws Exception {
    StompSocket socket = socket().send("CONNECT", "", "accept-version:1.2", APP, bearer(token));
    assertThat(socket.next()).startsWith("CONNECTED").contains("user-name:alice");
    return socket;
  }

  private static void subscribe(StompSocket socket, String destination) throws Exception {
    socket.send("SUBSCRIBE", "", "id:" + destination, "destination:" + destination);
    assertThat(socket.next(200)).isNull();
  }

  private static void assertRejected(StompSocket socket, String code) throws Exception {
    assertThat(socket.next())
        .startsWith("ERROR")
        .contains("message:" + code + "\n")
        .doesNotContain("Exception", "Channel", "Bearer");
    assertThat(socket.next()).startsWith("CLOSED 1002");
  }

  private static void assertEnds(StompSocket socket, String code) throws Exception {
    String frame = socket.next();
    assertThat(frame).startsWith("MESSAGE").contains("destination:/user/queue/errors");
    JsonNode error =
        new ObjectMapper().readTree(frame.substring(frame.indexOf('{'), frame.length() - 1));
    assertThat(error.get("code").asText()).isEqualTo(code);
    assertThat(error.get("message").asText()).isNotBlank();
    assertThat(error.get("timestamp").asLong())
        .isCloseTo(System.currentTimeMillis(), org.assertj.core.data.Offset.offset(5000L));
    assertThat(error).hasSize(3);
    assertThat(socket.next()).isEqualTo("CLOSED 4401 " + code);
  }

  private static String bearer(String token) {
    return "Authorization:Bearer " + token;
  }

  private static BasicUserDetails user(String role, String... authorities) {
    return new BasicUserDetails(
        ALICE,
        "alice",
        "",
        true,
        false,
        List.of(new SimpleGrantedAuthority(role)),
        Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
  }

  private String token(String role, long seconds) {
    return token(user(role), seconds);
  }

  /** An access token with a stored session, as the REST application would issue it. */
  private String token(BasicUserDetails user, long seconds) {
    var jwt = new SecurityProperties.JwtProperties();
    jwt.setIssuer(properties.getJwt().getIssuer());
    jwt.setSecret(properties.getJwt().getSecret());
    jwt.setExpiration(seconds);
    SecurityProperties issuer = new SecurityProperties();
    issuer.setJwt(jwt);
    String jti = UUID.randomUUID().toString();
    OffsetDateTime now = OffsetDateTime.now();
    sessions.createSession(
        ALICE, jti, UUID.randomUUID().toString(), now, now.plusSeconds(seconds), "ACCESS");
    return new JwtUtil(issuer).generateAccessToken(user, jti);
  }
}
