package com.quittle.svg2androidvector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * End-to-end validation of the plugin against the example Android project,
 * using Gradle TestKit. The example runs in place; each build redirects its
 * build directory (via the checked-in test-init.gradle and TEST_BUILD_DIR)
 * and project cache to a fresh temporary directory.
 */
public class PluginFunctionalTest {
    private static final String ASSEMBLE = "assemble";
    private static final String TEST_FILE_HASH =
            "7c29d5922129a1cb5a267c01b45d5fd4973f3a632bdb0101895b2101964faa10";
    private static final String ANDROID_FILE_HASH =
            "25d1c815ef09f97e140257dfaf69651fcc0aa65953438c587b7327e07e10191d";
    private static final String CHECKLIST_FILE_HASH =
            "e568100119e06ff907d2bbdabd3d07c0744ee911c2f2191d13abaf5498b77f10";
    private static final String TAKE_A_BATH_FILE_HASH =
            "5ae805f046c1c0288860f9c822fbc2e9cc51844238d39b1bfaf71368450d8513";
    private static final String SPECIAL_TEST_FILE_HASH =
            "a9354fad6e23c8895963280d3db8ba764f646e63aeb32e786f78dd03f4ddf88b";
    private static final String ELK_FILE_HASH =
            "9926c1e465fc4d2e15c8e456feada457a413379d0e52c85fa9229b293a910369";

    @TempDir
    Path tempDir;

    private Path exampleDir;
    private Path buildDir;
    private Path vectorResourcesDir;
    private Optional<String> savedLocalProperties;

    @BeforeEach
    public void setUp() throws IOException {
        exampleDir = Path.of(System.getProperty("exampleProjectDir"));
        // setup-android-sdk writes local.properties into the project root,
        // pointing at the build directory's SDK. Save any existing file so
        // each build creates a fresh one for its own build directory.
        Path localProperties = exampleDir.resolve("local.properties");
        savedLocalProperties =
                Files.exists(localProperties)
                        ? Optional.of(
                                Files.readString(localProperties, StandardCharsets.UTF_8))
                        : Optional.empty();
        Files.deleteIfExists(localProperties);
        buildDir = tempDir.resolve("build");
        vectorResourcesDir = buildDir.resolve("android-vector-resources");
    }

    @AfterEach
    public void tearDown() throws IOException {
        Path localProperties = exampleDir.resolve("local.properties");
        if (savedLocalProperties.isPresent()) {
            Files.writeString(
                    localProperties, savedLocalProperties.get(), StandardCharsets.UTF_8);
        } else {
            Files.deleteIfExists(localProperties);
        }
    }

    private GradleRunner runner(Map<String, String> envOverrides, String... tasks) {
        return runner(null, envOverrides, tasks);
    }

    private GradleRunner runner(
            String gradleVersion, Map<String, String> envOverrides, String... tasks) {
        Map<String, String> environment = new HashMap<>(System.getenv());
        environment.put("TEST_PLUGIN_VERSION", System.getProperty("pluginVersion"));
        environment.put("TEST_BUILD_DIR", buildDir.toString());
        environment.putAll(envOverrides);
        List<String> arguments = new ArrayList<>(Arrays.asList(tasks));
        arguments.add("--stacktrace");
        arguments.add("--init-script");
        arguments.add(exampleDir.resolve("test-init.gradle").toString());
        arguments.add("--project-cache-dir");
        arguments.add(buildDir.resolveSibling("project-cache").toString());
        GradleRunner runner =
                GradleRunner.create()
                        .withProjectDir(exampleDir.toFile())
                        .withTestKitDir(buildDir.resolveSibling("testkit").toFile())
                        .withEnvironment(environment)
                        .withArguments(arguments)
                        .forwardOutput();
        if (gradleVersion != null) {
            runner.withGradleVersion(gradleVersion);
        }
        return runner;
    }

    private void assertFileHash(String relativePath, String expectedHash)
            throws IOException, NoSuchAlgorithmException {
        Path file = vectorResourcesDir.resolve(relativePath);
        assertTrue(Files.isRegularFile(file), file + " does not exist");
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        StringBuilder hash = new StringBuilder();
        for (byte b : digest) {
            hash.append(String.format("%02x", b));
        }
        assertEquals(expectedHash, hash.toString());
    }

    private enum ExtraOutput {
        TAKE_A_BATH,
        ELK
    }

