package io.github.ondrakodat.codevisualiser.architecture;

import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;

public record HttpEndpoint(String componentId, String handlerName, Position position, Method method, String path,
                           Kind kind, boolean conditional) {

    public enum Method { GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS, TRACE, ANY, UNKNOWN }

    public enum Kind { RESPONSE_BODY, MVC }
}
