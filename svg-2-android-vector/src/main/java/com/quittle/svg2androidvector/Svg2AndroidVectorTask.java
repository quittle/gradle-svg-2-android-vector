package com.quittle.svg2androidvector;

import com.android.ide.common.vectordrawable.Svg2Vector;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.TaskExecutionException;

import org.gradle.work.DisableCachingByDefault;

/**
 * Converts every SVG in a component's {@code raw&#42;} resource directories to
 * Android vector drawables in the matching {@code drawable&#42;} directories
 * under the output directory. Resource directories are scanned in the order
 * given, highest priority first, so the first SVG with a given qualifier and
 * file name wins over the same file in lower-priority resource sets.
 */
@SuppressWarnings({"PMD.BeanMembersShouldSerialize", "PMD.DataflowAnomalyAnalysis"})
@DisableCachingByDefault(because = "This task transforms SVG to Android Vector which is fast enough")
public abstract class Svg2AndroidVectorTask extends DefaultTask {
    private static final String ANDROID_RESOURCES_DIR_NAME_RAW = "raw";
    private static final String ANDROID_RESOURCES_DIR_NAME_DRAWABLE = "drawable";
    private static final String SVG_FILE_EXTENSION = ".svg";
    private static final String XML_FILE_EXTENSION = ".xml";

    /**
     * Default constructor.
     */
    public Svg2AndroidVectorTask() {
        super();
    }

    /**
     * The directories to scan for {@code raw&#42;/*.svg} files, highest
     * priority first. These are the component's resource directories, or the
     * alternate SVG directories next to them when {@code svgResDirName} is set.
     * @return The directories to scan.
     */
    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract ConfigurableFileCollection getResourceDirectories();

    /**
     * Whether or not to fail the task if only part of an SVG could be
     * converted.
     * @return Whether or not to fail the task on conversion warnings.
     */
    @Input
    public abstract Property<Boolean> getFailOnWarning();

    /**
     * Output directory for lazy linking in addGeneratedSourceDirectory().
     * @return The generated resource directory for this component.
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * Convert SVGs.
     */
    @TaskAction
    public void action() {
        final File outputDirectory = getOutputDirectory().get().getAsFile();
        try {
            deleteContents(outputDirectory);
            Files.createDirectories(outputDirectory.toPath());
        } catch (final IOException e) {
            throw new TaskExecutionException(this, new IOException(
                    "Unable to prepare output directory: " + outputDirectory.getAbsolutePath(), e));
        }

        final Set<String> converted = new HashSet<>();
        for (final File resourceDirectory : getResourceDirectories()) {
            convertResourceDirectory(resourceDirectory, outputDirectory, converted);
        }
    }

    private void convertResourceDirectory(final File resourceDirectory,
                                          final File outputDirectory,
                                          final Set<String> converted) {
        for (final File rawDirectory : sortedChildren(resourceDirectory)) {
            final String rawDirectoryName = rawDirectory.getName();
            if (!rawDirectory.isDirectory() || !rawDirectoryName.startsWith(ANDROID_RESOURCES_DIR_NAME_RAW)) {
                continue;
            }
            // "raw-night" converts to "drawable-night"; "raw" to "drawable".
            final String qualifierSuffix = rawDirectoryName.startsWith(ANDROID_RESOURCES_DIR_NAME_RAW + "-")
                    ? rawDirectoryName.substring(ANDROID_RESOURCES_DIR_NAME_RAW.length()) : "";
            final File drawableDirectory = new File(
                    outputDirectory, ANDROID_RESOURCES_DIR_NAME_DRAWABLE + qualifierSuffix);
            for (final File svgFile : sortedChildren(rawDirectory)) {
                if (!svgFile.isFile() || !svgFile.getName().endsWith(SVG_FILE_EXTENSION)) {
                    continue;
                }
                // Resource directories are visited highest priority first, so
                // the first file with a qualifier and name wins.
                if (converted.add(qualifierSuffix + "/" + svgFile.getName())) {
                    convert(svgFile, new File(drawableDirectory,
                            svgFile.getName().replace(SVG_FILE_EXTENSION, XML_FILE_EXTENSION)));
                }
            }
        }
    }

    private void convert(final File svgFile, final File xmlFile) {
        try {
            mkdirs(xmlFile.getParentFile());
            try (final OutputStream os = Files.newOutputStream(xmlFile.toPath())) {
                // parseSvgToXml does not throw on error, it simply returns a log of what it
                // could not convert and
                // writes nothing out if it completely failed.
                final String errorLog;
                try {
                    errorLog = Svg2Vector.parseSvgToXml(svgFile.toPath(), os); // NOPMD - DataflowAnomalyAnalysis:DU
                } catch (final Exception e) {
                    throw new TaskExecutionException(this, new Exception("Unable to parse SVG file", e));
                }

                // Handle complete error where the SVG could not be converted at all.
                os.flush();
                if (xmlFile.length() == 0) {
                    throw new TaskExecutionException(this,
                            new RuntimeException(
                                    svgFile.getAbsolutePath() + " unable to be converted to Android vector: "
                                            + errorLog));
                }

                // Handle partial error where not everything could be converted but a drawable
                // was able to be created.
                if (getFailOnWarning().getOrElse(true) && errorLog.length() != 0) {
                    throw new TaskExecutionException(this, new RuntimeException(errorLog));
                }
            } catch (final IOException e) {
                throw new TaskExecutionException(this, new IOException("Unable to write out Android vector file", e));
            }
        } catch (final TaskExecutionException e) {
            delete(xmlFile);
            throw e;
        }
    }

    private static File[] sortedChildren(final File directory) {
        final File[] children = directory.listFiles();
        if (children == null) {
            return new File[0];
        }
        Arrays.sort(children, Comparator.comparing(File::getName));
        return children;
    }

    private static void deleteContents(final File directory) throws IOException {
        if (!directory.isDirectory()) {
            return;
        }
        final Path root = directory.toPath();
        final List<Path> paths = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root)) {
            stream.forEach(paths::add);
        }
        paths.sort(Comparator.reverseOrder());
        for (final Path path : paths) {
            if (!path.equals(root)) {
                Files.delete(path);
            }
        }
    }

    private void mkdirs(final File directory) throws TaskExecutionException {
        if (!directory.mkdirs() && !directory.isDirectory()) {
            throw new TaskExecutionException(this,
                new RuntimeException(
                    "Unable to make output directory: " + directory.getAbsolutePath()));
        }
    }

    @SuppressFBWarnings("RV_RETURN_VALUE_IGNORED_BAD_PRACTICE")
    private static void delete(final File file) {
        file.delete();
    }
}
