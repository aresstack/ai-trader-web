package com.aresstack.aitrader.adapter.keepass;

import com.aresstack.enterpriseai.proasteion.platform.security.keepassrpc.KeePassPairingKeyStore;
import com.aresstack.enterpriseai.proasteion.platform.security.keepassrpc.InMemoryPairingKeyStore;

import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

final class OwnerOnlyPairingStore implements KeePassPairingKeyStore {
    private final Path directory;
    private final Path file;
    private final InMemoryPairingKeyStore memory = new InMemoryPairingKeyStore();

    OwnerOnlyPairingStore(Path directory) {
        this.directory = directory.toAbsolutePath();
        file = this.directory.resolve("pairing.key");
    }

    synchronized boolean paired() {
        char[] key = load();
        try { return key != null && key.length > 0; }
        finally { if (key != null) Arrays.fill(key, '\0'); }
    }

    @Override public synchronized char[] load() {
        char[] cached = memory.load();
        if (cached != null) return cached;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
        byte[] bytes = null;
        try {
            if (!secure(directory, true) || !secure(file, false)) return null;
            if (Files.size(file) > 4096) return null;
            bytes = Files.readAllBytes(file);
            CharBuffer decoded = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(bytes));
            char[] key = new char[decoded.remaining()];
            decoded.get(key);
            if (decoded.hasArray()) Arrays.fill(decoded.array(), '\0');
            memory.save(key);
            return key;
        } catch (IOException | RuntimeException failure) {
            return null;
        } finally {
            if (bytes != null) Arrays.fill(bytes, (byte) 0);
        }
    }

    @Override public synchronized void save(char[] key) {
        if (key == null || key.length == 0) { clear(); return; }
        memory.save(key);
        Path temporary = null;
        byte[] bytes = null;
        try {
            Files.createDirectories(directory);
            if (!secure(directory, true)) return;
            temporary = Files.createTempFile(directory, "pairing-", ".tmp");
            if (!secure(temporary, false)) return;
            ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(key));
            bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            if (encoded.hasArray()) Arrays.fill(encoded.array(), (byte) 0);
            Files.write(temporary, bytes, StandardOpenOption.TRUNCATE_EXISTING);
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException failure) {
            // Retain the pairing only in memory when protected persistence is unavailable.
        } finally {
            if (bytes != null) Arrays.fill(bytes, (byte) 0);
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
            }
        }
    }

    @Override public synchronized void clear() {
        memory.clear();
        try {
            Files.deleteIfExists(file);
        } catch (IOException failure) {
            throw new IllegalStateException("Lokale KeePass-Kopplung konnte nicht entfernt werden.");
        }
    }

    private boolean secure(Path path, boolean folder) throws IOException {
        if (Files.isSymbolicLink(path)) return false;
        AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
        if (acl != null) {
            UserPrincipal owner = acl.getOwner();
            AclEntry.Builder entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                    .setPrincipal(owner).setPermissions(EnumSet.allOf(AclEntryPermission.class));
            if (folder) entry.setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
            acl.setAcl(List.of(entry.build()));
            return acl.getAcl().stream().allMatch(item -> owner.equals(item.principal()));
        }
        PosixFileAttributeView posix = Files.getFileAttributeView(path, PosixFileAttributeView.class);
        if (posix == null) return false;
        var permissions = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
        if (folder) permissions.add(PosixFilePermission.OWNER_EXECUTE);
        posix.setPermissions(permissions);
        return posix.readAttributes().permissions().equals(permissions);
    }
}
