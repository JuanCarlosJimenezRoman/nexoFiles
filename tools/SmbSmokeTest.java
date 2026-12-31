import com.nexofiles.app.core.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;

/** Integration tests against the temporary Samba server that tools/test-smb.sh starts. */
public class SmbSmokeTest {
    interface Checked { void run() throws Exception; }
    static int passed;
    static void test(String name, Checked c) throws Exception { c.run(); passed++; System.out.println("PASS " + name); }
    static void expect(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static String fails(Checked c) throws Exception {
        try { c.run(); } catch (IOException | CancellationException e) { return String.valueOf(e.getMessage()); }
        throw new AssertionError("Se esperaba un fallo");
    }
    static List<String> names(SmbShare s, String folder) throws Exception { List<String> r = new ArrayList<>(); for (SmbShare.Item i : s.list(folder)) r.add(i.name()); Collections.sort(r); return r; }
    public static void main(String[] a) throws Exception {
        int port = Integer.parseInt(a[0]); Path served = Path.of(a[1]);
        FileEngine.Progress none = FileEngine.NONE;
        Path local = Files.createTempDirectory("nexo-smb-local");
        try (SmbShare s = SmbShare.open("127.0.0.1", port, "datos", "", "ana", "clave")) {
            test("errores de acceso claros", () -> {
                expect(fails(() -> SmbShare.open("127.0.0.1", port, "datos", "", "ana", "mala")).contains("contraseña"), "contraseña");
                expect(fails(() -> SmbShare.open("127.0.0.1", port, "nada", "", "ana", "clave")).contains("carpeta compartida"), "recurso");
                expect(fails(() -> SmbShare.open("127.0.0.1", 1, "datos", "", "ana", "clave")).contains("conectar"), "puerto");
            });
            Path tree = Files.createDirectories(local.resolve("álbum/sub"));
            byte[] big = new byte[5_000_003]; new Random(1).nextBytes(big);
            Files.write(tree.resolve("grande.bin"), big); Files.writeString(tree.getParent().resolve("ñ.txt"), "hola"); Files.createFile(tree.resolve("vacío"));
            test("subir una carpeta y no reemplazar", () -> {
                expect(s.upload(tree.getParent().toFile(), "", none).equals("álbum"), "nombre");
                expect(Arrays.equals(Files.readAllBytes(served.resolve("álbum/sub/grande.bin")), big), "bytes");
                expect(s.upload(tree.getParent().resolve("ñ.txt").toFile(), "álbum", none).equals("álbum/ñ (2).txt"), "sufijo");
                expect(names(s, "").equals(List.of("álbum")), "sin restos: " + names(s, ""));
            });
            test("descargar con contenido y fecha", () -> {
                Files.setLastModifiedTime(served.resolve("álbum/ñ.txt"), java.nio.file.attribute.FileTime.fromMillis(1_600_000_000_000L));
                File got = s.download("álbum", Files.createDirectory(local.resolve("bajada")).toFile(), none);
                expect(Arrays.equals(Files.readAllBytes(got.toPath().resolve("sub/grande.bin")), big) && new File(got, "sub/vacío").isFile(), "bytes");
                expect(new File(got, "ñ.txt").lastModified() == 1_600_000_000_000L, "fecha");
                expect(got.getParentFile().list().length == 1, "sin restos");
            });
            test("cancelar no deja restos en ningún lado", () -> {
                FileEngine.Progress stop = new FileEngine.Progress() { long n; public void check() { if (n > 1_000_000) throw new CancellationException(); } public void advance(long b, String x) { n += b; } };
                fails(() -> s.upload(tree.resolve("grande.bin").toFile(), "", stop));
                expect(names(s, "").equals(List.of("álbum")), "servidor");
                FileEngine.Progress stop2 = new FileEngine.Progress() { long n; public void check() { if (n > 1_000_000) throw new CancellationException(); } public void advance(long b, String x) { n += b; } };
                File dir = Files.createDirectory(local.resolve("cancelada")).toFile();
                fails(() -> s.download("álbum/sub/grande.bin", dir, stop2));
                expect(dir.list().length == 0, "local");
            });
            test("crear, renombrar y conflictos", () -> {
                s.createFolder("", "nueva"); s.createFile("nueva", "a.txt");
                expect(fails(() -> s.createFolder("", "nueva")).contains("Ya existe"), "carpeta repetida");
                s.createFile("nueva", "b.txt");
                expect(fails(() -> s.rename("nueva/a.txt", "b.txt")).contains("Ya existe"), "renombrar encima");
                fails(() -> s.createFile("nueva", "../escape")); fails(() -> s.rename("nueva/a.txt", "x\\y"));
                s.rename("nueva/a.txt", "c.txt"); s.rename("nueva", "otra");
                expect(names(s, "otra").equals(List.of("b.txt", "c.txt")), "nombres");
            });
            test("mover y copiar dentro del servidor", () -> {
                expect(s.moveInside("otra/b.txt", "álbum").equals("álbum/b.txt"), "mover");
                expect(s.copyTo("álbum", s, "otra", none).equals("otra/álbum"), "copiar");
                expect(Arrays.equals(Files.readAllBytes(served.resolve("otra/álbum/sub/grande.bin")), big), "bytes");
                fails(() -> s.moveInside("álbum", "álbum/sub")); fails(() -> s.copyTo("álbum", s, "ÁLBUM/sub", none));
            });
            test("solo lectura", () -> {
                try (SmbShare r = SmbShare.open("127.0.0.1", port, "lectura", "", "ana", "clave")) {
                    expect(names(r, "").contains("álbum"), "lista");
                    expect(fails(() -> r.createFolder("", "x")).contains("permiso"), "mensaje");
                    expect(fails(() -> r.upload(tree.resolve("vacío").toFile(), "", none)).contains("permiso"), "subir");
                }
            });
            test("borrar no sigue enlaces fuera de la carpeta", () -> {
                Path outside = Files.createDirectory(served.resolveSibling("fuera")); Files.writeString(outside.resolve("valioso"), "x");
                Files.createSymbolicLink(served.resolve("otra/enlace"), outside);
                System.out.println("  visible: " + names(s, "otra") + " oculto: " + s.hasSkipped("otra"));
                try { s.delete("otra", none); } catch (IOException e) { System.out.println("  " + e.getMessage()); }
                expect(Files.exists(outside.resolve("valioso")), "destino del enlace intacto");
                s.delete("álbum", none);
                expect(!names(s, "").contains("álbum"), "borrado"); fails(() -> s.delete("", none));
            });
            // Guests have no key: they cannot encrypt, and with SMB 2.1 the library times out.
            if ("required".equals(System.getenv("SMB_ENCRYPT")) || "SMB2_10".equals(System.getenv("SMB_MAX"))) System.out.println("OMITIDA acceso de invitado");
            else test("acceso de invitado", () -> { try (SmbShare g = SmbShare.open("127.0.0.1", port, "publico", "", "", "")) { g.list(""); } });
            test("detecta la conexión cerrada", () -> { SmbShare t = SmbShare.open("127.0.0.1", port, "datos", "", "ana", "clave"); expect(t.isConnected(), "abierta"); t.close(); expect(!t.isConnected(), "cerrada"); fails(() -> t.list("")); });
        } finally { FileEngine.delete(local.toFile(), none); }
        System.out.println("\n" + passed + " pruebas correctas");
        System.exit(0);
    }
}
