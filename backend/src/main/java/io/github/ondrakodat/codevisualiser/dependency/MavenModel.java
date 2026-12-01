package io.github.ondrakodat.codevisualiser.dependency;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.github.ondrakodat.codevisualiser.dependency.BuildModule.Request;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.BuildTool;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Module;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource;
import io.github.ondrakodat.codevisualiser.dependency.MavenManifest.Declaration;
import io.github.ondrakodat.codevisualiser.dependency.MavenManifest.Parent;

final class MavenModel {

    private static final Pattern PROPERTY = Pattern.compile("\\$\\{([A-Za-z0-9_.-]{1,128})}");
    private static final int MAX_EXPANDED_LENGTH = 512;
    private static final int MAX_PARENT_DEPTH = 32;

    private final Map<String, MavenManifest> manifests;
    private final Map<String, Model> resolved = new HashMap<>();
    private final Set<String> resolving = new HashSet<>();

    MavenModel(Map<String, MavenManifest> manifests) {
        this.manifests = manifests;
    }

    List<BuildModule> modules() {
        return manifests.keySet().stream().sorted().map(path -> resolve(path).buildModule()).toList();
    }

    private Model resolve(String path) {
        if (resolved.containsKey(path)) {
            return resolved.get(path);
        }
        MavenManifest manifest = manifests.get(path);
        if (manifest == null || resolving.size() >= MAX_PARENT_DEPTH || !resolving.add(path)) {
            return null;
        }
        try {
            Model model = describe(manifest);
            resolved.put(path, model);
            return model;
        } finally {
            resolving.remove(path);
        }
    }

    private Model describe(MavenManifest manifest) {
        String directory = ManifestValues.directory(manifest.path());
        Parent declaredParent = manifest.parent();
        Model parent = localParent(manifest, directory);
        Module parentModule = parent == null ? null : parent.buildModule().module();
        Map<String, String> properties = new LinkedHashMap<>();
        if (parent != null) {
            properties.putAll(parent.properties());
        }
        properties.putAll(manifest.properties());
        Map<String, String> context = new HashMap<>(properties);
        String group = fallback(manifest.group(), parentModule != null ? parentModule.group()
                : declaredParent == null ? null : declaredParent.group());
        String version = fallback(manifest.version(), parentModule != null ? parentModule.version()
                : declaredParent == null ? null : declaredParent.version());
        addProjectProperty(context, "groupId", group);
        addProjectProperty(context, "artifactId", manifest.artifact());
        addProjectProperty(context, "version", version);
        if (declaredParent != null) {
            addProjectProperty(context, "parent.groupId", declaredParent.group());
            addProjectProperty(context, "parent.artifactId", declaredParent.artifact());
            addProjectProperty(context, "parent.version", declaredParent.version());
        }
        Module module = new Module(id(manifest.path()), BuildTool.MAVEN, directory, manifest.path(),
                ManifestValues.name(expand(group, context)),
                ManifestValues.name(expand(manifest.artifact(), context)),
                ManifestValues.version(expand(version, context)));

        Map<Key, Declaration> managed = overlay(parent == null ? List.of() : parent.managed(),
                manifest.managedDependencies(), context);
        Map<Key, Declaration> dependencies = overlay(parent == null ? List.of() : parent.dependencies(),
                manifest.dependencies(), context);
        List<Request> requests = new ArrayList<>();
        dependencies.forEach((key, declaration) -> requests.add(request(key, declaration, managed.get(key), context, false)));
        managed.forEach((key, declaration) -> {
            if ("import".equals(expand(declaration.scope(), context)) && "pom".equals(key.type())) {
                requests.add(request(key, declaration, null, context, true));
            }
        });
        List<String> children = manifest.modules().stream()
                .map(child -> pomPath(directory, expand(child, context)))
                .filter(Objects::nonNull).filter(manifests::containsKey).map(MavenModel::id).distinct().toList();
        return new Model(new BuildModule(module, requests, children, parentModule == null ? null : parentModule.id(),
                null, null), properties, List.copyOf(dependencies.values()), List.copyOf(managed.values()));
    }

