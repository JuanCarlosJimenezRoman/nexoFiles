import com.nexofiles.app.core.*;
import org.apache.commons.compress.archivers.sevenz.*;
import org.apache.commons.compress.archivers.tar.*;
import org.apache.commons.compress.compressors.CompressorStreamFactory;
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
    static void needsPassword(Checked body) throws Exception {
        try { body.run(); throw new AssertionError("Se esperaba pedir contraseña"); }
        catch (FileEngine.PasswordRequired expected) {}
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
                List<String> names = FileEngine.archiveEntries(archive, FileEngine.NONE);
                expect(names.contains("carpeta/hijo.txt") && names.contains("carpeta/vacía/"), "estructura");
                File extracted = FileEngine.extractArchive(archive, dst, null, FileEngine.NONE);
                expect(read(new File(extracted, "carpeta/hijo.txt")).equals("hola"), "contenido");
                expect(noStage(dst), "staging eliminado");
            });
            test("bloqueo Zip Slip", () -> {
                File malicious = new File(src, "mal.zip"); zip(malicious, "../escape.txt", "no");
                fails(() -> FileEngine.extractArchive(malicious, dst, null, FileEngine.NONE));
                fails(() -> FileEngine.archiveEntries(malicious, FileEngine.NONE));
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
            test("TAR.GZ, TAR.BZ2, TAR.XZ y archivos sueltos", () -> {
                for (String[] f : new String[][]{{"gz","gz"},{"bz2","bzip2"},{"xz","xz"}}) {
                    File archive = new File(src, "paquete.tar." + f[0]);
                    try (TarArchiveOutputStream out = new TarArchiveOutputStream(new CompressorStreamFactory().createCompressorOutputStream(f[1], new FileOutputStream(archive)))) {
                        TarArchiveEntry entry = new TarArchiveEntry("dir/a.txt"); entry.setSize(4);
                        out.putArchiveEntry(entry); out.write("hola".getBytes()); out.closeArchiveEntry();
                    }
                    expect(FileEngine.archiveEntries(archive, FileEngine.NONE).equals(List.of("dir/a.txt")), "lista " + f[0]);
                    File result = FileEngine.extractArchive(archive, dst, null, FileEngine.NONE);
                    expect(result.getName().startsWith("paquete") && read(new File(result, "dir/a.txt")).equals("hola"), "tar." + f[0]);
                    File single = new File(src, "nota.txt." + f[0]);
                    try (OutputStream out = new CompressorStreamFactory().createCompressorOutputStream(f[1], new FileOutputStream(single))) { out.write("nota".getBytes()); }
                    expect(read(FileEngine.extractArchive(single, dst, null, FileEngine.NONE)).equals("nota"), f[0]);
                }
                expect(noStage(dst), "staging");
            });
            test("ZIP con contraseña", () -> {
                File archive = new File(src, "secreto.zip");
                net.lingala.zip4j.model.ZipParameters options = new net.lingala.zip4j.model.ZipParameters();
                options.setEncryptFiles(true); options.setEncryptionMethod(net.lingala.zip4j.model.enums.EncryptionMethod.AES);
                try (net.lingala.zip4j.ZipFile zip = new net.lingala.zip4j.ZipFile(archive, "clave".toCharArray())) { zip.addFolder(tree, options); }
                needsPassword(() -> FileEngine.extractArchive(archive, dst, null, FileEngine.NONE));
                needsPassword(() -> FileEngine.extractArchive(archive, dst, "mala", FileEngine.NONE));
                expect(read(new File(FileEngine.extractArchive(archive, dst, "clave", FileEngine.NONE), "carpeta/hijo.txt")).equals("hola"), "contenido");
                expect(noStage(dst), "staging");
            });
            test("7z con LZMA2 y con contraseña", () -> {
                for (String password : new String[]{null, "clave"}) {
                    File archive = new File(src, password == null ? "libre.7z" : "secreto.7z");
                    try (SevenZOutputFile out = password == null ? new SevenZOutputFile(archive) : new SevenZOutputFile(archive, password.toCharArray())) {
                        for (String name : new String[]{"dir/a.txt", "dir/b.txt"}) {
                            SevenZArchiveEntry entry = new SevenZArchiveEntry(); entry.setName(name);
                            out.putArchiveEntry(entry); out.write(name.getBytes()); out.closeArchiveEntry();
                        }
                    }
                    if (password != null) {
                        needsPassword(() -> FileEngine.extractArchive(archive, dst, null, FileEngine.NONE));
                        needsPassword(() -> FileEngine.extractArchive(archive, dst, "mala", FileEngine.NONE));
                    }
                    File result = FileEngine.extractArchive(archive, dst, password, FileEngine.NONE);
                    expect(read(new File(result, "dir/a.txt")).equals("dir/a.txt") && read(new File(result, "dir/b.txt")).equals("dir/b.txt"), "contenido");
                }
                expect(noStage(dst), "staging");
            });
            test("papelera: origen deducible y restauración", () -> {
                File f = write(src, "a-b.txt", "x");
                File stored = FileEngine.trash(f);
                expect(!f.exists() && f.getCanonicalFile().equals(FileEngine.trashOrigin(stored)), "origen");
                expect(FileEngine.trashOrigin(new File(src, ".nexo-trash-otro")) == null, "nombre ajeno");
                FileEngine.moveTo(stored, FileEngine.trashOrigin(stored), FileEngine.NONE);
                expect(read(f).equals("x"), "restaurado");
            });
            test("mover a ruta exacta sin reemplazar", () -> {
                File f = write(src, "exacto.txt", "x"), taken = write(dst, "ocupado.txt", "y");
                fails(() -> FileEngine.moveTo(f, taken, FileEngine.NONE));
                expect(f.exists() && read(taken).equals("y"), "intactos");
                expect(read(FileEngine.moveTo(f, new File(dst, "libre.txt"), FileEngine.NONE)).equals("x"), "movido");
            });
            test("analizador: grandes, vacías, candidatos y duplicados", () -> {
                File top = dir(root, "análisis"), a = dir(top, "a"), b = dir(top, "b");
                String big = "z".repeat(200_000);
                write(a, "uno.bin", big); write(b, "dos.bin", big); write(b, "otro.bin", big.substring(1) + "y");
                write(a, "viejo.TMP", "t"); File hollow = dir(a, "hueca"); dir(hollow, "dentro"); dir(dir(top, "raíz-vacía"), "nada");
                File trashed = FileEngine.trash(write(b, "basura.txt", "b"));
                StorageAnalyzer.Report r = StorageAnalyzer.analyze(top, true, System.currentTimeMillis(), FileEngine.NONE);
                expect(r.files == 4 && r.bytes == 600_001, "totales " + r.files + " " + r.bytes);
                expect(r.largest.get(0).size() == 200_000 && r.recent.size() == 4, "grandes y recientes");
                expect(r.emptyFolders.size() == 2 && r.emptyFolders.get(0).path().endsWith("hueca") && r.emptyFolders.get(1).path().endsWith("nada"), "vacías: " + r.emptyFolders);
                expect(r.leftovers.size() == 1 && r.trashed.equals(List.of(trashed.getCanonicalPath())), "candidatos");
                expect(r.duplicates.size() == 1 && r.duplicates.get(0).size() == 2, "duplicados: " + r.duplicates);
                expect(r.folders.get(0).path().endsWith("b"), "carpetas por tamaño");
                fails(() -> StorageAnalyzer.analyze(top, true, 0, new FileEngine.Progress() {
                    int calls;
                    public void check() { if (++calls > 5) throw new CancellationException(); }
                    public void advance(long n, String s) {}
                }));
            });
            test("comparación de carpetas", () -> {
                File x = dir(root, "x"), y = dir(root, "y"), xs = dir(x, "s"), ys = dir(y, "s");
                write(xs, "igual", "1"); write(ys, "igual", "1").setLastModified(1_000_000);
                write(xs, "cambia", "1"); write(ys, "cambia", "22"); write(x, "izq", ""); write(y, "der", "");
                Map<String, FolderCompare.State> r = new TreeMap<>();
                for (FolderCompare.Entry e : FolderCompare.compare(x, y, true, FileEngine.NONE)) r.put(e.relative(), e.state());
                expect(r.equals(Map.of("izq", FolderCompare.State.ONLY_LEFT, "der", FolderCompare.State.ONLY_RIGHT, "s/igual", FolderCompare.State.SAME, "s/cambia", FolderCompare.State.DIFFERENT)), r.toString());
                long different = FolderCompare.compare(x, y, false, FileEngine.NONE).stream().filter(e -> e.state() == FolderCompare.State.DIFFERENT).count();
                expect(different == 2, "la fecha cuenta sin comparar contenido");
                fails(() -> FolderCompare.compare(x, x, false, FileEngine.NONE));
            });
            test("editor: conserva formato, detecta conflictos y rechaza binarios", () -> {
                File f = write(src, "nota.txt", "\uFEFFuno\r\ndos\r\n");
                TextDocument doc = TextDocument.open(f);
                expect(doc.text.equals("uno\ndos\n"), "texto normalizado");
                TextDocument saved = doc.save("uno\ntres\n", false);
                expect(read(f).equals("\uFEFFuno\r\ntres\r\n"), "BOM y CRLF");
                write(src, "nota.txt", "externo");
                try { saved.save("mío", false); throw new AssertionError("conflicto no detectado"); } catch (TextDocument.Conflict ok) {}
                expect(read(f).equals("externo") && noStage(src), "externo intacto");
                saved.save("mío", true);
                expect(read(f).equals("\uFEFFmío"), "forzado");
                write(src, "mixto.txt", "a\r\nb\nc"); expect(TextDocument.open(new File(src, "mixto.txt")).text.equals("a\r\nb\nc"), "mixto");
                Files.write(new File(src, "bin").toPath(), new byte[]{(byte) 0xff, 0, 1}); fails(() -> TextDocument.open(new File(src, "bin")));
                Files.write(new File(src, "enorme").toPath(), new byte[TextDocument.MAX_BYTES + 1]); fails(() -> TextDocument.open(new File(src, "enorme")));
            });
            System.out.println("\n" + passed + " pruebas correctas");
        } finally { FileEngine.delete(root, FileEngine.NONE); }
    }
}
