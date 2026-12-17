package com.tasktracker.capacity;

import java.sql.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** La migracion V2 debe servir tanto para bases con capacity-v1 aplicado a mano como para bases sin nada de Capacidad. */
class CapacityMigrationTest {
    private static final String URL="jdbc:h2:mem:%s;MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
    private Flyway flyway(String db){
        return Flyway.configure().dataSource(URL.formatted(db),"sa","").locations("classpath:db/migration")
            .baselineOnMigrate(true).baselineVersion("1").load();
    }
    private void base(String db,boolean withV1) throws SQLException {
        try(var c=DriverManager.getConnection(URL.formatted(db),"sa","");var s=c.createStatement()){
            s.execute("CREATE TABLE projects(id bigint PRIMARY KEY)");
            s.execute("CREATE TABLE team_members(id bigint PRIMARY KEY,role varchar(255))");
            if(withV1)s.execute("CREATE TABLE capacity_rule(member_id bigint,project_id bigint,effective_date date,basis varchar(4),percentage integer)");
        }
    }
    private boolean exists(String db,String table) throws SQLException {
        try(var c=DriverManager.getConnection(URL.formatted(db),"sa","");var rs=c.getMetaData().getTables(null,null,table.toUpperCase(),null)){return rs.next();}
    }
    @Test void addsCapacityRangeOnADatabaseThatAlreadyHadAPartialCapacitySchema() throws Exception {
        base("mig_existing",true);
        assertEquals(8,flyway("mig_existing").migrate().migrationsExecuted);
        assertTrue(exists("mig_existing","capacity_range"));
        assertEquals(0,flyway("mig_existing").migrate().migrationsExecuted);
    }
    @Test void createsEveryCapacityTableOnADatabaseWithoutThem() throws Exception {
        base("mig_fresh",false);
        flyway("mig_fresh").migrate();
        for(var t:new String[]{"capacity_project","capacity_member","capacity_close","capacity_absence","capacity_rule","capacity_range","capacity_roster","catalog_option","capacity_default_week","prod_incident","prod_incident_log","app_theme"})assertTrue(exists("mig_fresh",t),t);
    }
}
