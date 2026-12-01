package my.celium.org;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** A dedicated server has no client classes: code that can run there must not name them. */
class ServerSafetyTest {
    /** Name them on purpose, in methods only a client calls. */
    private static final Set<String> KNOWN = Set.of("my/celium/org/Mycel", "my/celium/org/network/MycelNetwork");

    @Test
    void onlyClientCodeNamesClientClasses() throws Exception {
        Path root = Path.of(Mycel.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<Path> classes;
        try (Stream<Path> walk = Files.walk(root)) {
            classes = walk.filter(p -> p.toString().endsWith(".class")).toList();
        }
        assertTrue(classes.size() > 80, "found " + classes.size() + " classes in " + root);
        Set<String> offenders = new TreeSet<>();
        for (Path file : classes) {
            String name = root.relativize(file).toString().replace('\\', '/').replace(".class", "");
            if (name.startsWith("my/celium/org/client/") || name.startsWith("my/celium/org/internal/ClientCompat")) {
                continue;
            }
            for (var entry : ClassFile.of().parse(file).constantPool()) {
                // Descriptors are text entries; plain strings (used for reflection) have dots.
                boolean client = entry instanceof ClassEntry c && c.asInternalName().startsWith("net/minecraft/client/")
                        || entry instanceof Utf8Entry u && u.stringValue().contains("Lnet/minecraft/client/");
                if (client) {
                    offenders.add(name);
                }
            }
        }
        assertEquals(new TreeSet<>(KNOWN), offenders);
    }
}
