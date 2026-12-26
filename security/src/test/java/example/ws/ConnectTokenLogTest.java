package example.ws;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.messaging.SessionConnectEvent;

/**
 * Spring logs the whole connect frame when the application's own code fails on it. At the default
 * log levels, with the interceptors wired automatically and also registered by hand.
 */
@ExtendWith(OutputCaptureExtension.class)
class ConnectTokenLogTest {

  @ParameterizedTest
  @CsvSource({
    "FailingListener, Error publishing SessionConnectEvent, false",
    "FailingListener, Error publishing SessionConnectEvent, true",
    "FailingInterceptor, Failed to handle, false",
    "FailingInterceptor, Failed to handle, true"
  })
  void aConnectThatTheApplicationFailsOnDoesNotLogTheToken(
      String failing, String logged, boolean byHand, CapturedOutput output) throws Exception {
    Class<?> source =
        failing.equals("FailingListener") ? FailingListener.class : FailingInterceptor.class;
    try (var context =
        new SpringApplicationBuilder(WsApp.class, source)
            .run(
                "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:connect-log",
                "--logging.level.dev.barrikeit=INFO",
                "--test.interceptors-by-hand=" + byHand)) {
      int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
      String token =
          token(context.getBean(UserSessionService.class), context.getBean(JwtUtil.class));
      try (StompSocket socket = new StompSocket(port)) {
        // Repeated in lower case: only the first one is the login
        socket.send(
            "CONNECT",
            "",
            "accept-version:1.2",
            "Authorization:Bearer " + token,
            "authorization:Bearer " + token);
        for (int i = 0; i < 100 && !output.getAll().contains(logged); i++) Thread.sleep(50);
        Thread.sleep(200); // the rest of the stack trace
        assertThat(output.getAll()).contains(logged).doesNotContain(token);
      }
    }
  }

  private static String token(UserSessionService sessions, JwtUtil jwtUtil) {
    UUID user = UUID.randomUUID();
    String jti = UUID.randomUUID().toString();
    OffsetDateTime now = OffsetDateTime.now();
    sessions.createSession(
        user, jti, UUID.randomUUID().toString(), now, now.plusMinutes(10), "ACCESS");
    return jwtUtil.generateAccessToken(
        new BasicUserDetails(
            user, "alice", "", true, false, List.of(new SimpleGrantedAuthority("US")), List.of()),
        jti);
  }

  // Without @Configuration, so that the other tests' applications do not scan them

  static class FailingListener {
    @Bean
    ApplicationListener<SessionConnectEvent> failingListener() {
      return event -> {
        throw new IllegalStateException("listener");
      };
    }
  }

  static class FailingInterceptor {
    @Bean
    WebSocketMessageBrokerConfigurer failingInterceptor() {
      return new WebSocketMessageBrokerConfigurer() {
        @Override
        public void configureClientInboundChannel(ChannelRegistration registration) {
          registration.interceptors(
              new ExecutorChannelInterceptor() {
                @Override
                public Message<?> beforeHandle(
                    Message<?> message, MessageChannel channel, MessageHandler handler) {
                  if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders())
                      == SimpMessageType.CONNECT) {
                    throw new IllegalStateException("interceptor");
                  }
                  return message;
                }
              });
        }
      };
    }
  }
}
