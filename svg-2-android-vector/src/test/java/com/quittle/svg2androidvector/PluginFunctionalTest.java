package com.quittle.svg2androidvector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Runs the example Android project in place with Gradle TestKit. Each build
 * gets a fresh temporary build directory (via test-init.gradle), project
 * cache, and TestKit directory. Test inputs are system properties, which
 * the example's build and settings scripts read.
 */
public class PluginFunctionalTest {
    private static final Path EXAMPLE_DIR =
            Path.of(System.getProperty("exampleProjectDir"));
    private static final String ASSEMBLE = "assemble";

    @TempDir
    Path tempDir;

    // setup-android-sdk writes local.properties into the example root,
    // pointing at the build directory's SDK. Move any existing file aside
    // so each build creates a fresh one, and restore it afterwards.
    @BeforeEach
    public void setUp() throws IOException {
        Path localProperties = EXAMPLE_DIR.resolve("local.properties");
        if (Files.exists(localProperties)) {
            Files.move(localProperties, tempDir.resolve(localProperties.getFileName()));
        }
    }

    @AfterEach
    public void tearDown() throws IOException {
        Path localProperties = EXAMPLE_DIR.resolve("local.properties");
        Path saved = tempDir.resolve(localProperties.getFileName());
        Files.deleteIfExists(localProperties);
        if (Files.exists(saved)) {
            Files.move(saved, localProperties);
        }
    }

    private GradleRunner runner(String... arguments) {
        List<String> args = new ArrayList<>(List.of(arguments));
        args.addAll(
                List.of(
                        "--stacktrace",
                        "--init-script",
                        EXAMPLE_DIR.resolve("test-init.gradle").toString(),
                        "--project-cache-dir",
                        tempDir.resolve("project-cache").toString(),
                        "-DTEST_PLUGIN_VERSION=" + System.getProperty("pluginVersion"),
                        "-DTEST_BUILD_DIR=" + tempDir.resolve("build")));
        return GradleRunner.create()
                .withProjectDir(EXAMPLE_DIR.toFile())
                .withTestKitDir(tempDir.resolve("testkit").toFile())
                .withArguments(args)
                .forwardOutput();
    }

    private Path output(String relativePath) {
        return tempDir.resolve("build/android-vector-resources").resolve(relativePath);
    }

    private void assertFileHash(String relativePath, String expectedHash)
            throws IOException, NoSuchAlgorithmException {
        Path file = output(relativePath);
        assertTrue(Files.isRegularFile(file), file + " does not exist");
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        assertEquals(expectedHash, HexFormat.of().formatHex(digest), relativePath);
    }

    // Each distinct SVG's conversion is hashed once; the remaining checks
    // are that the right folders are picked up per variant/flavor and named
    // right: base (test, checklist, checklist-en), the special flavor's
    // override of test, androidTest (android), and the flavor-only drawable
    // from the active layout (take_a_bath from res, elk from svgres), with
    // the inactive layout's drawable absent.
    private void assertOutputs(String extraDrawable, String extraHash, String unusedDrawable)
            throws IOException, NoSuchAlgorithmException {
        String extra = "drawable/" + extraDrawable + ".xml";
        String unused = "drawable/" + unusedDrawable + ".xml";
        Map<String, String> conversions =
                Map.of(
                        "internalNormalRelease/drawable/test.xml",
                                "7c29d5922129a1cb5a267c01b45d5fd4973f3a632bdb0101895b2101964faa10",
                        "internalSpecialRelease/drawable/test.xml",
                                "a9354fad6e23c8895963280d3db8ba764f646e63aeb32e786f78dd03f4ddf88b",
                        "prodNormalRelease/drawable-en/checklist.xml",
                                "e568100119e06ff907d2bbdabd3d07c0744ee911c2f2191d13abaf5498b77f10",
                        "internalNormalDebugAndroidTest/drawable/android.xml",
                                "25d1c815ef09f97e140257dfaf69651fcc0aa65953438c587b7327e07e10191d",
                        "internalNormalRelease/" + extra, extraHash);
        for (Map.Entry<String, String> conversion : conversions.entrySet()) {
            assertFileHash(conversion.getKey(), conversion.getValue());
        }
        assertTrue(
                Files.isRegularFile(output("prodNormalRelease/drawable/checklist.xml")));
        assertTrue(
                Files.isRegularFile(
                        output("prodNormalRelease/" + extra)));
        assertFalse(
                Files.exists(
                        output("internalNormalRelease/" + unused)));
    }

    @Test
    public void defaultBuild() throws IOException, NoSuchAlgorithmException {
        runner(ASSEMBLE, "assembleAndroidTest").build();
        assertOutputs(
                "take_a_bath",
                "5ae805f046c1c0288860f9c822fbc2e9cc51844238d39b1bfaf71368450d8513",
                "elk");
    }

    @Test
    public void svgResDirBuild() throws IOException, NoSuchAlgorithmException {
        runner(ASSEMBLE, "assembleAndroidTest", "-DTEST_SVG_RES_DIR_NAME=svgres").build();
        assertOutputs(
                "elk",
                "9926c1e465fc4d2e15c8e456feada457a413379d0e52c85fa9229b293a910369",
                "take_a_bath");
    }

    @Test
    public void onlyFinalSvgExtensionIsReplaced() {
        runner(
                        "ConvertSvgToXml-internalNormalRelease",
                        "-DALTERNATIVE_RES_DIR=alternative_res/dotted_svg")
                .build();
        Path drawable = output("internalNormalRelease/drawable");
        assertTrue(
                Files.isRegularFile(
                        drawable.resolve("com.app.svgprovider.image-myimage.xml")));
    }

    @Test
    public void oldestSupportedAgpAndGradleBuild() {
        // AGP 8.10 with Gradle 8.11.1, the oldest supported combination.
        runner(
                        ASSEMBLE,
                        "-DTEST_AGP_VERSION=8.10.0",
                        "-DTEST_COMPILE_SDK=35",
                        "-DTEST_TARGET_SDK=35")
                .withGradleVersion("8.11.1")
                .build();
        assertTrue(
                Files.isRegularFile(output("prodNormalRelease/drawable-en/checklist.xml")));
    }

    @Test
    public void nonexistentSvgResDirFails() {
        String output =
                runner(ASSEMBLE, "-DTEST_SVG_RES_DIR_NAME=svgresinvalid")
                        .buildAndFail()
                        .getOutput();
        assertTrue(output.contains("was not found in the application's resource sets"));
    }

    // The main test.svg only partially converts (unsupported text and font
    // elements), so it fails only when failOnWarning is on. This isolates
    // the warning branch; the bad directories below are complete failures
    // that throw regardless of the flag, so they run with it off to fail
    // for the right reason.
    @Test
    public void partialConversionFailsWhenFailOnWarning() {
        runner(ASSEMBLE, "-DFAIL_ON_WARNING=true").buildAndFail();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "alternative_res/empty_svg",
                "alternative_res/invalid_svg",
                "alternative_res/not_svg"
            })
    public void badAlternativeResDirFails(String alternativeResDir) {
        runner(
                        ASSEMBLE,
                        "-DFAIL_ON_WARNING=false",
                        "-DALTERNATIVE_RES_DIR=" + alternativeResDir)
                .buildAndFail();
    }
}
