package dev.barrikeit.core.service.filter.specification.base;

import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.exception.UnexpectedException;
import dev.barrikeit.core.filter.constants.ExceptionConstants;
import dev.barrikeit.core.util.TimeUtil;
import jakarta.persistence.criteria.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.dialect.Dialect;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.hibernate.query.sqm.NodeBuilder;
import org.springframework.core.convert.ConversionException;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.ClassUtils;

@Builder
@Getter
@NoArgsConstructor(force = true)
@AllArgsConstructor
public class FilterSpecification<E> implements Specification<E> {

  private final SearchCriteria searchCriteria;

  private Map<SearchOperation, BiFunction<Root<E>, CriteriaBuilder, Predicate>>
      operationPredicateMap = new HashMap<>();

  public FilterSpecification(SearchCriteria searchCriteria) {
    this.searchCriteria = searchCriteria;
    operationPredicateMap.put(SearchOperation.EQUALITY, this::equalityPredicate);
    operationPredicateMap.put(
        SearchOperation.EXACT,
        (root, cb) -> exactPredicate(root.get(searchCriteria.getKey()), cb));
    operationPredicateMap.put(SearchOperation.NEGATION, this::negationPredicate);
    operationPredicateMap.put(SearchOperation.GREATER_THAN, this::greaterThanPredicate);
    operationPredicateMap.put(SearchOperation.LESS_THAN, this::lessThanPredicate);
    operationPredicateMap.put(SearchOperation.LIKE, this::equalityPredicate);
    operationPredicateMap.put(SearchOperation.IS_NULL, this::isNullPredicate);
    operationPredicateMap.put(SearchOperation.IS_NOT_NULL, this::isNotNullPredicate);
  }

  @Override
  public Predicate toPredicate(
      Root<E> root, CriteriaQuery<?> query, CriteriaBuilder criteriaBuilder) {
    if (null == this.searchCriteria) {
      return null;
    }
    return operationPredicateMap
        .getOrDefault(searchCriteria.getOperation(), (r, c) -> null)
        .apply(root, criteriaBuilder);
  }

