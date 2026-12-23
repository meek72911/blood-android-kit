package local.shield;

import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;

public final class AutoChecksTest {
    public static void main(String[] args) throws Exception {
        File dir = args.length == 0 ? Files.createTempDirectory("shield-checks-").toFile()
                                   : new File(args[0]);
        Set<String> labels = new LinkedHashSet<>();
        int[] failures = {0};
        try {
            AutoChecks.run(dir,(name,check) -> {
                if (!labels.add(name)) throw new AssertionError("Duplicate label");
                try {
                    check.run();
                    String[] entries = dir.list();
                    if (entries == null || entries.length != 0) throw new AssertionError("Residue");
                    System.out.println("PASS " + name);
                } catch (InterruptedException stop) {
                    throw stop;
                } catch (Exception | AssertionError | LinkageError failure) {
                    failures[0]++;
                    System.err.println("FAIL " + name + " " + failure.getClass().getSimpleName());
                }
            });
            if (labels.size() != AutoChecks.COUNT || failures[0] != 0)
                throw new AssertionError("Dashboard checks failed");
            System.out.println("Dashboard JVM and host JNI PASS " + labels.size());
        } finally {
            if (args.length == 0) Files.delete(dir.toPath());
        }
    }
}
