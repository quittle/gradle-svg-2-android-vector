package com.quittle.svg2androidvector;

import com.android.ide.common.vectordrawable.Svg2Vector;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Set;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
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
 * Converts every SVG in a component's raw resource directories to
 * Android vector drawables. Directories are scanned highest priority first,
 * so the first SVG with a given qualifier and file name wins.
 */
@DisableCachingByDefault(because = "This task transforms SVG to Android Vector which is fast enough")
public abstract class Svg2AndroidVectorTask extends DefaultTask {
    /**
     * @return Used to clear stale outputs.
     */
    @Inject
    protected abstract FileSystemOperations getFileSystemOperations();

    /**
     * The directories to scan for SVG files in raw directories, highest
     * priority first.
     * @return The directories to scan.
     */
    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract ConfigurableFileCollection getResourceDirectories();

    /**
     * Whether or not to fail the task if only part of the SVG could be
     *         converted.
     * @return Whether or not to fail the task if only part of the SVG could be
     *         converted.
     */
    @Input
    public abstract Property<Boolean> getFailOnWarning();

    /**
     * Output directory for lazy linking in addGeneratedSourceDirectory().
     * @return generated directory for task converting svg to xml.
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * Convert SVGs
     */
    @TaskAction
    public void action() {
        final File outputDirectory = getOutputDirectory().get().getAsFile();
        // Clear output directory so removed or renamed SVGs do not leave
        // stale drawables behind, without needing to run `clean`.
        getFileSystemOperations().delete(spec -> spec.delete(outputDirectory));

        final Set<String> converted = new HashSet<>();
        for (final File resourceDirectory : getResourceDirectories()) {
            convertResourceDirectory(resourceDirectory, outputDirectory, converted);
        }
    }

    private void convertResourceDirectory(final File resourceDirectory,
                                          final File outputDirectory,
                                          final Set<String> converted) {
        for (final File rawDirectory : children(resourceDirectory)) {
            final String rawDirectoryName = rawDirectory.getName();
            if (!rawDirectory.isDirectory() || !rawDirectoryName.startsWith("raw")) {
                continue;
            }
            final String qualifierSuffix = rawDirectoryName.startsWith("raw-")
                    ? rawDirectoryName.substring("raw".length()) : "";
            final File drawableDirectory = new File(outputDirectory, "drawable" + qualifierSuffix);
            for (final File svgFile : children(rawDirectory)) {
                if (!svgFile.isFile() || !svgFile.getName().endsWith(".svg")) {
                    continue;
                }
                if (converted.add(qualifierSuffix + "/" + svgFile.getName())) {
                    convert(svgFile, new File(drawableDirectory,
                            svgFile.getName().replaceFirst("\\.svg$", ".xml")));
                }
            }
        }
    }

    private void convert(final File svgFile, final File xmlFile) {
        try {
            mkdirs(xmlFile.getParentFile());
            try (final OutputStream os = new FileOutputStream(xmlFile)) {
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
                if (getFailOnWarning().get() && errorLog.length() != 0) {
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

    private static File[] children(final File directory) {
        final File[] children = directory.listFiles();
        return children == null ? new File[0] : children;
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