  private Predicate equalityPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    if (root.get(this.searchCriteria.getKey()).getJavaType() == String.class) {
      return criteriaBuilder.like(
          searchedText(root, criteriaBuilder), searchedValue(criteriaBuilder));
    } else {
      return criteriaBuilder.equal(
          root.get(this.searchCriteria.getKey()), this.searchCriteria.getValue());
    }
  }

  private Predicate negationPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    if (root.get(this.searchCriteria.getKey()).getJavaType() == String.class) {
      return criteriaBuilder.notLike(
          searchedText(root, criteriaBuilder), searchedValue(criteriaBuilder));
    } else {
      return criteriaBuilder.notEqual(
          root.get(this.searchCriteria.getKey()), this.searchCriteria.getValue());
    }
  }

  private Expression<String> searchedText(Root<E> root, CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder.lower(
        unaccent(root.get(this.searchCriteria.getKey()), criteriaBuilder));
  }

  private Expression<String> searchedValue(CriteriaBuilder criteriaBuilder) {
    String value = this.searchCriteria.getValue().toString().toLowerCase(Locale.ROOT);
    return unaccent(criteriaBuilder.literal("%" + value + "%"), criteriaBuilder);
  }

  /** Only PostgreSQL has {@code unaccent}, in an extension that the database must have installed. */
  private static Expression<String> unaccent(
      Expression<String> text, CriteriaBuilder criteriaBuilder) {
    return dialect(criteriaBuilder) instanceof PostgreSQLDialect
        ? criteriaBuilder.function("unaccent", String.class, text)
        : text;
  }

  private static Dialect dialect(CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder instanceof NodeBuilder nodes
        ? nodes.getTypeConfiguration().getSessionFactory().getJdbcServices().getDialect()
        : null;
  }

  /** The attribute equals the value searched for, converted to the type of the attribute. */
  protected Predicate exactPredicate(Path<?> attribute, CriteriaBuilder criteriaBuilder) {
    Object value = attributeValue(attribute.getJavaType());
    Predicate equal = criteriaBuilder.equal(attribute, value);
    if (value instanceof String text && dialect(criteriaBuilder) instanceof MySQLDialect) {
      // The usual collations of MySQL ignore case and accents. The plain comparison stays because it
      // can use an index.
      return criteriaBuilder.and(
          equal,
          criteriaBuilder.equal(
              bytes(attribute, criteriaBuilder),
              bytes(criteriaBuilder.literal(text), criteriaBuilder)));
    }
    return equal;
  }

  private static Expression<byte[]> bytes(Expression<?> text, CriteriaBuilder criteriaBuilder) {
    return ((HibernateCriteriaBuilder) criteriaBuilder)
        .sql("cast(convert(? using utf8mb4) as binary)", byte[].class, text);
  }

  private Object attributeValue(Class<?> type) {
    Object value = this.searchCriteria.getValue();
    if (ClassUtils.isAssignableValue(type, value)) {
      return value;
    }
    try {
      if (type == OffsetDateTime.class) {
        return TimeUtil.parseOffsetDateTime(value.toString());
      }
      if (type == LocalDate.class) {
        return TimeUtil.parseOffsetDateTime(value.toString()).toLocalDate();
      }
      return DefaultConversionService.getSharedInstance()
          .convert(value, ClassUtils.resolvePrimitiveIfNecessary(type));
    } catch (ConversionException | UnexpectedException e) {
      throw new BadRequestException(
          ExceptionConstants.ERROR_INVALID_FILTER, this.searchCriteria.getKey());
    }
  }

  private Predicate greaterThanPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    Class<?> javaType = root.get(this.searchCriteria.getKey()).getJavaType();
    if (javaType == OffsetDateTime.class) {
      OffsetDateTime value =
          searchCriteria.getValue() instanceof String s
              ? TimeUtil.parseOffsetDateTime(s)
              : (OffsetDateTime) searchCriteria.getValue();
      return criteriaBuilder.greaterThanOrEqualTo(root.get(this.searchCriteria.getKey()), value);
    } else if (javaType == LocalDate.class) {
      LocalDate localDate =
          searchCriteria.getValue() instanceof String s
              ? TimeUtil.parseOffsetDateTime(s).toLocalDate()
              : (LocalDate) searchCriteria.getValue();
      return criteriaBuilder.greaterThanOrEqualTo(
          root.get(this.searchCriteria.getKey()), localDate);
    } else {
      return criteriaBuilder.greaterThanOrEqualTo(
          root.get(this.searchCriteria.getKey()), searchCriteria.getValue().toString());
    }
  }

  private Predicate lessThanPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    Class<?> javaType = root.get(this.searchCriteria.getKey()).getJavaType();
    if (javaType == OffsetDateTime.class) {
      OffsetDateTime value =
          searchCriteria.getValue() instanceof String s
              ? TimeUtil.parseOffsetDateTime(s)
              : (OffsetDateTime) searchCriteria.getValue();
      return criteriaBuilder.lessThanOrEqualTo(root.get(this.searchCriteria.getKey()), value);
    } else if (javaType == LocalDate.class) {
      LocalDate localDate =
          searchCriteria.getValue() instanceof String s
              ? TimeUtil.parseOffsetDateTime(s).toLocalDate()
              : (LocalDate) searchCriteria.getValue();
      return criteriaBuilder.lessThanOrEqualTo(root.get(this.searchCriteria.getKey()), localDate);
    } else {
      return criteriaBuilder.lessThanOrEqualTo(
          root.get(this.searchCriteria.getKey()), this.searchCriteria.getValue().toString());
    }
  }

  private Predicate isNullPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder.isNull(root.get(this.searchCriteria.getKey()));
  }

  private Predicate isNotNullPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder.isNotNull(root.get(this.searchCriteria.getKey()));
  }
}
