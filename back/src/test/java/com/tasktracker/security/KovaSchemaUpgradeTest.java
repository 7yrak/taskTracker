package com.tasktracker.security;

import static org.junit.jupiter.api.Assertions.*;

import com.tasktracker.service.TaskBulkLoadService;
import com.tasktracker.service.TeamMemberService;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Las instancias KOVA no corren Flyway: su esquema lo mantiene Hibernate (ddl-auto=update) y no reciben
 * Capacidad, Configuración ni Incidentes. Este test arranca el perfil kova sobre una base anterior a V7
 * y comprueba que los módulos que sí existen en KOVA siguen funcionando sin tocar nada más.
 */
@SpringBootTest(properties={
 "spring.datasource.url=jdbc:h2:mem:kova-upgrade;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
 "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
 "spring.jpa.hibernate.ddl-auto=update","spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
 "spring.flyway.enabled=false",
 "spring.sql.init.mode=always","spring.sql.init.schema-locations=classpath:kova/legacy-schema.sql",
 "tasktracker.kova.ui-uri=http://127.0.0.1:8082/","tasktracker.kova.check-uri=http://127.0.0.1:9/check",
 "spring.security.oauth2.client.registration.kova.client-id=tt-11111111111111111111111111111111",
 "spring.security.oauth2.client.registration.kova.redirect-uri=http://127.0.0.1:8082/login/oauth2/code/kova",
 "spring.security.oauth2.client.provider.kova.authorization-uri=http://127.0.0.1:18090/oauth2/authorize",
 "spring.security.oauth2.client.provider.kova.token-uri=http://127.0.0.1:18090/oauth2/token",
 "spring.security.oauth2.client.provider.kova.jwk-set-uri=http://127.0.0.1:18090/oauth2/jwks",
 "spring.security.oauth2.client.provider.kova.issuer-uri=http://127.0.0.1:18090"})
@ActiveProfiles("kova")
class KovaSchemaUpgradeTest {
 @Autowired DataSource dataSource;
 @Autowired TeamMemberService members;
 @Autowired TaskBulkLoadService bulkLoad;

 private boolean exists(String table) throws SQLException {
  try(var c=dataSource.getConnection();var rs=c.getMetaData().getTables(null,null,table.toUpperCase(),null)){return rs.next();}
 }
 private boolean constraint(String name) throws SQLException {
  try(var c=dataSource.getConnection();var s=c.prepareStatement(
      "SELECT COUNT(*) FROM information_schema.table_constraints WHERE lower(constraint_name)=?")){
   s.setString(1,name);try(var rs=s.executeQuery()){rs.next();return rs.getInt(1)>0;}
  }
 }

 @Test void existingPeopleStayActiveAfterTheColumnIsAdded() {
  var previous=members.findAll().stream().filter(m->m.email().equals("previa@example.test")).findFirst().orElseThrow();
  assertTrue(previous.active());
 }

 @Test void bulkLoadTemplateWorksWithoutTheConfigurationTables() throws Exception {
  assertFalse(exists("catalog_option"));
  assertTrue(bulkLoad.template().length>0);
 }

 @Test void noModuleOutsideKovaCreatesSchemaHere() throws Exception {
  for(String table:java.util.List.of("flyway_schema_history","catalog_option","capacity_range","prod_incident"))
   assertFalse(exists(table),table);
 }

 @Test void startupDoesNotDropConstraintsInACustomerDatabase() throws Exception {
  assertTrue(constraint("reminders_status_check"));
 }
}
