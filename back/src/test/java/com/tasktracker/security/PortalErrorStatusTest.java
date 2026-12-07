package com.tasktracker.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Con servidor real: el reenvío a /error no existe en MockMvc. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"SHARED_PORTAL_KEY=" + PortalErrorStatusTest.KEY,
        "spring.datasource.url=jdbc:h2:mem:portal;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect", "spring.jpa.show-sql=false"})
class PortalErrorStatusTest extends AuthTestSupport {
    static final String KEY = "clave-de-portal-solo-para-pruebas-0123456789";
    @LocalServerPort int port;

    private HttpResponse<String> get(String path, boolean portal) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (portal) request.header("X-Shared-User", "tyrak").header("X-Shared-Key", KEY);
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void aRejectedRequestKeepsItsStatusInsteadOfEndingTheSession() throws Exception {
        assertEquals(404, get("/api/no-existe", true).statusCode());
        var invalid = get("/api/capacity/board?from=2027-01-02&to=2027-01-01", true);
        assertEquals(400, invalid.statusCode());
        assertTrue(invalid.body().contains("Rango fuera"), invalid.body());
    }

    @Test void withoutIdentityTheApiStillAsksToSignIn() throws Exception {
        assertEquals(401, get("/api/no-existe", false).statusCode());
        assertEquals(401, get("/api/projects", false).statusCode());
        assertEquals(401, get("/error", false).statusCode());
    }
}
