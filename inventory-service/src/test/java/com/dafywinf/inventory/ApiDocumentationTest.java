package com.dafywinf.inventory;

import io.qameta.allure.Description;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Step;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

@Epic("Inventory Management")
@Feature("API Documentation")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class ApiDocumentationTest implements SharedContainers {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    int port;

    @Test
    @Story("OpenAPI document published")
    @Description("Verifies that /v3/api-docs returns an OpenAPI 3 document titled 'Inventory Service'.")
    void openApiDocumentIsPublished() {
        var doc = fetchApiDocs();
        assertThat(doc.path("openapi").asString()).startsWith("3.");
        assertThat(doc.path("info").path("title").asString()).isEqualTo("Inventory Service");
        assertThat(doc.path("info").path("version").asString()).isNotBlank();
    }

    @Test
    @Story("REST endpoints documented")
    @Description("Verifies that every endpoint of the Inventory controller appears in the OpenAPI document.")
    void restEndpointsAreDocumented() {
        var paths = fetchApiDocs().path("paths");
        for (var path : new String[] {"/inventory", "/inventory/seed", "/inventory/{sku}"}) {
            assertThat(paths.has(path))
                    .as("Expected path '%s' in /v3/api-docs", path)
                    .isTrue();
        }
    }

    @Test
    @Story("Stock listing documented")
    @Description("Verifies that GET /inventory is documented with its page and size query parameters.")
    void stockListingIsDocumented() {
        var listStock = fetchApiDocs().path("paths").path("/inventory").path("get");
        assertThat(listStock.isMissingNode()).as("Expected GET /inventory in /v3/api-docs").isFalse();
        var parameters = new ArrayList<String>();
        listStock.path("parameters").forEach(p -> parameters.add(p.path("name").asString()));
        assertThat(parameters).contains("page", "size");
    }

    @Test
    @Story("Swagger UI available")
    @Description("Verifies that /swagger-ui.html leads to the Swagger UI page.")
    void swaggerUiIsServed() {
        var response = get("/swagger-ui.html");
        assertThat(response.body()).contains("Swagger UI");
    }

    @Test
    @Story("Swagger UI at the service root")
    @Description("Verifies that the service root (/) redirects to the Swagger UI page.")
    void serviceRootOpensSwaggerUi() {
        var response = get("/");
        assertThat(response.uri().getPath()).startsWith("/swagger-ui/");
        assertThat(response.body()).contains("Swagger UI");
    }

    @Test
    @Story("Running version published")
    @Description("Verifies that /actuator/info reports the build version and the Git commit the service was built from.")
    void runningVersionIsPublished() {
        var info = MAPPER.readTree(get("/actuator/info").body());
        assertThat(info.path("build").path("version").asString()).isNotBlank();
        assertThat(info.path("git").path("commit").path("id").asString()).isNotBlank();
    }

    // --- Allure Step Helpers ---

    @Step("GET /v3/api-docs and parse the OpenAPI document")
    private JsonNode fetchApiDocs() {
        return MAPPER.readTree(get("/v3/api-docs").body());
    }

    @Step("GET {path} and assert HTTP 200")
    private HttpResponse<String> get(String path) {
        var uri = URI.create("http://localhost:" + port + path);
        HttpResponse<String> response;
        try {
            response = HTTP.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new AssertionError("HTTP call to " + uri + " failed: " + e.getMessage(), e);
        }
        assertThat(response.statusCode())
                .as("Expected HTTP 200 from %s", uri)
                .isEqualTo(HttpStatus.OK.value());
        return response;
    }
}
