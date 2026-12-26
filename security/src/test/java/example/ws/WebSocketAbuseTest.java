package example.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;

import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.security.interceptor.SocketMonitor;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;

/** Clients that misbehave, and a database that fails, with the automatic wiring only. */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
    classes = WsApp.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.datasource.url=jdbc:h2:mem:abuse",
      "security.websocket.session-check-interval=300ms",
      "security.websocket.topics=/topic/news"
    })
class WebSocketAbuseTest {

  @LocalServerPort int port;
  @Autowired JwtUtil jwtUtil;
  @Autowired SocketMonitor monitor;
  @MockitoSpyBean UserSessionService sessions;

  private final List<StompSocket> open = new ArrayList<>();

  @AfterEach
  void close() {
    open.forEach(StompSocket::close);
  }

  /** The SEND that follows must not reach the handler either. */
  @ParameterizedTest
  @ValueSource(strings = {"connect", "Stomp", " CONNECT", "CONNECT ", "\nSTOMP", "CONNECTED", ""})
  void oddConnectFramesOpenNothing(String command) throws Exception {
    StompSocket victim = connected(UUID.randomUUID(), "bob");
    victim.send("SUBSCRIBE", "", "id:1", "destination:/topic/news");
    assertThat(victim.next(200)).isNull();

    StompSocket socket =
        socket().raw(command + "\naccept-version:1.2\n\n\0SEND\ndestination:/app/news\n\nfake\0");
    assertThat(socket.next()).startsWith("ERROR");
    assertThat(victim.next(500)).isNull();
  }

  /** Spring logs the whole frame, with its user, when a handler cannot read the body. */
  @Test
  void aFrameThatAHandlerCannotReadDoesNotLogTheToken(CapturedOutput output) throws Exception {
    UUID alice = UUID.randomUUID();
    String token = token(alice, "alice");
    StompSocket socket = connect(token);
    socket.send("SEND", "{broken", "destination:/app/news", "content-type:application/json");
    String logged = "Unhandled exception from message handler method";
    for (int i = 0; i < 100 && !output.getAll().contains(logged); i++) Thread.sleep(50);
    assertThat(socket.next(100)).isNull(); // still open
    assertThat(output.getAll())
        .contains(logged)
        .doesNotContain(token);
  }

  /** A client may repeat its token in every frame, though only the connect needs it. */
  @ParameterizedTest
  @ValueSource(strings = {"Authorization", "authorization"})
  void aTokenRepeatedInAnUnreadableFrameIsNotLogged(String header, CapturedOutput output)
      throws Exception {
    String token = token(UUID.randomUUID(), "alice");
    StompSocket socket = connect(token);
    socket.send(
        "SEND",
        "{broken",
        "destination:/app/news",
        "content-type:application/json",
        header + ":Bearer " + token);
    String logged = "Unhandled exception from message handler method";
    for (int i = 0; i < 100 && !output.getAll().contains(logged); i++) Thread.sleep(50);
    assertThat(socket.next(100)).isNull(); // still open
    assertThat(output.getAll()).contains(logged).doesNotContain(token);
  }

  @Test
  void revokingAUserClosesAllOfItsSocketsAndNoOther() throws Exception {
    UUID alice = UUID.randomUUID();
    StompSocket first = connected(alice, "alice");
    StompSocket second = connected(alice, "alice");
    StompSocket other = connected(UUID.randomUUID(), "bob");
    sessions.revokeAll(alice);
    assertThat(first.next()).isEqualTo("CLOSED 4401 SESSION_REVOKED");
    assertThat(second.next()).isEqualTo("CLOSED 4401 SESSION_REVOKED");
    assertThat(other.next(700)).isNull();
  }

  @Test
  void aFailedCheckClosesNothingAndIsRetried() throws Exception {
    // Before any socket opens: the monitor calls the spy from its own thread
    awaitNoSockets();
    AtomicBoolean down = new AtomicBoolean(true);
    AtomicInteger failures = new AtomicInteger();
    doAnswer(
            call -> {
              if (!down.get()) return call.callRealMethod();
              failures.incrementAndGet();
              throw new DataAccessResourceFailureException("down");
            })
        .when(sessions)
        .findExistingJtis(anyCollection());

    UUID alice = UUID.randomUUID();
    StompSocket socket = connected(alice, "alice");
    for (int i = 0; i < 200 && failures.get() < 2; i++) Thread.sleep(50);
    assertThat(failures.get()).isGreaterThanOrEqualTo(2);
    assertThat(socket.next(100)).isNull();

    sessions.revokeAll(alice);
    down.set(false);
    assertThat(socket.next()).isEqualTo("CLOSED 4401 SESSION_REVOKED");
  }

  @Test
  void closedSocketsAreForgotten() throws Exception {
    for (int i = 0; i < 20; i++) {
      connected(UUID.randomUUID(), "alice").close();
      socket().close(); // never authenticated
    }
    awaitNoSockets();
  }

  private void awaitNoSockets() throws Exception {
    Map<?, ?> sockets = (Map<?, ?>) ReflectionTestUtils.getField(monitor, "sockets");
    for (int i = 0; i < 200 && !sockets.isEmpty(); i++) Thread.sleep(50);
    assertThat(sockets).isEmpty();
  }

  private StompSocket socket() {
    StompSocket socket = new StompSocket(port);
    open.add(socket);
    return socket;
  }

  private StompSocket connected(UUID user, String name) throws Exception {
    return connect(token(user, name));
  }

  private StompSocket connect(String token) throws Exception {
    StompSocket socket =
        socket().send("STOMP", "", "accept-version:1.2", "Authorization:Bearer " + token);
    assertThat(socket.next()).startsWith("CONNECTED");
    return socket;
  }

  private String token(UUID user, String name) {
    String jti = UUID.randomUUID().toString();
    OffsetDateTime now = OffsetDateTime.now();
    sessions.createSession(
        user, jti, UUID.randomUUID().toString(), now, now.plusMinutes(10), "ACCESS");
    return jwtUtil.generateAccessToken(
        new BasicUserDetails(
            user, name, "", true, false, List.of(new SimpleGrantedAuthority("US")), List.of()),
        jti);
  }
}
