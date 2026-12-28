package dev.barrikeit.core.service.filter.specification.base;

import static java.time.ZoneOffset.UTC;

import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.exception.UnexpectedException;
import dev.barrikeit.core.filter.constants.ExceptionConstants;
import dev.barrikeit.core.util.TimeUtil;
import jakarta.persistence.criteria.*;
import jakarta.persistence.metamodel.EmbeddableType;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.SingularAttribute;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.HibernateException;
import org.hibernate.dialect.Dialect;
import org.hibernate.dialect.H2Dialect;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.metamodel.mapping.JdbcMapping;
import org.hibernate.query.SemanticException;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.hibernate.query.criteria.JpaExpression;
import org.hibernate.query.sqm.NodeBuilder;
import org.hibernate.query.sqm.tree.domain.SqmPath;
import org.hibernate.type.BasicPluralType;
import org.hibernate.type.SqlTypes;
import org.hibernate.type.descriptor.converter.spi.JpaAttributeConverter;
import org.hibernate.type.descriptor.java.CoercionException;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.descriptor.java.SerializableJavaType;
import org.springframework.core.convert.ConversionException;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.ClassUtils;

@Builder
@Getter
@NoArgsConstructor(force = true)
@AllArgsConstructor
public class FilterSpecification<E> implements Specification<E> {

  private static final int H2_DIGITS = 100_000;
  private static final int POSTGRESQL_DECIMALS = 16_383;

  /**
   * Not a backslash, which MySQL also treats as special in a literal, nor {@code !}, which unaccent
   * writes twice for some characters.
   */
  protected static final char ESCAPE = '#';

  private static final Pattern WILDCARDS = Pattern.compile("[#%_]");

  /** Also the wide and small ones, which unaccent turns into the ordinary ones. */
  private static final Pattern WILDCARDS_FOR_UNACCENT =
      Pattern.compile("[#%_\\uFF03\\uFE5F\\uFF05\\uFE6A\\uFF3F]");

  private static final Instant LAST_DAY = LocalDate.MAX.atStartOfDay().toInstant(UTC);

