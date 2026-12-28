package dev.barrikeit.core.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class VerificationCodeTest {

  @Test
  void randomCodesHaveEightCharactersThatDoNotLookAlike() {
    for (int i = 0; i < 1000; i++) {
      String code = VerificationCode.random();
      assertThat(code).matches("[A-HJKMNP-Z2-9]{8}");
      assertThat(VerificationCode.parse(code)).hasValue(code);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"ABCD2345", "abcd2345", " ABCD 2345\n", "abcd-2345", "a b-c d\u00a02345"})
  void caseSpacesAndHyphensDoNotMatter(String typed) {
    assertThat(VerificationCode.parse(typed)).hasValue("ABCD2345");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "ABCD234", "ABCD23456", "ABCD2340", "ABCD234O", "ABCD234I", "ABCD234L", "ABCD234_"})
  void anythingElseIsNotACode(String typed) {
    assertThat(VerificationCode.parse(typed)).isEmpty();
  }

  /** Databases keep these hashes, so they can never change. */
  @Test
  void theHashIsTheOneThatDatabasesAlreadyHave() {
    assertThat(VerificationCode.hash("AAAABBBB"))
        .isEqualTo("7bf52afd1d2eb936aaa7e54e67ae18b8fb24efb51e7edea259e6571b85614c96");
  }
}
