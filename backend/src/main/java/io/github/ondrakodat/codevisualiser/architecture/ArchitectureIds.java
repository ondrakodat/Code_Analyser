package io.github.ondrakodat.codevisualiser.architecture;

import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.JavaType;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;

final class ArchitectureIds {

    private ArchitectureIds() {
    }

    static String component(JavaSourceFile file, JavaType type) {
        Position position = type.position();
        return file.path() + "#" + (position == null ? type.qualifiedName() : position.line() + ":" + position.column());
    }
}
