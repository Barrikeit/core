package dev.barrikeit.core.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.data.domain.PageRequest;

/** The queries for each database, taken from Hibernate just before they are sent to H2. */
class DialectTest {

  private static final List<String> QUERIES = new CopyOnWriteArrayList<>();

  public static class Recorder implements StatementInspector {
    @Override
    public String inspect(String sql) {
      QUERIES.add(sql);
      return sql;
    }
  }

  private static String query(String database, String search) {
    try (var context =
        new SpringApplicationBuilder(TestApp.class)
            .web(WebApplicationType.NONE)
            .run(
                "--spring.datasource.url=jdbc:h2:mem:" + database + ";MODE=" + database,
                "--spring.jpa.database-platform=org.hibernate.dialect." + database + "Dialect",
                "--spring.jpa.hibernate.ddl-auto=none",
                "--spring.jpa.properties.hibernate.session_factory.statement_inspector="
                    + Recorder.class.getName())) {
      QUERIES.clear();
      try {
        context.getBean(TestApp.PersonSearch.class).search(PageRequest.of(0, 5), search);
      } catch (RuntimeException e) {
        // There are no tables: only the text of the query matters
      }
      assertThat(QUERIES).hasSize(1);
      return QUERIES.get(0);
    }
  }

  @Test
  void onlyPostgreSqlUsesUnaccent() {
    assertThat(query("PostgreSQL", "name:ana"))
        .contains("lower(unaccent(p1_0.name)) like unaccent(");
    assertThat(query("MySQL", "name:ana")).contains("lower(p1_0.name) like '%ana%'");
  }

  @Test
  void wildcardsAreEscapedForEachDatabase() {
    assertThat(query("PostgreSQL", "name:5%_#\\")).contains("'%5#%#_##\\%'").contains("escape '#'");
    // unaccent makes them ordinary ones, after they are escaped
    assertThat(query("PostgreSQL", "name:\uFF05\uFF3F\uFF03"))
        .contains("'%#\uFF05#\uFF3F#\uFF03%'");
    assertThat(query("MySQL", "name:5%\uFF05\\")).contains("like '%5#%\uFF05\\\\%' escape '#'");
    assertThat(query("MySQL", "team:5%")).contains("escape '#'");
  }

  @Test
  void exactMatchesAreCaseSensitiveOnMySqlToo() {
    assertThat(query("PostgreSQL", "name=Ana")).contains("where p1_0.name=?");
    assertThat(query("MySQL", "name=Ana"))
        .contains("p1_0.name=?")
        .contains(
            "cast(convert(p1_0.name using utf8mb4) as binary)"
                + "=cast(convert('Ana' using utf8mb4) as binary)");
    assertThat(query("MySQL", "age=5")).doesNotContain("binary");
  }
}
