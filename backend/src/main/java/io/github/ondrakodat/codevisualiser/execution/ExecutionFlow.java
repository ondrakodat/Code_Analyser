package io.github.ondrakodat.codevisualiser.execution;

import java.util.List;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer;
import io.github.ondrakodat.codevisualiser.architecture.HttpEndpoint;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.CallableKind;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;

public record ExecutionFlow(Coverage coverage, List<MethodNode> methods, List<Call> calls,
                            List<UnresolvedCall> unresolved, List<EntryPoint> entryPoints) {

    public record Coverage(int discoveredMethods, int observedSites, int linkedSites, int unresolvedSites,
                           int omittedSites, boolean sourceComplete, boolean architectureTruncated,
                           boolean truncated) {
    }

    public record MethodNode(String id, String owner, String name, CallableKind kind, List<String> parameterTypes,
                             String path, Position position, ArchitectureLayer layer) {
    }

    public record Call(String fromMethodId, String toMethodId, Origin origin, Evidence evidence,
                       Position position, int siteCount) {
    }

    public record UnresolvedCall(String fromMethodId, String name, int argumentCount, Position position,
                                 UnresolvedReason reason, String receiverType, ArchitectureLayer receiverLayer) {
    }

    public record EntryPoint(HttpEndpoint mapping, String handlerId) {
    }

    public enum Origin { STATIC, INFERRED, RUNTIME_CONFIRMED }

    public enum Evidence { LEXICAL_RECEIVER, DECLARED_FIELD, DECLARED_PARAMETER, TYPE_NAME, DIRECT_SUPER }

    public enum UnresolvedReason { DEFERRED_CALL, UNSUPPORTED_RECEIVER, UNKNOWN_RECEIVER,
        AMBIGUOUS_RECEIVER, NO_DECLARATION, AMBIGUOUS_OVERLOAD }
}
