package com.dafywinf.inventory.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Adds {@code release.version} to /actuator/info when the image is a release. CI promotes the tested
 * {@code sha-<commit>} image to {@code :<version>} without rebuilding it, stamping the version on as
 * {@code APP_VERSION}; the jar's own {@code build.version} stays {@code 0.0.0-sha.<commit>}. Unreleased images and
 * local runs have no {@code release} entry.
 */
@Component
class ReleaseInfoContributor implements InfoContributor {

    private final String releaseVersion;

    ReleaseInfoContributor(@Value("${APP_VERSION:}") String releaseVersion) {
        this.releaseVersion = releaseVersion;
    }

    @Override
    public void contribute(Info.Builder builder) {
        if (releaseVersion != null && !releaseVersion.isBlank()) {
            builder.withDetail("release", Map.of("version", releaseVersion));
        }
    }
}
