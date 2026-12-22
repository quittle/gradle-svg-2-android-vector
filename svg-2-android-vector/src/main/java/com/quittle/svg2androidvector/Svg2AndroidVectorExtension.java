package com.quittle.svg2androidvector;

import org.gradle.api.provider.Property;

/**
 * Provides configuration for the {@code Svg 2 Android Vector Plugin}.
 * Values are read lazily through the task inputs, so the extension may be
 * configured at any point during project evaluation.
 */
public abstract class Svg2AndroidVectorExtension {
    /**
     * Whether or not to fail the task when there are warnings converting the SVG.
     * If the SVG fails to convert entirely, then an empty XML file will be
     * generated, causing AAPT to complain. Defaults to {@code true}.
     * @return The fail-on-warning property.
     */
    public abstract Property<Boolean> getFailOnWarning();

    /**
     * Sets whether or not to fail the task when there are warnings converting
     * the SVG.
     * @param failOnWarning If the build should fail.
     */
    public void failOnWarning(final boolean failOnWarning) {
        getFailOnWarning().set(failOnWarning);
    }

    /**
     * Gets svgResDirName parameter for svg alternative resource directory where
     * plugin will search for raw directories with qualifiers.
     * @return The alternative resource directory name property.
     */
    public abstract Property<String> getSvgResDirName();

    /**
     * Sets svgResDirName parameter for svg alternative resource directory where
     * plugin will search for raw directories with qualifiers.
     * @param svgResDirName directory for svg resources.
     */
    public void svgResDirName(final String svgResDirName) {
        getSvgResDirName().set(svgResDirName);
    }
}
