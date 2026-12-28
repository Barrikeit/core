package dev.barrikeit.core.springframework.data.entity;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import org.hibernate.annotations.IdGeneratorType;
import org.hibernate.boot.model.relational.Database;
import org.hibernate.boot.model.relational.SqlStringGenerationContext;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.engine.config.spi.ConfigurationService;
import org.hibernate.engine.config.spi.StandardConverters;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.generator.GeneratorCreationContext;
import org.hibernate.id.enhanced.LegacyNamingStrategy;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.hibernate.id.enhanced.SingleNamingStrategy;

/**
 * What {@code GenerationType.AUTO} did in Hibernate 6 with an id whose type is a parameter of the class:
 * a random UUID, or the sequence of the entity, according to the type that the entity gives it.
 * Hibernate 7 only looks at the declared type, so it would look for a sequence for the UUIDs too.
 *
 * <p>It goes on the id and not on the class. There, Hibernate would prefer the
 * {@code @SequenceGenerator} of an entity, which Hibernate 6 ignored, and the sequence would be another.
 */
@IdGeneratorType(IdOfItsType.Generator.class)
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
@interface IdOfItsType {

  class Generator extends SequenceStyleGenerator {

    /** With these, Hibernate's sequences go one by one and not in groups of 50. */
    private static final Set<String> ONE_BY_ONE =
        Set.of(
            LegacyNamingStrategy.STRATEGY_NAME,
            LegacyNamingStrategy.class.getName(),
            SingleNamingStrategy.STRATEGY_NAME,
            SingleNamingStrategy.class.getName());

    private boolean uuid;

    @Override
    public void configure(GeneratorCreationContext context, Properties parameters) {
      uuid = context.getType().getReturnedClass() == UUID.class;
      if (uuid) {
        return;
      }
      String naming =
          context
              .getServiceRegistry()
              .requireService(ConfigurationService.class)
              .getSetting(
                  AvailableSettings.ID_DB_STRUCTURE_NAMING_STRATEGY, StandardConverters.STRING);
      if (naming != null && ONE_BY_ONE.contains(naming)) {
        parameters.putIfAbsent(INCREMENT_PARAM, "1");
      }
      super.configure(context, parameters);
    }

    @Override
    public void registerExportables(Database database) {
      if (!uuid) {
        super.registerExportables(database);
      }
    }

    @Override
    public void initialize(SqlStringGenerationContext context) {
      if (!uuid) {
        super.initialize(context);
      }
    }

    @Override
    public Object generate(SharedSessionContractImplementor session, Object entity) {
      return uuid ? UUID.randomUUID() : super.generate(session, entity);
    }

    @Override
    public Class<?> getGeneratedType() {
      return uuid ? UUID.class : super.getGeneratedType();
    }

    @Override
    public boolean supportsBulkInsertionIdentifierGeneration() {
      return !uuid && super.supportsBulkInsertionIdentifierGeneration();
    }
  }
}