    private enum SuccessfulBuild {
        DEFAULT("default", Map.of(), ExtraOutput.TAKE_A_BATH),
        SVG_RES_DIR(
                "svgResDir", Map.of("TEST_SVG_RES_DIR_NAME", "svgres"), ExtraOutput.ELK);

        private final String name;
        private final Map<String, String> envOverrides;
        private final ExtraOutput extraOutput;

        SuccessfulBuild(
                String name, Map<String, String> envOverrides, ExtraOutput extraOutput) {
            this.name = name;
            this.envOverrides = envOverrides;
            this.extraOutput = extraOutput;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private void assertOutputs(ExtraOutput extraOutput)
            throws IOException, NoSuchAlgorithmException {
        assertTrue(Files.isDirectory(vectorResourcesDir));
        assertFileHash("internalNormalRelease/drawable/test.xml", TEST_FILE_HASH);
        assertFileHash(
                "internalNormalDebugAndroidTest/drawable/android.xml", ANDROID_FILE_HASH);
        assertFileHash("prodNormalRelease/drawable-en/checklist.xml", CHECKLIST_FILE_HASH);
        switch (extraOutput) {
            case TAKE_A_BATH:
                assertFileHash(
                        "internalNormalRelease/drawable/take_a_bath.xml",
                        TAKE_A_BATH_FILE_HASH);
                assertFileHash(
                        "prodNormalRelease/drawable/take_a_bath.xml", TAKE_A_BATH_FILE_HASH);
                break;
            case ELK:
                assertFileHash("internalNormalRelease/drawable/elk.xml", ELK_FILE_HASH);
                assertFileHash("prodNormalRelease/drawable/elk.xml", ELK_FILE_HASH);
                break;
        }
        assertFileHash("internalSpecialRelease/drawable/test.xml", SPECIAL_TEST_FILE_HASH);
    }

    @ParameterizedTest(name = "{0}Build")
    @EnumSource(SuccessfulBuild.class)
    public void successfulBuild(SuccessfulBuild build)
            throws IOException, NoSuchAlgorithmException {
        runner(build.envOverrides, ASSEMBLE, "assembleAndroidTest").build();
        assertOutputs(build.extraOutput);
    }

    @Test
    public void onlyFinalSvgExtensionIsReplaced() {
        runner(
                        Map.of("ALTERNATIVE_RES_DIR", "alternative_res/dotted_svg"),
                        "ConvertSvgToXml-internalNormalRelease")
                .build();
        Path drawable = vectorResourcesDir.resolve("internalNormalRelease/drawable");
        assertTrue(
                Files.isRegularFile(
                        drawable.resolve("com.app.svgprovider.image-myimage.xml")));
        assertFalse(
                Files.exists(drawable.resolve("com.app.xmlprovider.image-myimage.xml")));
    }

    @Test
    public void oldestSupportedAgpAndGradleBuild() {
        // AGP 8.10 with Gradle 8.11.1, the oldest supported combination.
        // The example has no res-source-dir workaround, so a green assemble
        // also proves the generated resources are merged via
        // addGeneratedSourceDirectory on AGP 8.10.
        runner(
                        "8.11.1",
                        Map.of(
                                "TEST_AGP_VERSION", "8.10.0",
                                "TEST_COMPILE_SDK", "35",
                                "TEST_TARGET_SDK", "35"),
                        ASSEMBLE)
                .build();
        assertTrue(
                Files.isRegularFile(
                        vectorResourcesDir.resolve(
                                "prodNormalRelease/drawable-en/checklist.xml")));
        assertTrue(
                Files.isRegularFile(
                        vectorResourcesDir.resolve(
                                "internalSpecialRelease/drawable/test.xml")));
    }

    @Test
    public void nonexistentSvgResDirFails() {
        runner(Map.of("TEST_SVG_RES_DIR_NAME", "svgresinvalid"), ASSEMBLE).buildAndFail();
    }

    // The shell script's build_with_failure took a FAIL_ON_WARNING argument
    // but always set it to true, so its false/true pairs were identical
    // runs. Each directory is run once here, preserving observable
    // coverage; honoring false is a separate behavior change.
    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "alternative_res/empty_svg",
                "alternative_res/invalid_svg",
                "alternative_res/not_svg"
            })
    public void badAlternativeResDirFails(String alternativeResDir) {
        runner(
                        Map.of(
                                "FAIL_ON_WARNING", "true",
                                "ALTERNATIVE_RES_DIR", alternativeResDir),
                        ASSEMBLE)
                .buildAndFail();
    }
}
