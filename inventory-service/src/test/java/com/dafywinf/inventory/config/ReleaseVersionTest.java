package com.dafywinf.inventory.config;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;

import static org.assertj.core.api.Assertions.assertThat;

/** Where a promoted release image reports its version: the Swagger title and /actuator/info. No Spring. */
@Epic("Observability")
@Feature("Release Version")
class ReleaseVersionTest {

    @Test
    @Story("A release image shows its release version")
    void theSwaggerTitleUsesTheStampedReleaseVersion() {
        assertThat(OpenApiConfig.version("1.7.0")).isEqualTo("1.7.0");
    }

    @Test
    @Story("An unreleased run falls back to the jar version")
    void withoutAReleaseVersionTheSwaggerTitleFallsBackToTheJarVersionOrLocal() {
        // Tests run from target/classes, so there is no jar manifest: the fallback is "local"
        assertThat(OpenApiConfig.version("")).isEqualTo("local");
        assertThat(OpenApiConfig.version(null)).isEqualTo("local");
    }

    @Test
    @Story("A release image shows its release version")
    void actuatorInfoReportsTheReleaseVersion() {
        var builder = new Info.Builder();

        new ReleaseInfoContributor("1.7.0").contribute(builder);

        assertThat(builder.build().getDetails()).containsEntry("release", java.util.Map.of("version", "1.7.0"));
    }

    @Test
    @Story("An unreleased run falls back to the jar version")
    void actuatorInfoHasNoReleaseEntryWithoutAReleaseVersion() {
        var builder = new Info.Builder();

        new ReleaseInfoContributor("").contribute(builder);

        assertThat(builder.build().getDetails()).doesNotContainKey("release");
    }
}
