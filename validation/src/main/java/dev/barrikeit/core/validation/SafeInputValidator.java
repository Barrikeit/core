package dev.barrikeit.core.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class SafeInputValidator implements ConstraintValidator<SafeInput, String> {

  private static final String REGEX = "^[\\p{L}\\d@#$%^&+=]+$";

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    return value == null || value.isEmpty() || value.matches(REGEX);
  }
}
