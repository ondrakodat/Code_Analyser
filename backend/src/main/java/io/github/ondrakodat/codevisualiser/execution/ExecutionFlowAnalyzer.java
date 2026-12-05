package io.github.ondrakodat.codevisualiser.execution;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.Call;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.Coverage;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.EntryPoint;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.Evidence;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.MethodNode;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.Origin;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.UnresolvedCall;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;

public final class ExecutionFlowAnalyzer {

    static final int MAX_METHODS = 1_200;
    static final int MAX_EDGES = 2_500;
    static final int MAX_UNRESOLVED_DETAILS = 1_000;

    private ExecutionFlowAnalyzer() {
    }

    public static ExecutionFlow analyze(JavaSourceAnalysis source, ArchitectureAnalysis architecture) {
        var index = new CallTargetIndex(source, architecture);
        List<CallTargetIndex.Method> discovered = index.allMethods();
        Map<String, MethodNode> retained = new LinkedHashMap<>();
        List<EntryPoint> entries = new ArrayList<>();
        for (var mapping : architecture.endpoints()) {
            var handler = index.handler(mapping.componentId(), mapping.handlerName(), mapping.position());
            if (handler != null) {
                retained.putIfAbsent(handler.id(), handler.node());
            }
            entries.add(new EntryPoint(mapping, handler == null ? null : handler.id()));
        }
        for (var method : discovered) {
            if (retained.size() >= MAX_METHODS) {
                break;
            }
            retained.putIfAbsent(method.id(), method.node());
        }

        Map<EdgeKey, Call> calls = new LinkedHashMap<>();
        List<UnresolvedCall> details = new ArrayList<>();
        int observed = 0;
        int unresolved = 0;
        int omitted = 0;
        int linked = 0;
        boolean detailsTruncated = false;
        for (var file : source.files()) {
            for (var site : file.calls()) {
                observed++;
                var caller = index.caller(file.path(), site.enclosingCallable());
                if (caller == null) {
                    unresolved++;
                    continue;
                }
                if (!retained.containsKey(caller.id())) {
                    omitted++;
                    continue;
                }
                var resolution = index.resolve(caller, site);
                if (resolution.target() == null) {
                    unresolved++;
                    if (details.size() < MAX_UNRESOLVED_DETAILS) {
                        var receiver = resolution.receiver();
                        details.add(new UnresolvedCall(caller.id(), site.name(), site.argumentCount(), site.position(),
                                resolution.reason(), receiver == null ? null : receiver.type().qualifiedName(),
                                receiver == null ? null : receiver.layer()));
                    } else {
                        detailsTruncated = true;
                    }
                    continue;
                }
                var key = new EdgeKey(caller.id(), resolution.target().id(), resolution.origin(), resolution.evidence());
                Call existing = calls.get(key);
                if (existing != null) {
                    calls.put(key, key.call(existing.position(), existing.siteCount() + 1));
                } else if (calls.size() < MAX_EDGES && retained.containsKey(key.target())) {
                    calls.put(key, key.call(site.position(), 1));
                } else {
                    omitted++;
                    continue;
                }
                linked++;
            }
        }
        var coverage = new Coverage(discovered.size(), observed, linked, unresolved, omitted, source.summary().complete(),
                architecture.coverage().truncated(), retained.size() < discovered.size() || omitted > 0 || detailsTruncated);
        return new ExecutionFlow(coverage, List.copyOf(retained.values()), List.copyOf(calls.values()),
                List.copyOf(details), List.copyOf(entries));
    }

    private record EdgeKey(String source, String target, Origin origin, Evidence evidence) {
        Call call(Position position, int count) {
            return new Call(source, target, origin, evidence, position, count);
        }
    }
}
