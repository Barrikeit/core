package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.security.data.repository.UserSessionRepository;
import dev.barrikeit.core.security.rest.dto.JwtDto;
import dev.barrikeit.core.security.rest.dto.LoginDto;
import dev.barrikeit.core.security.service.AuthService;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** A login or a refresh saves everything or nothing. With one session per user, each ends the last. */
@SpringBootTest(
    classes = TestApp.class,
    properties = {
      "spring.datasource.url=jdbc:h2:mem:open-session;DB_CLOSE_DELAY=-1",
      "security.max-concurrent-sessions=1"
    })
class OpenSessionTest {

  @Autowired AuthService auth;
  @Autowired SecurityProperties properties;
  @Autowired JwtUtil jwtUtil;
  @Autowired UserSessionRepository rows;
  @Autowired TransactionTemplate transaction;
  @MockitoSpyBean UserSessionService sessions;
  @MockitoSpyBean TestApp.Users users;

  @BeforeEach
  void clean() {
    rows.deleteAll();
  }

  @Test
  void aLoginThatFailsLeavesTheOldSessionOpen() {
    JwtDto old = login();
    failWhenSaving("REFRESH");
    assertThatThrownBy(this::login).hasMessage("full");
    assertOnlyOpen(old);
  }

  @Test
  void aRefreshThatFailsLeavesTheOldSessionOpen() {
    JwtDto old = login();
    failWhenSaving("REFRESH");
    assertThatThrownBy(() -> auth.refresh(old.getToken(), old.getRefreshToken()))
        .hasMessage("full");
    assertOnlyOpen(old);
  }

  @Test
  void thePasswordIsCheckedOutsideTheTransactionAndTheRefreshLoadsTheUserInside() {
    List<Boolean> inTransaction = new ArrayList<>();
    doAnswer(
            call -> {
              inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
              return call.callRealMethod();
            })
        .when(users)
        .authenticate(any(), any());
    doAnswer(
            call -> {
              inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
              return call.callRealMethod();
            })
        .when(users)
        .loadUserByCode(any());
    JwtDto pair = login();
    auth.refresh(pair.getToken(), pair.getRefreshToken());
    assertThat(inTransaction).containsExactly(false, true);
  }

  @Test
  void anApplicationOpensASessionInItsOwnTransaction() {
    OwnAuth own = new OwnAuth();
    JwtDto pair = own.open(TestApp.user(false));
    assertOnlyOpen(pair);

    assertThatThrownBy(
            () ->
                transaction.executeWithoutResult(
                    status -> {
                      own.open(TestApp.user(false));
                      throw new IllegalStateException("undone");
                    }))
        .hasMessage("undone");
    assertOnlyOpen(pair);
  }

  /** As an application extends it. */
  private class OwnAuth extends AuthService {
    OwnAuth() {
      super(properties, users, sessions, jwtUtil);
    }

    JwtDto open(BasicUserDetails user) {
      return openSession(user);
    }
  }

  private JwtDto login() {
    return auth.login(new LoginDto("alice", TestApp.PASSWORD));
  }

  private void failWhenSaving(String type) {
    doThrow(new IllegalStateException("full"))
        .when(sessions)
        .createSession(any(), any(), any(), any(), any(), eq(type));
  }

  private void assertOnlyOpen(JwtDto pair) {
    assertThat(rows.findAll())
        .extracting("jti")
        .containsExactlyInAnyOrder(
            jwtUtil.extractJti(pair.getToken()), jwtUtil.extractJti(pair.getRefreshToken()));
  }
}
