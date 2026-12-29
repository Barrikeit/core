package dev.barrikeit.core.security.interceptor;

import dev.barrikeit.core.web.filter.CorrelationIdFilter;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;

/**
 * Gives each STOMP frame of a client an ID of its own in the log, as {@link CorrelationIdFilter} does
 * with each HTTP request. The frame is checked in one thread and handled in others, so the ID travels
 * in a header of the message, which is never sent to the client.
 */
public class CorrelationIdInterceptor implements ExecutorChannelInterceptor {

  private static final String ID = CorrelationIdFilter.MDC_KEY;

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor =
        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    if (accessor != null
        && accessor.isMutable()
        && accessor.getMessageType() != SimpMessageType.HEARTBEAT) {
      String id = UUID.randomUUID().toString();
      accessor.setHeader(ID, id);
      MDC.put(ID, id);
    }
    return message;
  }

  @Override
  public void afterSendCompletion(
      Message<?> message, MessageChannel channel, boolean sent, Exception ex) {
    MDC.remove(ID);
  }

  @Override
  public Message<?> beforeHandle(
      Message<?> message, MessageChannel channel, MessageHandler handler) {
    if (message.getHeaders().get(ID) instanceof String id) {
      MDC.put(ID, id);
    }
    return message;
  }

  @Override
  public void afterMessageHandled(
      Message<?> message, MessageChannel channel, MessageHandler handler, Exception ex) {
    MDC.remove(ID);
  }
}
