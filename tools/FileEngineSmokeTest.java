import com.nexofiles.app.core.FileEngine;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.zip.*;

/** Standalone integration tests: no Android SDK or Gradle necessary. */
public class FileEngineSmokeTest {
    static int passed = 0;
    interface Checked { void run() throws Exception; }
    static void test(String name, Checked check) throws Exception {
        check.run(); passed++; System.out.println("PASS " + name);
    }
    static void expect(boolean value, String text) {
        if (!value) throw new AssertionError(text);
    }
    static void fails(Checked body) throws Exception {
        try { body.run(); throw new AssertionError("Se esperaba un fallo"); }
        catch (IOException | CancellationException expected) {}
    }
    static File write(File folder, String name, String text) throws Exception {
        File f = new File(folder, name); Files.writeString(f.toPath(), text); return f;
    }
    static String read(File f) throws Exception { return Files.readString(f.toPath()); }
    static File dir(File parent, String name) throws Exception { return FileEngine.createFolder(parent, name); }
    static void zip(File file, String name, String text) throws Exception {
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            out.putNextEntry(new ZipEntry(name)); out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); out.closeEntry();
        }
    }
    static boolean noStage(File folder) { return Arrays.stream(folder.listFiles()).noneMatch(f -> f.getName().startsWith(".nexo-stage-")); }
    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("nexo-test-").toFile();
        try {
            File src = dir(root, "origen"), dst = dir(root, "destino");
            test("validación de nombre y creación", () -> {
                fails(() -> FileEngine.createFile(src, "../escape"));
                fails(() -> FileEngine.createFolder(src, "a/b"));
                File f = FileEngine.createFile(src, "vacío.txt");
                expect(f.isFile() && f.length() == 0, "archivo vacío");
                fails(() -> FileEngine.createFile(src, "vacío.txt"));
            });
            File data = write(src, "datos.txt", "contenido original");
            test("copia sin reemplazar", () -> {
                write(dst, "datos.txt", "contenido previo");
                File result = FileEngine.copy(data, dst, FileEngine.NONE);
                expect(result.getName().equals("datos (2).txt"), "nombre conservado");
                expect(read(result).equals("contenido original"), "contenido copiado");
                expect(read(new File(dst, "datos.txt")).equals("contenido previo"), "previo conservado");
            });
            File tree = dir(src, "carpeta");
            write(tree, "hijo.txt", "hola");
            dir(tree, "vacía");
            test("copia recursiva y tamaño", () -> {
                File result = FileEngine.copy(tree, dst, FileEngine.NONE);
                expect(read(new File(result, "hijo.txt")).equals("hola"), "hijo");
                expect(new File(result, "vacía").isDirectory(), "subcarpeta");
                expect(FileEngine.size(result, FileEngine.NONE) == 4, "tamaño");
            });
            test("bloquea destino dentro del origen", () -> {
                fails(() -> FileEngine.copy(tree, new File(tree, "vacía"), FileEngine.NONE));
                fails(() -> FileEngine.move(tree, tree, FileEngine.NONE));
            });
            test("mover y conservar conflictos", () -> {
                File f = write(src, "mover.txt", "m");
                write(dst, "mover.txt", "previo");
                File result = FileEngine.move(f, dst, FileEngine.NONE);
                expect(!f.exists() && read(result).equals("m"), "movido");
                expect(read(new File(dst, "mover.txt")).equals("previo"), "previo intacto");
            });
            test("cancelación limpia staging y conserva origen", () -> {
                File f = write(src, "cancelar.txt", "cancel");
                fails(() -> FileEngine.copy(f, dst, new FileEngine.Progress() {
                    int calls;
                    public void check() { if (++calls >= 2) throw new CancellationException(); }
                    public void advance(long n, String s) {}
                }));
                expect(f.exists() && !new File(dst, "cancelar.txt").exists() && noStage(dst), "cancelación");
            });
            test("renombrar detecta conflicto", () -> {
                fails(() -> FileEngine.rename(data, "vacío.txt"));
                File renamed = FileEngine.rename(data, "renombrado.txt");
                expect(!data.exists() && read(renamed).equals("contenido original"), "renombrado");
            });
            test("renombrado por lote preserva extensiones", () -> {
                File a = write(src, "a.txt", "a"), b = write(src, "b.md", "b");
                List<File> result = FileEngine.bulkRename(List.of(a,b), "foto");
                expect(result.get(0).getName().equals("foto_001.txt") && result.get(1).getName().equals("foto_002.md"), "secuencia");
                expect(read(result.get(0)).equals("a") && read(result.get(1)).equals("b"), "contenido");
            });
            test("ZIP crea, lista y extrae estructura", () -> {
                File archive = FileEngine.createZip(List.of(tree), dst, "prueba", FileEngine.NONE);
                List<String> names = FileEngine.zipEntries(archive, FileEngine.NONE);
                expect(names.contains("carpeta/hijo.txt") && names.contains("carpeta/vacía/"), "estructura");
                File extracted = FileEngine.extractZip(archive, dst, FileEngine.NONE);
                expect(read(new File(extracted, "carpeta/hijo.txt")).equals("hola"), "contenido");
                expect(noStage(dst), "staging eliminado");
            });
            test("bloqueo Zip Slip", () -> {
                File malicious = new File(src, "mal.zip"); zip(malicious, "../escape.txt", "no");
                fails(() -> FileEngine.extractZip(malicious, dst, FileEngine.NONE));
                fails(() -> FileEngine.zipEntries(malicious, FileEngine.NONE));
                expect(!new File(dst, "escape.txt").exists() && !new File(root, "escape.txt").exists() && noStage(dst), "no escapes");
            });
            test("no sigue enlaces simbólicos", () -> {
                File out = write(root, "no-borrar.txt", "seguro");
                Path link = Files.createSymbolicLink(new File(src, "link").toPath(), out.toPath());
                fails(() -> FileEngine.copy(link.toFile(), dst, FileEngine.NONE));
                FileEngine.delete(link.toFile(), FileEngine.NONE);
                expect(out.exists() && read(out).equals("seguro"), "destino intacto");
            });
            test("eliminación recursiva explícita", () -> {
                File f = dir(dst, "eliminar"); write(f, "test", "x");
                FileEngine.delete(f, FileEngine.NONE);
                expect(!f.exists(), "eliminado");
            });
            System.out.println("\n" + passed + " pruebas correctas");
        } finally { FileEngine.delete(root, FileEngine.NONE); }
    }
}
