package io.github.ondrakodat.codevisualiser.dependency;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.ondrakodat.codevisualiser.dependency.BuildModule.Request;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;

record GradleCatalog(Map<String, Library> libraries) {

    static GradleCatalog parse(byte[] input) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(input)).toString();
        TomlParseResult catalog;
        try {
            catalog = Toml.parse(text);
        } catch (StackOverflowError exception) {
            throw new IOException("Invalid Gradle catalog");
        }
        if (catalog.hasErrors()) {
            throw new IOException("Invalid Gradle catalog");
        }
        Object librariesValue = lookup(catalog, "libraries");
        if (!(librariesValue instanceof TomlTable declared)) {
            return new GradleCatalog(Map.of());
        }
        TomlTable versions = lookup(catalog, "versions") instanceof TomlTable table ? table : null;
        Map<String, Library> libraries = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (String alias : declared.keySet()) {
            if (ManifestValues.name(alias) == null) {
                continue;
            }
            String accessor = alias.replace('-', '.').replace('_', '.');
            Library library = library(lookup(declared, alias), versions);
            if (library != null && !ambiguous.contains(accessor) && libraries.putIfAbsent(accessor, library) != null) {
                ambiguous.add(accessor);
                libraries.remove(accessor);
            }
        }
        return new GradleCatalog(Map.copyOf(libraries));
    }

    Request resolve(Request declaration) {
        Library library = libraries.get(declaration.catalogAlias());
        if (library == null) {
            return declaration;
        }
        return new Request(library.group(), library.name(), library.version(),
                library.version() == null ? VersionSource.UNKNOWN : VersionSource.CATALOG, declaration.configuration(),
                null, declaration.catalogAlias(), declaration.platform(), library.type(), library.classifier());
    }

    private static Library library(Object value, TomlTable versions) {
        if (value instanceof String text) {
            Request coordinate = GradleScript.coordinates(null, text, Map.of(), false);
            return withCoordinate(coordinate.group(), coordinate.name(), coordinate.version(),
                    coordinate.artifactType(), coordinate.classifier());
        }
        if (!(value instanceof TomlTable entry)) {
            return null;
        }
        String group = string(lookup(entry, "group"));
        String name = string(lookup(entry, "name"));
        if (lookup(entry, "module") instanceof String module) {
            String[] parts = module.split(":", -1);
            if (parts.length != 2) {
                return null;
            }
            group = parts[0];
            name = parts[1];
        }
        Object requested = lookup(entry, "version");
        if (requested instanceof TomlTable reference && lookup(reference, "ref") instanceof String ref) {
            requested = ManifestValues.usableProperty(ref) ? lookup(versions, ref) : null;
        }
        return withCoordinate(group, name, version(requested), null, null);
    }

    private static Library withCoordinate(String group, String name, String version, String type, String classifier) {
        String safeGroup = ManifestValues.name(group);
        String safeName = ManifestValues.name(name);
        return safeGroup == null || safeName == null ? null : new Library(safeGroup, safeName, version, type, classifier);
    }

    private static String version(Object value) {
        if (value instanceof TomlTable rich) {
            for (String field : List.of("strictly", "require", "prefer")) {
                String candidate = ManifestValues.version(string(lookup(rich, field)));
                if (candidate != null) {
                    return candidate;
                }
            }
        }
        return ManifestValues.version(string(value));
    }

    private static Object lookup(TomlTable table, String key) {
        return table == null ? null : table.get(List.of(key));
    }

    private static String string(Object value) {
        return value instanceof String text ? text : null;
    }

    record Library(String group, String name, String version, String type, String classifier) {
    }
}
