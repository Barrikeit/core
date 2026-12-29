package example.ws;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/** Each frame has an id of its own in the log, in the thread that checks it and those that handle it. */
@SpringBootTest(
    classes = {WsApp.class, StompCorrelationIdTest.Watcher.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "spring.datasource.url=jdbc:h2:mem:ws-ids")
class StompCorrelationIdTest {

  private static final String UUID = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

  @LocalServerPort int port;
  @Autowired Ids ids;
  @Autowired dev.barrikeit.core.security.service.UserSessionService sessions;
  @Autowired dev.barrikeit.core.security.util.JwtUtil jwtUtil;

  @Test
  void eachFrameHasAnId() throws Exception {
    try (StompSocket socket = new StompSocket(port)) {
      String token = ConnectTokenLogTest.token(sessions, jwtUtil);
      socket.send("CONNECT", "", "accept-version:1.2", "Authorization:Bearer " + token);
      assertThat(socket.next()).startsWith("CONNECTED").doesNotContain("correlationId");
      socket.send("SUBSCRIBE", "", "id:1", "destination:/user/queue/answers");
      socket.send("SEND", "", "destination:/app/me");
      assertThat(socket.next()).startsWith("MESSAGE").doesNotContain("correlationId");
    }
    for (StompCommand command :
        new StompCommand[] {StompCommand.CONNECT, StompCommand.SUBSCRIBE, StompCommand.SEND}) {
      assertThat(ids.checked.get(command)).as(command.name()).matches(UUID);
      assertThat(ids.handled.get(command)).isEqualTo(ids.checked.get(command));
    }
    assertThat(ids.checked.values()).doesNotHaveDuplicates();
  }

  static class Ids {
    private final Map<StompCommand, String> checked = new ConcurrentHashMap<>();
    private final Map<StompCommand, String> handled = new ConcurrentHashMap<>();
  }

  // Without @Configuration, so that the other tests' applications do not scan it
  static class Watcher {

    @Bean
    Ids ids() {
      return new Ids();
    }

    @Bean
    WebSocketMessageBrokerConfigurer watching(Ids ids) {
      return new WebSocketMessageBrokerConfigurer() {
        @Override
        public void configureClientInboundChannel(ChannelRegistration registration) {
          registration.interceptors(
              new ExecutorChannelInterceptor() {
                @Override
                public Message<?> preSend(Message<?> message, MessageChannel channel) {
                  note(ids.checked, message);
                  return message;
                }

                @Override
                public Message<?> beforeHandle(
                    Message<?> message, MessageChannel channel, MessageHandler handler) {
                  note(ids.handled, message);
                  return message;
                }
              });
        }
      };
    }

    private static void note(Map<StompCommand, String> ids, Message<?> message) {
      StompCommand command = StompHeaderAccessor.wrap(message).getCommand();
      if (command != null) ids.put(command, "" + MDC.get("correlationId"));
    }
  }
}
