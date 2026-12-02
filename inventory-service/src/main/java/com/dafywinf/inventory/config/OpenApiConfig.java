package com.dafywinf.inventory.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openApi(@Value("${APP_VERSION:}") String releaseVersion) {
        return new OpenAPI().info(new Info()
                .title("Inventory Service")
                .description("Holds stock per SKU and reserves it when an OrderPlaced event arrives.")
                .version(version(releaseVersion)));
    }

    /**
     * The version shown in the Swagger title. A released image carries its release version in {@code APP_VERSION},
     * stamped on when CI promotes the tested {@code sha-} image to {@code :<version>} without rebuilding the jar.
     * Otherwise it is the jar's own version from the manifest ({@code 0.0.0-sha.<commit>} for a CI build), or
     * "local" when run from an IDE or {@code mvn spring-boot:run}.
     */
    static String version(String releaseVersion) {
        if (releaseVersion != null && !releaseVersion.isBlank()) {
            return releaseVersion;
        }
        var jarVersion = OpenApiConfig.class.getPackage().getImplementationVersion();
        return jarVersion != null ? jarVersion : "local";
    }
}
