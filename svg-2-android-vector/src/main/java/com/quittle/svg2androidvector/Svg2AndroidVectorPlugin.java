package com.quittle.svg2androidvector;

import com.android.build.api.dsl.AndroidSourceSet;
import com.android.build.api.dsl.CommonExtension;
import com.android.build.api.variant.AndroidComponentsExtension;
import com.android.build.api.variant.Component;
import com.android.build.api.variant.SourceDirectories;
import com.android.build.api.variant.Variant;

import kotlin.Pair;

import org.gradle.api.GradleException;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.tasks.TaskProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Entry point for the project. This plugin will replace {@code res/raw&#42;/*.svg}
 * files with {@code res/drawable&#42;/*.xml}
 * files in the Android Vector format. This allows you check-in the SVG sources
 * for Android vector drawables.
 */
@SuppressWarnings({"PMD.DataflowAnomalyAnalysis", "rawtypes", "unchecked"})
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

    private static final String BUILD_DIR_RESOURCE_NAME = "android-vector-resources";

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

    private static void registerSvgFromVariantResources(final Project project,
                                                        final Svg2AndroidVectorExtension extension) {
        AndroidComponentsExtension<?, ?, ?> androidComponents =
                project.getExtensions().getByType(AndroidComponentsExtension.class);

        androidComponents.onVariants(androidComponents.selector().all(), variant -> {
            final CommonExtension android = project.getExtensions().findByType(CommonExtension.class);
            final NamedDomainObjectContainer<AndroidSourceSet> sourceSets =
                    android == null ? null : android.getSourceSets();
            final String svgResDirName = extension.getSvgResDirName().getOrNull();
            final boolean useAlternateSvgResDir = svgResDirName != null && !svgResDirName.isEmpty();
            boolean svgResDirNameExists = false;

            // 1. Processing the resources of the main application
            svgResDirNameExists |= registerSvgTaskForComponent(project, extension, sourceSets, variant, variant, svgResDirName);

            // 2. Explicitly iterate over nested test components (androidTest)
            for (Component nestedComponent : variant.getNestedComponents()) {
                svgResDirNameExists |= registerSvgTaskForComponent(
                        project, extension, sourceSets, variant, nestedComponent, svgResDirName);
            }
            if (useAlternateSvgResDir && !svgResDirNameExists) {
                throw new GradleException(
                    "Plugin: " + Svg2AndroidVectorPlugin.class.getSimpleName() + "\n" +
                    "Error: The directory '" + svgResDirName + "' specified by the value of the 'svgResDirName' parameter was not found in the application's resource sets." + "\n" +
                    "Please verify that the value is correct, or create a directory with that name within the resources."
                );
            }
        });
    }

    /**
     * Registers the component's single conversion task. Returns whether the
     * alternate SVG directory exists next to any of its resource directories.
     */
    private static boolean registerSvgTaskForComponent(final Project project,
                                                       final Svg2AndroidVectorExtension extension,
                                                       final NamedDomainObjectContainer<AndroidSourceSet> sourceSets,
                                                       final Variant variant,
                                                       final Component component,
                                                       final String svgResDirName) {
        final SourceDirectories.Layered variantRes = component.getSources().getRes();
        if (variantRes == null) {
            return false;
        }

        final List<File> resources = resourceDirectories(project, sourceSets, variant, component);
        final List<File> svgDirectories;
        if (svgResDirName != null && !svgResDirName.isEmpty()) {
            // Map each resource directory to the alternate SVG directory next
            // to it, e.g. src/main/res to src/main/svgres.
            svgDirectories = new ArrayList<>();
            for (final File resourceDirectory : resources) {
                final File parent = resourceDirectory.getParentFile();
                if (parent != null) {
                    svgDirectories.add(new File(parent, svgResDirName));
                }
            }
        } else {
            svgDirectories = resources;
        }
        final String componentName = component.getName();

        final TaskProvider<Svg2AndroidVectorTask> taskProvider = project.getTasks().register(
                "ConvertSvgToXml-" + componentName,
                Svg2AndroidVectorTask.class, task -> {
                    task.getResourceDirectories().from(svgDirectories);
                    task.getFailOnWarning().convention(extension.getFailOnWarning());
                });
        variantRes.addGeneratedSourceDirectory(taskProvider, Svg2AndroidVectorTask::getOutputDirectory);
        // Set the output location after addGeneratedSourceDirectory, which
        // configures its own location on the property (on AGP 8.10 it
        // overwrites a value set during task registration).
        taskProvider.configure(task -> task.getOutputDirectory().set(project.getLayout().getBuildDirectory()
                .dir(BUILD_DIR_RESOURCE_NAME + "/" + componentName)));

        return svgDirectories.stream().anyMatch(File::exists);
    }

    /**
     * The component's static resource directories, highest priority first.
     * These are reconstructed from the DSL source sets because
     * {@code variant.sources.res.all} cannot be used as the conversion
     * task's input: it has no value inside {@code onVariants} on AGP 8.10,
     * and once it does, it includes the generated output directory, so
     * wiring it in makes each task depend on itself (querying it before the
     * task runs is likewise unsupported). AGP 8.10 has no
     * {@code res.static} equivalent to read instead. Directories under the
     * build directory are generated outputs, not SVG sources, and are
     * excluded for the same reason.
     */
    private static List<File> resourceDirectories(final Project project,
                                                  final NamedDomainObjectContainer<AndroidSourceSet> sourceSets,
                                                  final Variant variant,
                                                  final Component component) {
        final File buildDirectory = project.getLayout().getBuildDirectory().get().getAsFile();
        final List<File> directories = new ArrayList<>();
        for (final String sourceSetName : sourceSetNames(variant, component)) {
            final AndroidSourceSet sourceSet = sourceSets == null ? null : sourceSets.findByName(sourceSetName);
            if (sourceSet == null) {
                directories.add(new File(project.getProjectDir(), "src/" + sourceSetName + "/res"));
            } else {
                for (final String directory : sourceSet.getRes().getDirectories()) {
                    final File file = project.file(directory);
                    if (!file.toPath().startsWith(buildDirectory.toPath())) {
                        directories.add(file);
                    }
                }
            }
        }
        return directories;
    }

    /**
     * Source set names contributing resources to the component, highest
     * priority first, matching the layering of {@code res.all}: the nested
     * component's own source sets, then the variant, build type, flavor
     * combination, individual flavors in dimension order, and main.
     */
    private static List<String> sourceSetNames(final Variant variant, final Component component) {
        final Set<String> names = new LinkedHashSet<>();
        if (!component.getName().equals(variant.getName())) {
            final String componentName = component.getName();
            final String variantName = variant.getName();
            final String suffix = componentName.startsWith(variantName)
                    ? componentName.substring(variantName.length()) : "";
            final String prefix;
            switch (suffix) {
                case "AndroidTest":
                    prefix = "androidTest";
                    break;
                case "UnitTest":
                    prefix = "test";
                    break;
                case "TestFixtures":
                    prefix = "testFixtures";
                    break;
                default:
                    prefix = "";
                    break;
            }
            if (prefix.isEmpty()) {
                names.add(componentName);
            } else {
                for (final String name : variantSourceSetNames(variant)) {
                    if (!"main".equals(name)) {
                        names.add(prefix + Character.toUpperCase(name.charAt(0)) + name.substring(1));
                    }
                }
                names.add(prefix);
            }
        }
        names.addAll(variantSourceSetNames(variant));
        return new ArrayList<>(names);
    }

    private static List<String> variantSourceSetNames(final Variant variant) {
        final Set<String> names = new LinkedHashSet<>();
        names.add(variant.getName());
        for (final String name : new String[] {variant.getBuildType(), variant.getFlavorName()}) {
            if (name != null && !name.isEmpty()) {
                names.add(name);
            }
        }
        for (final Pair<String, String> flavor : variant.getProductFlavors()) {
            if (!flavor.getSecond().isEmpty()) {
                names.add(flavor.getSecond());
            }
        }
        names.add("main");
        return new ArrayList<>(names);
    }

}
