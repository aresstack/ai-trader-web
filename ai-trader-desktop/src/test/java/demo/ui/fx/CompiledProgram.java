package demo.ui.fx;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * The compiled classes of the whole program, all modules, read for one thing: which class calls which method. What the
 * tests call does not count. Method references and lambdas count like calls, since a class names their methods too.
 */
final class CompiledProgram {
    /** A method as a class file names it, with the type it is called on. */
    private record Call(String owner, String method) {
    }

    private record Part(String name, List<String> parents, Set<Call> calls) {
    }

    private final Map<String, Part> parts = new TreeMap<>();

    private CompiledProgram() {
    }

    /** Reads what is on the class path, without the place this class itself comes from. */
    static CompiledProgram read() throws Exception {
        Path tests = Path.of(CompiledProgram.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
        CompiledProgram program = new CompiledProgram();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            Path place = Path.of(entry);
            if (entry.isBlank() || !Files.exists(place) || place.toRealPath().equals(tests)) continue;
            if (Files.isDirectory(place)) program.readDirectory(place);
            else if (entry.endsWith(".jar")) program.readJar(place);
        }
        return program;
    }

    private void readDirectory(Path place) throws IOException {
        try (Stream<Path> files = Files.walk(place)) {
            for (Path file : files.filter(found -> found.toString().endsWith(".class")).toList()) {
                try (InputStream in = Files.newInputStream(file)) {
                    readClass(in);
                }
            }
        }
    }

    private void readJar(Path place) throws IOException {
        try (ZipFile jar = new ZipFile(place.toFile())) {
            for (var entry : Collections.list(jar.entries())) {
                if (!entry.getName().endsWith(".class") || !ours(entry.getName())) continue;
                try (InputStream in = jar.getInputStream(entry)) {
                    readClass(in);
                }
            }
        }
    }

    private static boolean ours(String path) {
        return path.startsWith("demo/") || path.startsWith("com/aresstack/");
    }

    /** The table of names at the head of a class file, then the class itself with what it extends and implements. */
    private void readClass(InputStream in) throws IOException {
        DataInputStream data = new DataInputStream(new BufferedInputStream(in));
        data.readInt();
        data.readInt();
        int size = data.readUnsignedShort();
        Object[] table = new Object[size];
        for (int index = 1; index < size; index++) {
            int tag = data.readUnsignedByte();
            switch (tag) {
                case 1 -> table[index] = data.readUTF();
                case 3, 4 -> data.readInt();
                case 5, 6 -> {
                    data.readLong();
                    index++;
                }
                case 7, 8, 16, 19, 20 -> table[index] = new int[] {tag, data.readUnsignedShort()};
                case 9, 10, 11, 12, 17, 18 -> table[index] = new int[] {tag, data.readUnsignedShort(), data.readUnsignedShort()};
                case 15 -> {
                    data.readUnsignedByte();
                    data.readUnsignedShort();
                }
                default -> throw new IOException("unknown entry " + tag);
            }
        }
        data.readUnsignedShort();
        String name = className(table, data.readUnsignedShort());
        List<String> parents = new ArrayList<>();
        int parent = data.readUnsignedShort();
        if (parent != 0) parents.add(className(table, parent));
        for (int left = data.readUnsignedShort(); left > 0; left--) parents.add(className(table, data.readUnsignedShort()));
        Set<Call> calls = new HashSet<>();
        for (Object entry : table) {
            if (entry instanceof int[] method && (method[0] == 10 || method[0] == 11)) {
                calls.add(new Call(className(table, method[1]), (String) table[((int[]) table[method[2]])[1]]));
            }
        }
        parts.put(name, new Part(name, parents, calls));
    }

    private static String className(Object[] table, int index) {
        return ((String) table[((int[]) table[index])[1]]).replace('/', '.');
    }

    int size() {
        return parts.size();
    }

    /** The type itself and every class that extends or implements it, also over several steps, by their full names. */
    Set<String> kindsOf(String type) {
        Set<String> kinds = new TreeSet<>(Set.of(type));
        int before;
        do {
            before = kinds.size();
            for (Part part : parts.values()) if (part.parents().stream().anyMatch(kinds::contains)) kinds.add(part.name());
        } while (kinds.size() > before);
        return kinds;
    }

    /** The classes that call one of these methods on this very type, by their short names. */
    Set<String> callers(String type, String... methods) {
        return callers(Set.of(type), methods);
    }

    /** The classes that call one of these methods on one of these types, by their short names. */
    Set<String> callers(Set<String> types, String... methods) {
        Set<String> wanted = Set.of(methods);
        return shorten(parts.values().stream()
                .filter(part -> part.calls().stream().anyMatch(call -> types.contains(call.owner()) && wanted.contains(call.method())))
                .map(Part::name).collect(Collectors.toSet()));
    }

    /** Full names without their packages. */
    static Set<String> shorten(Set<String> names) {
        return names.stream().map(name -> name.substring(name.lastIndexOf('.') + 1)).collect(Collectors.toCollection(TreeSet::new));
    }

    /** The classes whose full names begin like this, short. */
    Set<String> under(String start) {
        return shorten(parts.keySet().stream().filter(name -> name.startsWith(start)).collect(Collectors.toSet()));
    }
}
