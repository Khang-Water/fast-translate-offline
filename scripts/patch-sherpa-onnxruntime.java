// Patch the sherpa-onnx AAR so its bundled ONNX Runtime no longer collides with the
// official com.microsoft.onnxruntime:onnxruntime-android (used for MT / OPUS-MT).
//
// Why: both ship a native lib named "libonnxruntime.so". Android keeps only one
// lib/<abi>/libonnxruntime.so per APK, and the two builds (k2-fsa vs Microsoft) export
// OrtGetApiBase with incompatible symbol versioning -> whichever JNI didn't build the
// surviving .so fails with `dlopen: cannot locate symbol "OrtGetApiBase"`.
//
// Fix: rename sherpa's copy to "libort_sherpa.so" and rewrite the DT_SONAME / DT_NEEDED
// reference in every bundled .so. The official onnxruntime-android keeps libonnxruntime.so.
// Both runtimes then coexist (different SONAMEs). The official lib is a Maven dependency,
// not inside this AAR, so it is untouched.
//
// In-place, length-preserving byte patch (new name is shorter, null-padded) -> no ELF
// offsets shift, so no ELF parsing is needed and it is identical for 32- and 64-bit.
// In each sherpa .so the reference string occurs exactly once.
//
// Idempotent. Usage (needs any JDK 11+, e.g. the one the Android build already uses):
//   java scripts/patch-sherpa-onnxruntime.java <path-to-sherpa-onnx-*.aar>

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class PatchSherpaOnnxruntime {

    static final String OLD_NAME = "libonnxruntime.so";
    static final String NEW_NAME = "libort_sherpa.so";
    // null-terminated reference strings, same total length so offsets are preserved
    static final byte[] OLD = (OLD_NAME + "\0").getBytes(StandardCharsets.US_ASCII);          // 18 bytes
    static final byte[] NEW = (NEW_NAME + "\0\0").getBytes(StandardCharsets.US_ASCII);         // 16 + 2 = 18 bytes

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("usage: java patch-sherpa-onnxruntime.java <aar>");
            System.exit(2);
        }
        if (OLD.length != NEW.length) {
            throw new IllegalStateException("replacement must keep byte length: " + OLD.length + " vs " + NEW.length);
        }
        File aar = new File(args[0]);
        if (!aar.isFile()) {
            System.err.println("not found: " + aar);
            System.exit(2);
        }

        // Read all entries into memory (AARs here are ~55MB, fine).
        LinkedHashMap<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipFile zf = new ZipFile(aar)) {
            for (Enumeration<? extends ZipEntry> e = zf.entries(); e.hasMoreElements(); ) {
                ZipEntry ze = e.nextElement();
                if (ze.isDirectory()) { entries.put(ze.getName(), null); continue; }
                try (InputStream in = zf.getInputStream(ze)) {
                    entries.put(ze.getName(), in.readAllBytes());
                }
            }
        }

        boolean alreadyPatched = entries.keySet().stream().anyMatch(n -> n.endsWith(NEW_NAME));
        if (alreadyPatched) {
            System.out.println("already patched (" + NEW_NAME + " present) - nothing to do.");
            return;
        }

        int stringPatches = 0, renames = 0;
        LinkedHashMap<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> en : entries.entrySet()) {
            String name = en.getKey();
            byte[] data = en.getValue();
            if (data != null && name.endsWith(".so")) {
                int idx = indexOf(data, OLD);
                if (idx >= 0) {
                    System.arraycopy(NEW, 0, data, idx, NEW.length);
                    stringPatches++;
                    // guard: a second occurrence would mean our assumption is wrong
                    if (indexOf(data, OLD) >= 0) {
                        throw new IllegalStateException("unexpected 2nd '" + OLD_NAME + "' in " + name);
                    }
                }
            }
            String newName = name;
            if (name.matches("jni/[^/]+/" + OLD_NAME.replace(".", "\\."))) {
                newName = name.substring(0, name.length() - OLD_NAME.length()) + NEW_NAME;
                renames++;
            }
            out.put(newName, data);
        }

        File tmp = File.createTempFile("sherpa-patched", ".aar", aar.getParentFile());
        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
            for (Map.Entry<String, byte[]> en : out.entrySet()) {
                ZipEntry ze = new ZipEntry(en.getKey());
                zos.putNextEntry(ze);
                if (en.getValue() != null) zos.write(en.getValue());
                zos.closeEntry();
            }
        }
        Files.move(tmp.toPath(), aar.toPath(), StandardCopyOption.REPLACE_EXISTING);
        System.out.println("patched " + aar.getName() + ": " + renames + " lib(s) renamed to "
                + NEW_NAME + ", " + stringPatches + " reference string(s) rewritten.");
    }

    static int indexOf(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i <= hay.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }
}
