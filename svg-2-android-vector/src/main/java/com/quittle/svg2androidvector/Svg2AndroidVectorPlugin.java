package com.quittle.svg2androidvector;

import com.android.build.api.variant.AndroidComponentsExtension;
import com.android.build.api.variant.Component;
import com.android.build.api.variant.SourceDirectories;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.GradleException;
import org.gradle.api.file.Directory;
import org.gradle.api.tasks.TaskProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Entry point for the project. This plugin will replace {@code res/raw&#42;/*.svg}
 * files with {@code res/drawable&#42;/*.xml}
 * files in the Android Vector format. This allows you check-in the SVG sources
 * for Android vector drawables.
 */
@SuppressWarnings("PMD.DataflowAnomalyAnalysis")
public class Svg2AndroidVectorPlugin implements Plugin<Project> {
    /**
     * The string used for the extension visible in consumers' {@code build.gradle}.
     */
    public static final String EXTENSION_NAME = "svg2androidVector";

    /**
     * The name of the root parent task for all the conversion tasks to be
     * dependencies of.
     */
    public static final String CONVERSION_PARENT_TASK_NAME = "ConvertSvgToXml";

    // Official and immutable Android plugin IDs
    private static final String ANDROID_APP_PLUGIN_ID = "com.android.application";
    private static final String ANDROID_LIB_PLUGIN_ID = "com.android.library";

    /**
     * Default constructor.
     */
    public Svg2AndroidVectorPlugin() {
    }

    @Override
    public void apply(final Project project) {
        final Svg2AndroidVectorExtension extension = project.getExtensions()
                .create(EXTENSION_NAME, Svg2AndroidVectorExtension.class);
        extension.getFailOnWarning().convention(true);

        project.getPlugins().withId(ANDROID_APP_PLUGIN_ID, plugin ->
            registerSvgFromVariantResources(project, extension)
        );
        project.getPlugins().withId(ANDROID_LIB_PLUGIN_ID, plugin ->
            registerSvgFromVariantResources(project, extension)
        );
    }

    private static void registerSvgFromVariantResources(final Project project, final Svg2AndroidVectorExtension extension) {
        AndroidComponentsExtension<?, ?, ?> androidComponents =
                project.getExtensions().getByType(AndroidComponentsExtension.class);

        androidComponents.onVariants(androidComponents.selector().all(), variant -> {
            final String svgResDirName = extension.getSvgResDirName().getOrNull();
            boolean svgResDirNameExists = false;

            // 1. Processing the resources of the main application
            svgResDirNameExists |= registerSvgTaskForComponent(project, extension, variant);

            // 2. Explicitly iterate over nested test components (androidTest)
            for (Component nestedComponent : variant.getNestedComponents()) {
                svgResDirNameExists |= registerSvgTaskForComponent(project, extension, nestedComponent);
            }
            if (svgResDirName != null && !svgResDirName.isEmpty() && !svgResDirNameExists) {
                throw new GradleException(
                    "Plugin: " + Svg2AndroidVectorPlugin.class.getSimpleName() + "\n" +
                    "Error: The directory '" + svgResDirName + "' specified by the value of the 'svgResDirName' parameter was not found in the application's resource sets." + "\n" +
                    "Please verify that the value is correct, or create a directory with that name within the resources."
                );
            }
        });
    }

    private static boolean registerSvgTaskForComponent(final Project project,
                                                       final Svg2AndroidVectorExtension extension,
                                                       final Component component) {
        final SourceDirectories.Layered variantRes = component.getSources().getRes();
        if (variantRes == null) {
            return false;
        }

        final String svgResDirName = extension.getSvgResDirName().getOrNull();
        final List<File> resources = resourceDirectories(variantRes);
        final List<File> svgDirectories;
        if (svgResDirName != null && !svgResDirName.isEmpty()) {
            svgDirectories = new ArrayList<>();
            for (final File resourceDirectory : resources) {
                svgDirectories.add(new File(resourceDirectory.getParentFile(), svgResDirName));
            }
        } else {
            svgDirectories = resources;
        }
        final String componentName = component.getName();
        final TaskProvider<Svg2AndroidVectorTask> taskProvider = project.getTasks().register(
                CONVERSION_PARENT_TASK_NAME + "-" + componentName,
                Svg2AndroidVectorTask.class, task -> {
                    task.getResourceDirectories().from(svgDirectories);
                    task.getFailOnWarning().convention(extension.getFailOnWarning());
                });
        variantRes.addGeneratedSourceDirectory(taskProvider, Svg2AndroidVectorTask::getOutputDirectory);
        // After addGeneratedSourceDirectory, which configures its own
        // location on the property and overwrites a registration-time value.
        taskProvider.configure(task -> task.getOutputDirectory().set(project.getLayout().getBuildDirectory()
                .dir("android-vector-resources/" + componentName)));

        return svgDirectories.stream().anyMatch(File::exists);
    }

    // Resource directories highest priority first, including generated
    // directories registered by other tasks. This task's own output is
    // not registered yet when this runs.
    private static List<File> resourceDirectories(final SourceDirectories.Layered res) {
        final List<File> directories = new ArrayList<>();
        for (final Collection<Directory> layer : res.getAll().get()) {
            for (final Directory directory : layer) {
                directories.add(directory.getAsFile());
            }
        }
        return directories;
    }
}
