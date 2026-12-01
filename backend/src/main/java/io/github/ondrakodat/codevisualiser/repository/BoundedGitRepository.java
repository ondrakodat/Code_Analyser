package io.github.ondrakodat.codevisualiser.repository;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;

import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PackParser;

import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.IMPORT_LIMIT_EXCEEDED;

final class BoundedGitRepository extends FileRepository {

    private static final int PACK_HEADER_SIZE = 12;

    private final FileBasedConfig isolatedConfig;

    BoundedGitRepository(Path directory) throws IOException {
        super(new FileRepositoryBuilder().setBare().setGitDir(directory.toFile()).setup());
        isolatedConfig = new FileBasedConfig(super.getConfig().getFile(), getFS());
        isolatedConfig.setBoolean("http", null, "sslVerify", true);
        isolatedConfig.setBoolean("http", null, "followRedirects", false);
        isolatedConfig.setString("protocol", null, "version", "2");
    }

    @Override
    public FileBasedConfig getConfig() {
        // The superclass reads repository configuration during construction.
        return isolatedConfig == null ? super.getConfig() : isolatedConfig;
    }

    @Override
    public ObjectInserter newObjectInserter() {
        ObjectInserter inserter = super.newObjectInserter();
        return new ObjectInserter.Filter() {
            @Override
            protected ObjectInserter delegate() {
                return inserter;
            }

            @Override
            public PackParser newPackParser(InputStream input) throws IOException {
                PackParser parser = inserter.newPackParser(requireBoundedPack(input));
                parser.setMaxObjectSizeLimit(ImportBudget.MAX_OBJECT_BYTES);
                return parser;
            }
        };
    }

    static InputStream requireBoundedPack(InputStream input) throws IOException {
        PushbackInputStream pack = new PushbackInputStream(input, PACK_HEADER_SIZE);
        byte[] header = pack.readNBytes(PACK_HEADER_SIZE);
        if (header.length != PACK_HEADER_SIZE) {
            throw new EOFException("Incomplete Git pack header");
        }
        // The unsigned object count is the final four bytes of the fixed pack header.
        long objectCount = Integer.toUnsignedLong(ByteBuffer.wrap(header).getInt(8));
        if (objectCount > ImportBudget.MAX_PACK_OBJECTS) {
            throw new RepositoryImportException(IMPORT_LIMIT_EXCEEDED);
        }
        pack.unread(header);
        return pack;
    }
}