    private Model localParent(MavenManifest manifest, String directory) {
        Parent parent = manifest.parent();
        String path = parent == null ? null : pomPath(directory, parent.relativePath());
        if (path == null || !manifests.containsKey(path)) {
            return null;
        }
        Model candidate = resolve(path);
        if (candidate == null) {
            return null;
        }
        Module module = candidate.buildModule().module();
        Map<String, String> context = new HashMap<>(candidate.properties());
        context.putAll(manifest.properties());
        String expectedGroup = expand(parent.group(), context);
        String expectedArtifact = expand(parent.artifact(), context);
        String expectedVersion = expand(parent.version(), context);
        return expectedGroup != null && expectedGroup.equals(module.group())
                && expectedArtifact != null && expectedArtifact.equals(module.name())
                && expectedVersion != null && expectedVersion.equals(module.version()) ? candidate : null;
    }

    private static Map<Key, Declaration> overlay(List<Declaration> inherited, List<Declaration> local,
                                                 Map<String, String> context) {
        Map<Key, Declaration> declarations = new LinkedHashMap<>();
        Stream.concat(inherited.stream(), local.stream())
                .forEach(declaration -> declarations.put(key(declaration, context), declaration));
        return declarations;
    }

    private static Key key(Declaration declaration, Map<String, String> context) {
        return new Key(fallback(expand(declaration.group(), context), declaration.group()),
                fallback(expand(declaration.artifact(), context), declaration.artifact()),
                fallback(expand(declaration.type(), context), "jar"), expand(declaration.classifier(), context));
    }

    private static Request request(Key key, Declaration direct, Declaration managed, Map<String, String> properties,
                                   boolean platform) {
        VersionSource source = direct.version() == null ? VersionSource.UNKNOWN
                : direct.version().contains("${") ? VersionSource.PROPERTY : VersionSource.DECLARED;
        String value = direct.version();
        if (value == null && managed != null && managed.version() != null) {
            value = managed.version();
            source = VersionSource.MANAGED;
        }
        String version = ManifestValues.version(expand(value, properties));
        String scope = fallback(direct.scope(), managed == null ? null : managed.scope());
        return new Request(ManifestValues.name(key.group()), ManifestValues.name(key.artifact()), version,
                version == null ? VersionSource.UNKNOWN : source, fallback(ManifestValues.name(expand(scope, properties)),
                "compile"), null, null, platform, ManifestValues.name(key.type()), ManifestValues.name(key.classifier()));
    }

    private static String pomPath(String directory, String relative) {
        String path = ManifestValues.resolvePath(directory, relative);
        if (path == null || "pom.xml".equals(ManifestValues.filename(path))) {
            return path;
        }
        return path.isEmpty() ? "pom.xml" : path + "/pom.xml";
    }

    private static String id(String path) {
        return "maven:" + path;
    }

    private static void addProjectProperty(Map<String, String> values, String name, String value) {
        if (value != null) {
            values.put("project." + name, value);
            values.put("pom." + name, value);
        }
    }

    private static String expand(String value, Map<String, String> context) {
        for (int pass = 0; value != null && pass < 9 && value.length() <= MAX_EXPANDED_LENGTH; pass++) {
            var matches = PROPERTY.matcher(value);
            if (!matches.find()) {
                return value.contains("${") ? null : value;
            }
            StringBuilder output = new StringBuilder();
            do {
                MatchResult match = matches.toMatchResult();
                String name = match.group(1);
                String lower = name.toLowerCase(Locale.ROOT);
                String property = context.get(name);
                if (property == null || property.length() > MAX_EXPANDED_LENGTH || lower.startsWith("env.")
                        || lower.startsWith("settings.") || lower.contains("token") || lower.contains("password")
                        || lower.contains("credential") || lower.contains("secret")) {
                    return null;
                }
                matches.appendReplacement(output, java.util.regex.Matcher.quoteReplacement(property));
                if (output.length() > MAX_EXPANDED_LENGTH) {
                    return null;
                }
            } while (matches.find());
            value = matches.appendTail(output).toString();
        }
        return null;
    }

    private static String fallback(String value, String replacement) {
        return value == null || value.isBlank() ? replacement : value;
    }

    private record Key(String group, String artifact, String type, String classifier) {
    }

    private record Model(BuildModule buildModule, Map<String, String> properties, List<Declaration> dependencies,
                         List<Declaration> managed) {
    }
}