  /** Unlike the other dates, with an {@code AttributeConverter} they are still compared as in 2.1.1. */
  private static final Set<Class<?>> OTHER_TIMES =
      Set.of(LocalDateTime.class, ZonedDateTime.class, Instant.class, LocalTime.class);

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
          searchedText(root, criteriaBuilder), searchedValue(criteriaBuilder), ESCAPE);
    }
    Path<?> attribute = root.get(this.searchCriteria.getKey());
    Expression<?> compared = jsonAsText(attribute, criteriaBuilder);
    Function<Object, Predicate> comparison = value -> criteriaBuilder.equal(compared, value);
    return isPlain(attribute)
        ? compare(attribute, criteriaBuilder, comparison)
        : compareAsItComes(attribute, this.searchCriteria.getValue(), comparison);
  }

  private Predicate negationPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    if (root.get(this.searchCriteria.getKey()).getJavaType() == String.class) {
      return criteriaBuilder.notLike(
          searchedText(root, criteriaBuilder), searchedValue(criteriaBuilder), ESCAPE);
    }
    Path<?> attribute = root.get(this.searchCriteria.getKey());
    Expression<?> compared = jsonAsText(attribute, criteriaBuilder);
    Function<Object, Predicate> comparison = value -> criteriaBuilder.notEqual(compared, value);
    return isPlain(attribute)
        ? compare(attribute, criteriaBuilder, comparison)
        : compareAsItComes(attribute, this.searchCriteria.getValue(), comparison);
  }

  private Expression<String> searchedText(Root<E> root, CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder.lower(
        unaccent(root.get(this.searchCriteria.getKey()), criteriaBuilder));
  }

  private Expression<String> searchedValue(CriteriaBuilder criteriaBuilder) {
    String value = this.searchCriteria.getValue().toString().toLowerCase(Locale.ROOT);
    Pattern wildcards =
        dialect(criteriaBuilder) instanceof PostgreSQLDialect ? WILDCARDS_FOR_UNACCENT : WILDCARDS;
    return unaccent(criteriaBuilder.literal(containing(value, wildcards)), criteriaBuilder);
  }

  /** The pattern of the texts that contain this one. It must be compared with {@link #ESCAPE}. */
  protected static String containing(String text) {
    return containing(text, WILDCARDS);
  }

  private static String containing(String text, Pattern wildcards) {
    return "%" + wildcards.matcher(text).replaceAll(ESCAPE + "$0") + "%";
  }

  /** Only PostgreSQL has {@code unaccent}, in an extension that the database must have installed. */
  private static Expression<String> unaccent(
      Expression<String> text, CriteriaBuilder criteriaBuilder) {
    return dialect(criteriaBuilder) instanceof PostgreSQLDialect
        ? criteriaBuilder.function("unaccent", String.class, text)
        : text;
  }

  /**
   * The attribute as text. PostgreSQL does not convert the other types to text by itself. What is
   * already text is not converted: Hibernate would turn a yes/no stored as Y or N into true or false.
   */
  protected Expression<String> textOf(Path<?> attribute, CriteriaBuilder criteriaBuilder) {
    return dialect(criteriaBuilder) instanceof PostgreSQLDialect
            && isPlain(attribute)
            && !isStoredAsText(attribute)
            && attribute instanceof JpaExpression<?> expression
        ? expression.cast(String.class)
        : attribute.as(String.class);
  }

  private static Dialect dialect(CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder instanceof NodeBuilder nodes
        ? nodes.getTypeConfiguration().getSessionFactory().getJdbcServices().getDialect()
        : null;
  }

  /** The attribute equals the value searched for, converted to the type of the attribute. */
  protected Predicate exactPredicate(Path<?> attribute, CriteriaBuilder criteriaBuilder) {
    checkConverter(attribute);
    Object value =
        isPlain(attribute)
            ? plainValue(attribute, criteriaBuilder)
            : attributeValue(attribute.getJavaType());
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
        return TimeUtil.toLocalDate(TimeUtil.parseOffsetDateTime(value.toString()));
      }
      return DefaultConversionService.getSharedInstance()
          .convert(value, ClassUtils.resolvePrimitiveIfNecessary(type));
    } catch (ConversionException | UnexpectedException e) {
      throw invalidValue();
    }
  }

  private BadRequestException invalidValue() {
    return new BadRequestException(
        ExceptionConstants.ERROR_INVALID_FILTER, this.searchCriteria.getKey());
  }

  /**
   * Whether it is a text for an attribute without an {@code AttributeConverter}, not stored as JSON and
   * not embedded in a single column: only then is it known what the database holds. Otherwise, or with a
   * value that the application has already converted, Hibernate and the database decide.
   */
  private boolean isPlain(Path<?> attribute) {
    return this.searchCriteria.getValue() instanceof String
        && converter(attribute) == null
        && !isStoredAsJson(attribute)
        && !(attribute.getModel() instanceof SingularAttribute<?, ?> model && isOneColumn(model));
  }

  /** Whether it is an embedded object with a single column: Hibernate compares that one. */
  private static boolean isOneColumn(SingularAttribute<?, ?> attribute) {
    return attribute.getType() instanceof EmbeddableType<?> embedded
        && embedded.getSingularAttributes().size() == 1
        && embedded.getSingularAttributes().stream()
            .allMatch(only -> !(only.getType() instanceof EmbeddableType<?>) || isOneColumn(only));
  }

  private static boolean isStoredAsJson(Path<?> attribute) {
    JdbcMapping mapping = mapping(attribute);
    return mapping != null && mapping.getJdbcType().getDdlTypeCode() == SqlTypes.JSON;
  }

  /**
   * A JSON column, presented to Hibernate as a text: since version 7 it does not let one be compared with
   * the text of the search. The query is the same, without a cast. Not the texts and numbers, which
   * Hibernate accepts, nor in PostgreSQL, where the others have always been a 400.
   */
  @SuppressWarnings("unchecked")
  private <T> Expression<T> jsonAsText(Path<T> attribute, CriteriaBuilder criteriaBuilder) {
    return this.searchCriteria.getValue() instanceof String
            && isStoredAsJson(attribute)
            && attribute.getJavaType() != String.class
            && !isNumber(attribute.getJavaType())
            && !(dialect(criteriaBuilder) instanceof PostgreSQLDialect)
            && criteriaBuilder instanceof HibernateCriteriaBuilder hibernate
        ? (Expression<T>) hibernate.sql("?", String.class, attribute)
        : attribute;
  }

  private static JpaAttributeConverter<?, ?> converter(Path<?> attribute) {
    JdbcMapping mapping = mapping(attribute);
    return mapping != null && mapping.getValueConverter() instanceof JpaAttributeConverter<?, ?> own
        ? own
        : null;
  }

  /** The attributes that are not plain. A text that Hibernate does not accept for them is a 400. */
  private Predicate compareAsItComes(
      Path<?> attribute, Object value, Function<Object, Predicate> comparison) {
    checkConverter(attribute);
    try {
      return comparison.apply(value);
    } catch (SemanticException | CoercionException e) {
      if (this.searchCriteria.getValue() instanceof String) {
        throw invalidValue();
      }
      throw e;
    }
  }

  /** A number that the converter cannot store, such as NaN, would fail when the query runs. */
  @SuppressWarnings("unchecked")
  private void checkConverter(Path<?> attribute) {
    if (!(this.searchCriteria.getValue() instanceof String text)
        || !isNumber(attribute.getJavaType())
        || !(converter(attribute) instanceof JpaAttributeConverter<?, ?> converter)) {
      return;
    }
    try {
      Object number =
          DefaultConversionService.getSharedInstance()
              .convert(text, ClassUtils.resolvePrimitiveIfNecessary(attribute.getJavaType()));
      ((JpaAttributeConverter<Object, ?>) converter).toRelationalValue(number);
    } catch (ConversionException e) {
      // Hibernate converts it its own way
    } catch (RuntimeException e) {
      if (e instanceof NumberFormatException || e.getCause() instanceof NumberFormatException) {
        throw invalidValue();
      }
    }
  }

  /** The text, as the type of the plain attribute; if it cannot be one, a 400. */
  private Object plainValue(Path<?> attribute, CriteriaBuilder criteriaBuilder) {
    checkComparable(attribute);
    Class<?> type = attributeType(attribute);
    Object value = OTHER_TIMES.contains(type) ? timeValue(type) : attributeValue(type);
    if (!fitsInDatabase(value, dialect(criteriaBuilder)) || hasWrongElements(attribute, value)) {
      throw invalidValue();
    }
    return value;
  }

  /** One of {@link #OTHER_TIMES}. Null, which finds nothing, if the text is blank. */
  private Object timeValue(Class<?> type) {
    String text = this.searchCriteria.getValue().toString();
    try {
      if (type == LocalTime.class) {
        return TimeUtil.parseLocalTime(text);
      }
      if (type == LocalDateTime.class) {
        return TimeUtil.parseLocalDateTime(text);
      }
      OffsetDateTime time = TimeUtil.parseOffsetDateTime(text);
      if (time == null) {
        return null;
      }
      if (type == ZonedDateTime.class) {
        return time.toZonedDateTime();
      }
      if (time.toInstant().isAfter(LAST_DAY)) {
        throw invalidValue(); // Hibernate could not convert it to a date in UTC
      }
      return time.toInstant();
    } catch (UnexpectedException e) {
      throw invalidValue();
    }
  }

  /**
   * Whether it is a list for an array column with elements of another type: the text only gives texts.
   * Hibernate would fail when the query runs, except with elements that it stores serialized.
   */
  private static boolean hasWrongElements(Path<?> attribute, Object value) {
    if (!(value instanceof Collection<?> elements)
        || !(mapping(attribute) instanceof BasicPluralType<?, ?> array)
        || array.getJdbcType().getDdlTypeCode() != SqlTypes.ARRAY) {
      return false;
    }
    JavaType<?> type = array.getElementType().getJavaTypeDescriptor();
    return !(type instanceof SerializableJavaType) && !elements.stream().allMatch(type::isInstance);
  }

  /**
   * The declared type of the attribute. When it says nothing, as in the id of a generic superclass,
   * which is declared {@code Serializable}, the one that the entity gives it.
   */
  private static Class<?> attributeType(Path<?> attribute) {
    Class<?> declared = attribute.getJavaType();
    boolean vague = declared != String.class && declared.isAssignableFrom(String.class);
    return vague && attribute instanceof SqmPath<?> path
        ? path.getExpressible().getExpressibleJavaType().getJavaTypeClass()
        : declared;
  }

  /** The databases refuse the whole query, instead of finding nothing, beyond these limits. */
  private static boolean fitsInDatabase(Object value, Dialect dialect) {
    if (value instanceof BigDecimal number) {
      return dialect instanceof PostgreSQLDialect
          ? number.scale() <= POSTGRESQL_DECIMALS
          : Math.abs((long) number.precision() - number.scale()) <= H2_DIGITS
              && number.scale() <= H2_DIGITS;
    }
    boolean date = value instanceof LocalDate || value instanceof java.sql.Date;
    LocalDateTime time = timeOf(value);
    if (time == null) {
      return true;
    }
    if (dialect instanceof PostgreSQLDialect) {
      return time.getYear() >= -4712 && time.getYear() <= (date ? 5874897 : 294276);
    }
    return !(dialect instanceof MySQLDialect) || time.getYear() <= 9999;
  }

  /** As it is sent to the database: in UTC except for a {@code Date}. Null if it is not a date. */
  private static LocalDateTime timeOf(Object value) {
    if (value instanceof LocalDate date) {
      return date.atStartOfDay();
    }
    if (value instanceof LocalDateTime time) {
      return time;
    }
    if (value instanceof Date date) {
      return new Timestamp(date.getTime()).toLocalDateTime();
    }
    Instant instant =
        value instanceof OffsetDateTime time
            ? time.toInstant()
            : value instanceof ZonedDateTime time
                ? time.toInstant()
                : value instanceof Instant time ? time : null;
    if (instant == null) {
      return null;
    }
    return instant.isAfter(LAST_DAY) ? LocalDateTime.MAX : LocalDateTime.ofInstant(instant, UTC);
  }

  /** Not so the enum types of PostgreSQL, which it does not compare with a text. */
  private static boolean isStoredAsText(Path<?> attribute) {
    JdbcMapping mapping = mapping(attribute);
    return mapping != null
        && mapping.getJdbcType().isStringLike()
        && mapping.getJdbcType().getDdlTypeCode() != SqlTypes.NAMED_ENUM;
  }

  /**
   * Compares a plain attribute with the text. Numbers, and what the database stores as text, such as
   * enums stored by name, are compared with the text as it came. For the others, it is converted to the
   * type of the attribute.
   */
  private Predicate compare(
      Path<?> attribute, CriteriaBuilder criteriaBuilder, Function<Object, Predicate> comparison) {
    checkComparable(attribute);
    String text = this.searchCriteria.getValue().toString();
    JdbcMapping mapping = mapping(attribute);
    Class<?> type = attribute.getJavaType();
    if (mapping != null
        && mapping.getJdbcType().getDdlTypeCode() == SqlTypes.ENUM
        && dialect(criteriaBuilder) instanceof H2Dialect
        && type.isEnum()
        && !isConstantName(type, text)) {
      throw invalidValue(); // H2 refuses to compare its ENUM columns with other texts
    }
    if (isNumber(type) || isStoredAsText(attribute)) {
      try {
        return comparison.apply(text);
      } catch (HibernateException e) {
        // It only accepts a value of the type of the attribute
      }
    }
    return comparison.apply(plainValue(attribute, criteriaBuilder));
  }

  private static JdbcMapping mapping(Path<?> attribute) {
    return attribute instanceof SqmPath<?> path
            && path.getExpressible().getSqmType() instanceof JdbcMapping mapping
        ? mapping
        : null;
  }

  private static boolean isNumber(Class<?> type) {
    return Number.class.isAssignableFrom(ClassUtils.resolvePrimitiveIfNecessary(type));
  }

  /** Collections have no single value to compare. */
  private void checkComparable(Path<?> attribute) {
    if (attribute.getModel() instanceof PluralAttribute) {
      throw invalidValue();
    }
  }

  private static boolean isConstantName(Class<?> type, String text) {
    return Arrays.stream(type.getEnumConstants())
        .anyMatch(constant -> ((Enum<?>) constant).name().equalsIgnoreCase(text.trim()));
  }

  private Predicate greaterThanPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    Path<Comparable<Object>> attribute = root.get(this.searchCriteria.getKey());
    Expression<Comparable<Object>> compared = jsonAsText(attribute, criteriaBuilder);
    Function<Object, Predicate> comparison =
        value -> criteriaBuilder.greaterThanOrEqualTo(compared, comparable(value));
    if (isPlain(attribute)) {
      return compareInOrder(attribute, criteriaBuilder, comparison);
    }
    Class<?> javaType = attribute.getJavaType();
    if (javaType == OffsetDateTime.class) {
      OffsetDateTime value =
          searchCriteria.getValue() instanceof String
              ? (OffsetDateTime) attributeValue(javaType)
              : (OffsetDateTime) searchCriteria.getValue();
      return criteriaBuilder.greaterThanOrEqualTo(root.get(this.searchCriteria.getKey()), value);
    } else if (javaType == LocalDate.class) {
      LocalDate localDate =
          searchCriteria.getValue() instanceof String
              ? (LocalDate) attributeValue(javaType)
              : (LocalDate) searchCriteria.getValue();
      return criteriaBuilder.greaterThanOrEqualTo(
          root.get(this.searchCriteria.getKey()), localDate);
    } else {
      return compareAsItComes(attribute, searchCriteria.getValue().toString(), comparison);
    }
  }

  private Predicate lessThanPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    Path<Comparable<Object>> attribute = root.get(this.searchCriteria.getKey());
    Expression<Comparable<Object>> compared = jsonAsText(attribute, criteriaBuilder);
    Function<Object, Predicate> comparison =
        value -> criteriaBuilder.lessThanOrEqualTo(compared, comparable(value));
    if (isPlain(attribute)) {
      return compareInOrder(attribute, criteriaBuilder, comparison);
    }
    Class<?> javaType = attribute.getJavaType();
    if (javaType == OffsetDateTime.class) {
      OffsetDateTime value =
          searchCriteria.getValue() instanceof String
              ? (OffsetDateTime) attributeValue(javaType)
              : (OffsetDateTime) searchCriteria.getValue();
      return criteriaBuilder.lessThanOrEqualTo(root.get(this.searchCriteria.getKey()), value);
    } else if (javaType == LocalDate.class) {
      LocalDate localDate =
          searchCriteria.getValue() instanceof String
              ? (LocalDate) attributeValue(javaType)
              : (LocalDate) searchCriteria.getValue();
      return criteriaBuilder.lessThanOrEqualTo(root.get(this.searchCriteria.getKey()), localDate);
    } else {
      return compareAsItComes(attribute, searchCriteria.getValue().toString(), comparison);
    }
  }

  /** Dates are always compared as dates: how they are stored may not even be in order. */
  private Predicate compareInOrder(
      Path<?> attribute, CriteriaBuilder criteriaBuilder, Function<Object, Predicate> comparison) {
    Class<?> type = attribute.getJavaType();
    return type == OffsetDateTime.class || type == LocalDate.class || OTHER_TIMES.contains(type)
        ? comparison.apply(plainValue(attribute, criteriaBuilder))
        : compare(attribute, criteriaBuilder, comparison);
  }

  @SuppressWarnings("unchecked")
  private Comparable<Object> comparable(Object value) {
    if (value != null && !(value instanceof Comparable)) {
      throw invalidValue(); // such as the bytes of a file
    }
    return (Comparable<Object>) value;
  }

  private Predicate isNullPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder.isNull(root.get(this.searchCriteria.getKey()));
  }

  private Predicate isNotNullPredicate(Root<E> root, CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder.isNotNull(root.get(this.searchCriteria.getKey()));
  }
}
