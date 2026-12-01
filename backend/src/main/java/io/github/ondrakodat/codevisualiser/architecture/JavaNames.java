package io.github.ondrakodat.codevisualiser.architecture;

import java.util.LinkedHashSet;
import java.util.Set;

import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;

final class JavaNames {

    private JavaNames() {
    }

    static String resolve(String name, JavaSourceFile file, Set<String> observed) {
        if (name.indexOf('.') >= 0 && observed.contains(name)) {
            return name;
        }
        int dot = name.indexOf('.');
        String first = dot < 0 ? name : name.substring(0, dot);
        String suffix = dot < 0 ? "" : name.substring(dot);
        Set<String> explicit = new LinkedHashSet<>();
        for (var item : file.imports()) {
            if (!item.staticImport() && !item.wildcard() && simpleName(item.name()).equals(first)) {
                explicit.add(item.name() + suffix);
            }
        }
        if (!explicit.isEmpty()) {
            return uniqueObserved(explicit, observed);
        }
        String inPackage = file.packageName().isEmpty() ? name : file.packageName() + "." + name;
        if (observed.contains(inPackage)) {
            return inPackage;
        }
        if (file.types().stream().anyMatch(type -> type.name().equals(first))) {
            return null;
        }
        Set<String> imported = new LinkedHashSet<>();
        for (var item : file.imports()) {
            if (!item.staticImport() && item.wildcard()) {
                String candidate = item.name() + "." + name;
                if (observed.contains(candidate)) {
                    imported.add(candidate);
                }
            }
        }
        return uniqueObserved(imported, observed);
    }

    static String simpleName(String name) {
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private static String uniqueObserved(Set<String> candidates, Set<String> observed) {
        if (candidates.size() != 1) {
            return null;
        }
        String candidate = candidates.iterator().next();
        return observed.contains(candidate) ? candidate : null;
    }
}
