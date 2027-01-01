package com.quittle.svg2androidvector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Runs the example Android project in place with Gradle TestKit. Each build
 * gets a fresh temporary build directory (via test-init.gradle) and project
 * cache, so outputs never carry over between tests and the example tree
 * stays clean. The per-test TestKit directory lives under this project's
 * build directory rather than the @TempDir: the TestKit daemon outlives
 * each build and keeps writing its registry and cache-cleanup files there,
 * which races JUnit's deletion of the @TempDir. Test inputs are system
 * properties, which the example's build and settings scripts read.
 */
public class PluginFunctionalTest {
    private static final Path EXAMPLE_DIR =
            Path.of(System.getProperty("exampleProjectDir"));
    private static final String ASSEMBLE = "assemble";
    private static final String BASE_HASH =
            "0f31937f6b435e314dfdadafc9853536b90dd6d5815a487be659c9e34b8ce4d3";

    // The two resource layouts the example project can build with. Each
    // has a flavor-only drawable the other layout lacks, and the
    // prod+normal override of base only exists in res, so svgres builds
    // fall back to base there.
    private enum Layout {
        // RES passes no property, covering the default svgResDirName.
        RES(
                List.of(ASSEMBLE, "assembleAndroidTest"),
                "res_only",
                "svgres_only",
                "5750f151a881f48f89e51d83675c8176b28a29c6c8b0fe0beb706772ae11b04c",
                "47f15130f4c225cef8597e68bc3af4f2202253ce79068dae0df699da8d4b56c9"),
        SVGRES(
                List.of(ASSEMBLE, "assembleAndroidTest", "-DTEST_SVG_RES_DIR_NAME=svgres"),
                "svgres_only",
                "res_only",
                "4741a89471aa26acba57abe7e3913d975ebcc46923ac2c2678dd779be6c6a16f",
                BASE_HASH);

        final List<String> arguments;
        final String activeDrawable;
        final String inactiveDrawable;
        final String activeHash;
        final String prodBaseHash;

        Layout(
                List<String> arguments,
                String activeDrawable,
                String inactiveDrawable,
                String activeHash,
                String prodBaseHash) {
            this.arguments = arguments;
            this.activeDrawable = activeDrawable;
            this.inactiveDrawable = inactiveDrawable;
            this.activeHash = activeHash;
            this.prodBaseHash = prodBaseHash;
        }
    }

    @TempDir
    Path tempDir;

    // setup-android-sdk writes local.properties into the example root,
    // pointing at the build directory's SDK. Move any existing file aside
    // so each build creates a fresh one, and restore it afterwards.
    @BeforeEach
    public void setUp() {
        Path localProperties = EXAMPLE_DIR.resolve("local.properties");
        if (Files.exists(localProperties)) {
            move(localProperties, tempDir.resolve(localProperties.getFileName()));
        }
    }

    @AfterEach
    public void tearDown() {
        Path localProperties = EXAMPLE_DIR.resolve("local.properties");
        Path saved = tempDir.resolve(localProperties.getFileName());
        try {
            Files.deleteIfExists(localProperties);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (Files.exists(saved)) {
            move(saved, localProperties);
        }
    }

    private static void move(Path from, Path to) {
        try {
            Files.move(from, to);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private GradleRunner runner(String... arguments) {
        return runner(List.of(arguments));
    }

    private GradleRunner runner(List<String> arguments) {
        List<String> args = new ArrayList<>(arguments);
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
                .withTestKitDir(
                        Path.of("build/testkit", UUID.randomUUID().toString())
                                .toAbsolutePath()
                                .toFile())
                .withArguments(args)
                .forwardOutput();
    }

    private Path output(String relativePath) {
        return tempDir.resolve("build/android-vector-resources").resolve(relativePath);
    }

    private void assertFileHash(String relativePath, String expectedHash) {
        Path file = output(relativePath);
        assertTrue(Files.isRegularFile(file), file + " does not exist");
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        assertEquals(expectedHash, HexFormat.of().formatHex(digest), relativePath);
    }

    // Each distinct SVG's conversion is hashed once; the remaining checks
    // are that the right folders are picked up per variant/flavor and named
    // right, with the inactive layout's drawable absent.
    @ParameterizedTest
    @EnumSource(Layout.class)
    public void build(Layout layout) {
        runner(layout.arguments).build();
        Map.of(
                        "internalNormalRelease/drawable/base.xml", BASE_HASH,
                        "internalSpecialRelease/drawable/base.xml",
                                "8d11c52f8e2ca1492bddf5660b48aa616790add49a95691a9921a836e35a41bb",
                        "prodNormalRelease/drawable/base.xml", layout.prodBaseHash,
                        "prodNormalRelease/drawable/locale.xml",
                                "94983239bb31f2668f65a35920021b346ea7d1bfa5c768dc4516ba88dfd3d736",
                        "prodNormalRelease/drawable-en/locale.xml",
                                "ba7ed39bf2f262cff68641fc2682c4e6b1e7d1287017cdae37e13e810966f866",
                        "internalNormalDebugAndroidTest/drawable/android_test.xml",
                                "5ad7886d8acd6b74df76746771d24b0e8d347ffa37c341d6d69f02b9db972696",
                        "internalNormalRelease/drawable/" + layout.activeDrawable + ".xml",
                                layout.activeHash)
                .forEach(this::assertFileHash);
        assertExists("prodNormalRelease/drawable/" + layout.activeDrawable + ".xml");
        assertAbsent("internalNormalRelease/drawable/" + layout.inactiveDrawable + ".xml");
    }

    private void assertExists(String relativePath) {
        assertTrue(Files.isRegularFile(output(relativePath)), relativePath);
    }

    private void assertAbsent(String relativePath) {
        assertFalse(Files.exists(output(relativePath)), relativePath);
    }

    @Test
    public void onlyFinalSvgExtensionIsReplaced() {
        runner(
                        "ConvertSvgToXml-internalNormalRelease",
                        "-DALTERNATIVE_RES_DIR=alternative_res/dotted_svg")
                .build();
        assertExists(
                "internalNormalRelease/drawable/com.app.svgprovider.image-myimage.xml");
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
        assertExists("prodNormalRelease/drawable-en/locale.xml");
    }

    @Test
    public void nonexistentSvgResDirFails() {
        String output =
                runner(ASSEMBLE, "-DTEST_SVG_RES_DIR_NAME=svgresinvalid")
                        .buildAndFail()
                        .getOutput();
        assertTrue(output.contains("was not found in the application's resource sets"));
    }

    // The base base.svg only partially converts (unsupported text element),
    // so it fails only when failOnWarning is on. This isolates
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
