package io.github.ondrakodat.codevisualiser.dependency;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Dependency;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Module;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.TargetKind;

final class DependencyCycles {

    private final Map<String, Set<String>> neighbors = new HashMap<>();
    private final Map<String, Integer> indices = new HashMap<>();
    private final Map<String, Integer> lowLinks = new HashMap<>();
    private final ArrayDeque<String> stack = new ArrayDeque<>();
    private final Set<String> onStack = new HashSet<>();
    private final List<List<String>> cycles = new ArrayList<>();

    private DependencyCycles(List<Module> modules, List<Dependency> edges) {
        modules.forEach(module -> neighbors.put(module.id(), new TreeSet<>()));
        edges.stream().filter(edge -> edge.targetKind() == TargetKind.INTERNAL && !edge.platform())
                .forEach(edge -> neighbors.get(edge.fromModuleId()).add(edge.toModuleId()));
    }

    static List<List<String>> detect(List<Module> modules, List<Dependency> edges) {
        DependencyCycles graph = new DependencyCycles(modules, edges);
        for (Module module : modules) {
            if (!graph.indices.containsKey(module.id())) {
                graph.visit(module.id());
            }
        }
        return graph.cycles.stream().sorted(Comparator.comparing(List::getFirst)).toList();
    }

    // Tarjan's algorithm groups modules reachable from one another.
    private void visit(String module) {
        int index = indices.size();
        indices.put(module, index);
        lowLinks.put(module, index);
        stack.push(module);
        onStack.add(module);
        for (String target : neighbors.get(module)) {
            if (!indices.containsKey(target)) {
                visit(target);
                lower(module, lowLinks.get(target));
            } else if (onStack.contains(target)) {
                lower(module, indices.get(target));
            }
        }
        if (index == lowLinks.get(module)) {
            List<String> component = new ArrayList<>();
            String member;
            do {
                member = stack.pop();
                onStack.remove(member);
                component.add(member);
            } while (!member.equals(module));
            if (component.size() > 1 || neighbors.get(module).contains(module)) {
                cycles.add(component.stream().sorted().toList());
            }
        }
    }

    private void lower(String module, int index) {
        lowLinks.compute(module, (ignored, previous) -> Math.min(previous, index));
    }
}
