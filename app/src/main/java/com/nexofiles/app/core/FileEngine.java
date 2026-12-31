package com.nexofiles.app.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import com.github.junrar.Archive;
import com.github.junrar.rarfile.FileHeader;
import net.lingala.zip4j.exception.ZipException;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Disk-only operations. Call from an I/O worker. Never overwrite existing files. */
public final class FileEngine {
    private FileEngine() {}
    private static final int BUFFER = 256 * 1024;
    private static final int MAX_ZIP_ENTRIES = 100_000;
    private static final long MAX_ZIP_BYTES = 20L * 1024 * 1024 * 1024;

    public interface Progress {
        void check();
        void advance(long bytes, String name);
    }
    public static final Progress NONE = new Progress() {
        public void check() {}
        public void advance(long bytes, String name) {}
    };

    /** The archive needs a password, or the one supplied is wrong. */
    public static final class PasswordRequired extends IOException {
        public PasswordRequired(String message, Throwable cause) { super(message, cause); }
    }

    public static String validateName(String name) throws IOException {
        if (name == null || name.trim().isEmpty() || name.equals(".") || name.equals("..")
                || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf(0) >= 0)
            throw new IOException("Nombre no válido");
        return name;
    }
    private static Path realFolder(File directory) throws IOException {
        Path p = directory.toPath().toRealPath();
        if (!Files.isDirectory(p)) throw new IOException("La carpeta no existe: " + directory);
        return p;
    }
    private static boolean exists(Path p) { return Files.exists(p, NOFOLLOW_LINKS); }
    public static File unique(File dir, String name) throws IOException {
        validateName(name);
        Path base = realFolder(dir);
        Path candidate = base.resolve(name);
        if (!exists(candidate)) return candidate.toFile();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; i < 100_000; i++) {
            candidate = base.resolve(stem + " (" + i + ")" + ext);
            if (!exists(candidate)) return candidate.toFile();
        }
        throw new IOException("Demasiados nombres duplicados");
    }
    private static Path checkSource(File source) throws IOException {
        Path p = source.toPath().toAbsolutePath().normalize();
        if (Files.isSymbolicLink(p)) throw new IOException("No se siguen enlaces simbólicos");
        return p.toRealPath();
    }
    private static void checkDestination(Path source, Path dir) throws IOException {
        if (Files.isDirectory(source) && dir.startsWith(source))
            throw new IOException("No se puede copiar o mover una carpeta dentro de sí misma");
    }

    public static File createFolder(File parent, String name) throws IOException {
        return Files.createDirectory(realFolder(parent).resolve(validateName(name))).toFile();
    }
    public static File createFile(File parent, String name) throws IOException {
        return Files.createFile(realFolder(parent).resolve(validateName(name))).toFile();
    }
    public static File rename(File source, String name) throws IOException {
        Path from = checkSource(source);
        Path to = from.resolveSibling(validateName(name));
        if (from.equals(to)) return source;
        if (exists(to)) throw new FileAlreadyExistsException(to.toString());
        return Files.move(from, to).toFile();
    }

    public static final String TRASH_PREFIX = ".nexo-trash-";
    public static final String STAGE_PREFIX = ".nexo-stage-";
    private static final int UUID_LENGTH = 36;

    /** Move an item beside itself to a hidden recoverable name on the same volume. */
    public static File trash(File source) throws IOException {
        Path from = checkSource(source);
        Path target = from.resolveSibling(TRASH_PREFIX + UUID.randomUUID() + "-" + from.getFileName());
        return Files.move(from, target).toFile();
    }
    /** Original location encoded in a trashed name, or null when the name is not ours. */
    public static File trashOrigin(File trashed) {
        String name = trashed.getName();
        int start = TRASH_PREFIX.length() + UUID_LENGTH;
        if (!name.startsWith(TRASH_PREFIX) || name.length() <= start + 1 || name.charAt(start) != '-') return null;
        try { UUID.fromString(name.substring(TRASH_PREFIX.length(), start)); }
        catch (IllegalArgumentException invalid) { return null; }
        return new File(trashed.getParentFile(), name.substring(start + 1));
    }
    /** Move an item to an exact path. Never replaces an existing item. */
    public static File moveTo(File source, File target, Progress p) throws IOException {
        validateName(target.getName());
        Path from = checkSource(source), dest = realFolder(target.getParentFile());
        checkDestination(from, dest);
        Path to = dest.resolve(target.getName());
        if (exists(to)) throw new FileAlreadyExistsException(to.toString());
        return moveExact(from, to, p);
    }

    /** Preflight every name, then rename. On failure attempt rollback of completed items. */
    public static List<File> bulkRename(List<File> files, String prefix) throws IOException {
        validateName(prefix);
        if (files.isEmpty()) throw new IOException("Selecciona archivos");
        List<Path> sources = new ArrayList<>(), targets = new ArrayList<>();
        Set<Path> uniqueTargets = new HashSet<>();
        for (int i = 0; i < files.size(); i++) {
            Path src = checkSource(files.get(i));
            String name = src.getFileName().toString();
            int dot = name.lastIndexOf('.');
            String ext = !Files.isDirectory(src) && dot > 0 ? name.substring(dot) : "";
            Path dst = src.resolveSibling(validateName(prefix + "_" + String.format(Locale.ROOT, "%03d", i + 1) + ext));
            if ((!src.equals(dst) && exists(dst)) || !uniqueTargets.add(dst)) throw new IOException("Ya existe: " + dst.getFileName());
            sources.add(src); targets.add(dst);
        }
        int completed = 0;
        try {
            for (; completed < sources.size(); completed++) {
                if (!sources.get(completed).equals(targets.get(completed))) Files.move(sources.get(completed), targets.get(completed));
            }
        } catch (IOException failure) {
            boolean restored = true;
            for (int i = completed - 1; i >= 0; i--) {
                try { if (!sources.get(i).equals(targets.get(i))) Files.move(targets.get(i), sources.get(i)); }
                catch (IOException rollback) { restored = false; failure.addSuppressed(rollback); }
            }
            if (!restored) throw new IOException("Renombrado interrumpido; revisa los nombres antes de reintentar", failure);
            throw failure;
        }
        List<File> result = new ArrayList<>();
        for (Path target : targets) result.add(target.toFile());
        return result;
    }

    public static long size(File source, Progress progress) throws IOException {
        progress.check();
        Path p = source.toPath();
        if (Files.isSymbolicLink(p)) return 0;
        if (Files.isRegularFile(p, NOFOLLOW_LINKS)) return Files.size(p);
        if (!Files.isDirectory(p, NOFOLLOW_LINKS)) return 0;
        long bytes = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
            for (Path item : ds) bytes += size(item.toFile(), progress);
        }
        return bytes;
    }

    public static File copy(File source, File targetDir, Progress progress) throws IOException {
        Path from = checkSource(source), dest = realFolder(targetDir);
        checkDestination(from, dest);
        return copyExact(from, unique(dest.toFile(), from.getFileName().toString()).toPath(), progress);
    }
    private static File copyExact(Path from, Path finalPath, Progress progress) throws IOException {
        Path staging = Files.createTempDirectory(finalPath.getParent(), STAGE_PREFIX);
        Path staged = staging.resolve("item");
        try {
            copyTree(from, staged, progress);
            progress.check();
            Files.move(staged, finalPath); // No REPLACE_EXISTING; conflicts never destroy user data.
            return finalPath.toFile();
        } finally {
            cleanStage(staging);
        }
    }
    private static void copyTree(Path from, Path to, Progress p) throws IOException {
        p.check();
        if (Files.isSymbolicLink(from)) throw new IOException("No se siguen enlaces simbólicos: " + from);
        if (Files.isDirectory(from, NOFOLLOW_LINKS)) {
            Files.createDirectory(to);
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(from)) {
                for (Path item : ds) copyTree(item, to.resolve(item.getFileName()), p);
            }
        } else if (Files.isRegularFile(from, NOFOLLOW_LINKS)) {
            try (InputStream in = Files.newInputStream(from); OutputStream out = Files.newOutputStream(to, StandardOpenOption.CREATE_NEW)) {
                transfer(in, out, p, from.getFileName().toString(), Long.MAX_VALUE);
            }
        } else throw new IOException("Tipo de archivo no compatible: " + from);
        try { Files.setLastModifiedTime(to, Files.getLastModifiedTime(from, NOFOLLOW_LINKS)); }
        catch (IOException ignored) { /* Some storage providers don't preserve timestamps. */ }
    }
    public static File move(File source, File targetDir, Progress p) throws IOException {
        Path from = checkSource(source), dest = realFolder(targetDir);
        checkDestination(from, dest);
        if (dest.equals(from.getParent())) return source;
        return moveExact(from, unique(dest.toFile(), from.getFileName().toString()).toPath(), p);
    }
    private static File moveExact(Path from, Path target, Progress p) throws IOException {
        p.check();
        // Rename is preferred, but only within the same file store.
        boolean sameStore = false;
        try { sameStore = Files.getFileStore(from).equals(Files.getFileStore(target.getParent())); } catch (IOException ignored) {}
        if (sameStore) {
            try { return Files.move(from, target).toFile(); }
            catch (FileAlreadyExistsException conflict) { throw conflict; }
            catch (IOException failure) {
                if (!exists(from) || exists(target)) throw failure;
            }
        }
        // Commit an entire copy before removing any source. Retain destination if removal fails.
        File copied = copyExact(from, target, p);
        p.check();
        verifyTree(from, copied.toPath(), p);
        p.check();
        try { delete(from.toFile(), NONE); }
        catch (IOException failure) { throw new IOException("Copia creada en " + copied + "; el origen no se eliminó por completo", failure); }
        return copied;
    }
    private static void verifyTree(Path from, Path to, Progress p) throws IOException {
        p.check();
        if (Files.isSymbolicLink(from) || Files.isSymbolicLink(to)) throw new IOException("Enlace simbólico durante verificación");
        if (Files.isDirectory(from, NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(to, NOFOLLOW_LINKS)) throw new IOException("La copia no coincide");
            int a = 0, b = 0;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(from)) {
                for (Path item : ds) { verifyTree(item, to.resolve(item.getFileName()), p); a++; }
            }
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(to)) { for (Path ignored : ds) b++; }
            if (a != b) throw new IOException("Cambió el contenido de la carpeta; se conserva el origen");
        } else {
            if (!Files.isRegularFile(to, NOFOLLOW_LINKS) || Files.size(from) != Files.size(to)) throw new IOException("La copia no coincide; se conserva el origen");
            try (InputStream a = new BufferedInputStream(Files.newInputStream(from)); InputStream b = new BufferedInputStream(Files.newInputStream(to))) {
                byte[] x = new byte[BUFFER], y = new byte[BUFFER];
                while (true) {
                    p.check();
                    int n = readChunk(a, x), m = readChunk(b, y);
                    if (n != m) throw new IOException("La copia no coincide; se conserva el origen");
                    for (int i = 0; i < n; i++) if (x[i] != y[i]) throw new IOException("La copia no coincide; se conserva el origen");
                    if (n == 0) break;
                }
            }
        }
    }
    private static int readChunk(InputStream in, byte[] buffer) throws IOException {
        int read = 0;
        while (read < buffer.length) {
            int n = in.read(buffer, read, buffer.length - read);
            if (n < 0) break;
            read += n;
        }
        return read;
    }
    public static void delete(File source, Progress p) throws IOException {
        Path from = source.toPath().toAbsolutePath().normalize();
        if (from.getParent() == null) throw new IOException("No se permite eliminar la raíz");
        p.check();
        if (Files.isDirectory(from, NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(from)) {
                for (Path item : ds) delete(item.toFile(), p);
            }
        }
        Files.delete(from);
        p.advance(0, source.getName());
    }
    private static void cleanStage(Path stage) {
        if (!exists(stage)) return;
        try { delete(stage.toFile(), NONE); } catch (IOException ignored) {}
    }

    private static long transfer(InputStream in, OutputStream out, Progress p, String name, long max) throws IOException {
        byte[] buffer = new byte[BUFFER];
        long written = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            p.check();
            if (n > max - written) throw new IOException("Límite de extracción excedido");
            out.write(buffer, 0, n);
            written += n;
            p.advance(n, name);
        }
        return written;
    }

    private static String validateZipPath(String name) throws IOException {
        if (name.isEmpty() || name.startsWith("/") || name.startsWith("\\") || name.contains("\\")
                || name.contains(":") || name.indexOf(0) >= 0)
            throw new IOException("Ruta ZIP no segura: " + name);
        for (String part : name.split("/", -1)) {
            if (part.equals("..") || part.equals(".")) throw new IOException("Ruta ZIP no segura: " + name);
        }
        return name;
    }
    private static List<String> zipEntries(File archive, Progress p) throws IOException {
        List<String> result = new ArrayList<>();
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                p.check();
                if (result.size() >= MAX_ZIP_ENTRIES) throw new IOException("ZIP demasiado grande");
                result.add(validateZipPath(entries.nextElement().getName()));
            }
        }
        return result;
    }
    private static File extractZip(File archive, File destination, String password, Progress p) throws IOException {
        if (isEncryptedZip(archive)) return extractEncryptedZip(archive, destination, password, p);
        Path dest = realFolder(destination);
        Path target = unique(dest.toFile(), archiveBaseName(archive)).toPath();
        Path staging = Files.createTempDirectory(dest, STAGE_PREFIX);
        try (ZipFile zip = new ZipFile(archive)) {
            int count = 0;
            long remaining = MAX_ZIP_BYTES;
            Set<Path> seen = new HashSet<>();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                p.check();
                if (++count > MAX_ZIP_ENTRIES) throw new IOException("ZIP demasiado grande");
                ZipEntry e = entries.nextElement();
                Path to = staging.resolve(validateZipPath(e.getName())).normalize();
                if (!to.startsWith(staging) || to.equals(staging) || !seen.add(to))
                    throw new IOException("Ruta ZIP ambigua o insegura: " + e.getName());
                if (e.isDirectory()) Files.createDirectories(to);
                else {
                    if (e.getSize() > remaining) throw new IOException("ZIP excede 20 GiB extraídos");
                    Files.createDirectories(to.getParent());
                    CRC32 crc = new CRC32();
                    try (InputStream in = new CheckedInputStream(zip.getInputStream(e), crc);
                         OutputStream out = Files.newOutputStream(to, StandardOpenOption.CREATE_NEW)) {
                        remaining -= transfer(in, out, p, e.getName(), remaining);
                    }
                    if (e.getCrc() != -1 && crc.getValue() != e.getCrc()) throw new IOException("CRC incorrecto: " + e.getName());
                }
            }
            p.check();
            return Files.move(staging, target).toFile();
        } finally {
            cleanStage(staging);
        }
    }

    private static final String[][] ARCHIVE_SUFFIXES = {
        {".tar.gz", "tgz"}, {".tgz", "tgz"}, {".tar.bz2", "tbz"}, {".tbz2", "tbz"}, {".tbz", "tbz"},
        {".tar.xz", "txz"}, {".txz", "txz"}, {".tar", "tar"}, {".zip", "zip"}, {".7z", "7z"}, {".rar", "rar"},
        {".gz", "gz"}, {".bz2", "bz2"}, {".xz", "xz"}
    };
    private static String[] archiveSuffix(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String[] pair : ARCHIVE_SUFFIXES) if (lower.endsWith(pair[0])) return pair;
        return null;
    }
    public static boolean isArchive(String name) { return archiveSuffix(name) != null; }
    private static String archiveKind(File archive) throws IOException {
        String[] pair = archiveSuffix(archive.getName());
        if (pair == null) throw new IOException("Formato de archivo no compatible");
        return pair[1];
    }
    private static String archiveBaseName(File archive) {
        String[] pair = archiveSuffix(archive.getName());
        String name = pair == null ? archive.getName() : archive.getName().substring(0, archive.getName().length() - pair[0].length());
        return name.isEmpty() ? "Extraído" : name;
    }

    /** List the paths in an archive; folders end in "/". */
    public static List<String> archiveEntries(File archive, Progress p) throws IOException {
        String kind = archiveKind(archive);
        switch (kind) {
            case "zip": return zipEntries(archive, p);
            case "7z": return sevenZEntries(archive, p);
            case "rar": return rarEntries(archive, p);
            case "gz": case "bz2": case "xz": return List.of(archiveBaseName(archive));
            default: return tarEntries(archive, kind, p);
        }
    }
    /** Extract beside existing items. A null or empty password means none. */
    public static File extractArchive(File archive, File destination, String password, Progress p) throws IOException {
        String secret = password == null || password.isEmpty() ? null : password;
        String kind = archiveKind(archive);
        switch (kind) {
            case "zip": return extractZip(archive, destination, secret, p);
            case "7z": return extractSevenZ(archive, destination, secret, p);
            case "rar": return extractRar(archive, destination, secret, p);
            case "gz": case "bz2": case "xz": return extractSingle(archive, destination, kind, p);
            default: return extractTar(archive, destination, kind, p);
        }
    }

    private static InputStream decompress(File archive, String kind) throws IOException {
        InputStream raw = new BufferedInputStream(Files.newInputStream(archive.toPath()));
        try {
            switch (kind) {
                case "gz": case "tgz": return new GzipCompressorInputStream(raw, true);
                case "bz2": case "tbz": return new BZip2CompressorInputStream(raw, true);
                case "xz": case "txz": return new XZCompressorInputStream(raw, true);
                default: return raw;
            }
        } catch (IOException | RuntimeException failure) { raw.close(); throw failure; }
    }
    /** Resolve an entry inside staging, refusing traversal and duplicates. */
    private static Path stagedEntry(Path staging, String name, Set<Path> seen) throws IOException {
        Path to = staging.resolve(validateZipPath(name)).normalize();
        if (!to.startsWith(staging) || to.equals(staging) || !seen.add(to)) throw new IOException("Ruta ambigua o insegura: " + name);
        return to;
    }

    private static boolean isEncryptedZip(File archive) throws IOException {
        try (net.lingala.zip4j.ZipFile zip = new net.lingala.zip4j.ZipFile(archive)) { return zip.isEncrypted(); }
        catch (ZipException unreadable) { return false; } // java.util.zip will report the real error.
    }
    private static File extractEncryptedZip(File archive, File destination, String password, Progress p) throws IOException {
        if (password == null) throw new PasswordRequired("El ZIP necesita contraseña", null);
        Path dest = realFolder(destination);
        Path target = unique(dest.toFile(), archiveBaseName(archive)).toPath();
        Path staging = Files.createTempDirectory(dest, STAGE_PREFIX);
        try (net.lingala.zip4j.ZipFile zip = new net.lingala.zip4j.ZipFile(archive, password.toCharArray())) {
            int count = 0; long remaining = MAX_ZIP_BYTES; Set<Path> seen = new HashSet<>();
            for (net.lingala.zip4j.model.FileHeader entry : zip.getFileHeaders()) {
                p.check(); if (++count > MAX_ZIP_ENTRIES) throw new IOException("ZIP demasiado grande");
                Path to = stagedEntry(staging, entry.getFileName(), seen);
                if (entry.isDirectory()) { Files.createDirectories(to); continue; }
                Files.createDirectories(to.getParent());
                try (InputStream in = zip.getInputStream(entry); OutputStream out = Files.newOutputStream(to, StandardOpenOption.CREATE_NEW)) {
                    remaining -= transfer(in, out, p, entry.getFileName(), remaining);
                }
            }
            p.check(); return Files.move(staging, target).toFile();
        } catch (ZipException e) {
            if (e.getType() == ZipException.Type.WRONG_PASSWORD) throw new PasswordRequired("Contraseña incorrecta", e);
            throw e;
        } finally { cleanStage(staging); }
    }

    private static List<String> tarEntries(File archive, String kind, Progress p) throws IOException {
        List<String> result = new ArrayList<>();
        try (TarArchiveInputStream in = new TarArchiveInputStream(decompress(archive, kind))) {
            TarArchiveEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                p.check();
                if (result.size() >= MAX_ZIP_ENTRIES) throw new IOException("Archivo demasiado grande");
                result.add(validateZipPath(entry.getName()));
            }
        }
        return result;
    }
    private static File extractTar(File archive, File destination, String kind, Progress p) throws IOException {
        Path dest = realFolder(destination);
        Path target = unique(dest.toFile(), archiveBaseName(archive)).toPath();
        Path staging = Files.createTempDirectory(dest, STAGE_PREFIX);
        try (TarArchiveInputStream in = new TarArchiveInputStream(decompress(archive, kind))) {
            TarArchiveEntry entry; int count = 0; long remaining = MAX_ZIP_BYTES; Set<Path> seen = new HashSet<>();
            while ((entry = in.getNextEntry()) != null) {
                p.check(); if (++count > MAX_ZIP_ENTRIES) throw new IOException("Archivo demasiado grande");
                if (entry.isSymbolicLink() || entry.isLink()) throw new IOException("No se extraen enlaces desde TAR");
                Path to = stagedEntry(staging, entry.getName(), seen);
                if (entry.isDirectory()) { Files.createDirectories(to); continue; }
                Files.createDirectories(to.getParent());
                try (OutputStream out = Files.newOutputStream(to, StandardOpenOption.CREATE_NEW)) { remaining -= transfer(in, out, p, entry.getName(), remaining); }
            }
            p.check(); return Files.move(staging, target).toFile();
        } finally { cleanStage(staging); }
    }
    private static File extractSingle(File archive, File destination, String kind, Progress p) throws IOException {
        Path dest = realFolder(destination);
        String name = archiveBaseName(archive);
        Path target = unique(dest.toFile(), name).toPath();
        Path temp = Files.createTempFile(dest, STAGE_PREFIX, ".tmp");
        try {
            try (InputStream in = decompress(archive, kind); OutputStream out = Files.newOutputStream(temp)) { transfer(in, out, p, name, MAX_ZIP_BYTES); }
            p.check(); return Files.move(temp, target).toFile();
        } finally { cleanStage(temp); }
    }

    private static SevenZFile openSevenZ(File archive, String password) throws IOException {
        SevenZFile.Builder builder = SevenZFile.builder().setFile(archive);
        if (password != null) builder.setPassword(password.toCharArray());
        try { return builder.get(); }
        catch (org.apache.commons.compress.PasswordRequiredException e) { throw new PasswordRequired("El 7z necesita contraseña", e); }
        catch (IOException e) {
            if (password != null) throw new PasswordRequired("Contraseña incorrecta o 7z dañado", e);
            throw e;
        }
    }
    private static List<String> sevenZEntries(File archive, Progress p) throws IOException {
        List<String> result = new ArrayList<>();
        try (SevenZFile seven = openSevenZ(archive, null)) {
            for (SevenZArchiveEntry entry : seven.getEntries()) {
                p.check(); if (result.size() >= MAX_ZIP_ENTRIES) throw new IOException("Archivo demasiado grande");
                result.add(validateZipPath(entry.getName() + (entry.isDirectory() && !entry.getName().endsWith("/") ? "/" : "")));
            }
        }
        return result;
    }
    private static File extractSevenZ(File archive, File destination, String password, Progress p) throws IOException {
        Path dest = realFolder(destination);
        Path target = unique(dest.toFile(), archiveBaseName(archive)).toPath();
        Path staging = Files.createTempDirectory(dest, STAGE_PREFIX);
        try (SevenZFile seven = openSevenZ(archive, password)) {
            int count = 0; long remaining = MAX_ZIP_BYTES; Set<Path> seen = new HashSet<>();
            SevenZArchiveEntry entry;
            // Sequential reads keep solid archives linear instead of re-decoding every block.
            while ((entry = nextSevenZ(seven, password)) != null) {
                p.check(); if (++count > MAX_ZIP_ENTRIES) throw new IOException("Archivo demasiado grande");
                Path to = stagedEntry(staging, entry.getName(), seen);
                if (entry.isDirectory()) { Files.createDirectories(to); continue; }
                Files.createDirectories(to.getParent());
                try (OutputStream out = Files.newOutputStream(to, StandardOpenOption.CREATE_NEW)) {
                    remaining -= transfer(sevenZStream(seven, password), out, p, entry.getName(), remaining);
                }
            }
            p.check(); return Files.move(staging, target).toFile();
        } finally { cleanStage(staging); }
    }
    private static IOException sevenZFailure(IOException e, String password) {
        if (e instanceof org.apache.commons.compress.PasswordRequiredException) return new PasswordRequired("El 7z necesita contraseña", e);
        return password != null ? new PasswordRequired("Contraseña incorrecta o 7z dañado", e) : e;
    }
    private static SevenZArchiveEntry nextSevenZ(SevenZFile seven, String password) throws IOException {
        try { return seven.getNextEntry(); } catch (IOException e) { throw sevenZFailure(e, password); }
    }
    /** Reads the current entry; decoding errors are kept apart from disk write errors. */
    private static InputStream sevenZStream(SevenZFile seven, String password) {
        return new InputStream() {
            @Override public int read() throws IOException { try { return seven.read(); } catch (IOException e) { throw sevenZFailure(e, password); } }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                try { return seven.read(b, off, len); } catch (IOException e) { throw sevenZFailure(e, password); }
            }
        };
    }

    private static List<String> rarEntries(File archive, Progress p) throws IOException {
        List<String> result = new ArrayList<>();
        try (Archive rar = new Archive(archive)) {
            for (FileHeader entry : rar.getFileHeaders()) {
                p.check(); if (result.size() >= MAX_ZIP_ENTRIES) throw new IOException("RAR demasiado grande");
                String name = entry.getFileName().replace('\\', '/'); result.add(validateZipPath(name + (entry.isDirectory() && !name.endsWith("/") ? "/" : "")));
            }
        } catch (com.github.junrar.exception.RarException e) { throw rarFailure(e, null, "No se pudo leer el RAR"); }
        return result;
    }
    private static IOException rarFailure(Exception e, String password, String message) {
        if (password != null) return new PasswordRequired("Contraseña incorrecta o RAR dañado", e);
        return new IOException(message, e);
    }
    private static File extractRar(File archive, File destination, String password, Progress p) throws IOException {
        Path dest = realFolder(destination);
        Path target = unique(dest.toFile(), archiveBaseName(archive)).toPath();
        Path staging = Files.createTempDirectory(dest, STAGE_PREFIX);
        try (Archive rar = password == null ? new Archive(archive) : new Archive(archive, password)) {
            if (password == null && rar.isEncrypted()) throw new PasswordRequired("El RAR necesita contraseña", null);
            int count = 0; long[] remaining = {MAX_ZIP_BYTES}; Set<Path> seen = new HashSet<>();
            for (FileHeader entry : rar.getFileHeaders()) {
                p.check(); if (++count > MAX_ZIP_ENTRIES) throw new IOException("RAR demasiado grande");
                String name = entry.getFileName().replace('\\', '/');
                Path to = stagedEntry(staging, name, seen);
                if (entry.isDirectory()) { Files.createDirectories(to); continue; }
                if (password == null && entry.isEncrypted()) throw new PasswordRequired("El RAR necesita contraseña", null);
                Files.createDirectories(to.getParent());
                // Enforce the limit and cancellation while writing, not after the disk is full.
                try (OutputStream out = new FilterOutputStream(Files.newOutputStream(to, StandardOpenOption.CREATE_NEW)) {
                    @Override public void write(byte[] b, int off, int len) throws IOException {
                        p.check();
                        if (len > remaining[0]) throw new IOException("Límite de extracción excedido");
                        out.write(b, off, len); remaining[0] -= len; p.advance(len, name);
                    }
                }) { rar.extractFile(entry, out); }
            }
            p.check(); return Files.move(staging, target).toFile();
        } catch (com.github.junrar.exception.RarException e) { throw rarFailure(e, password, "No se pudo extraer el RAR"); }
        finally { cleanStage(staging); }
    }
    public static File createZip(List<File> selected, File destination, String name, Progress p) throws IOException {
        if (selected.isEmpty()) throw new IOException("Selecciona archivos");
        if (!name.toLowerCase(Locale.ROOT).endsWith(".zip")) name += ".zip";
        Path dir = realFolder(destination);
        Path target = unique(dir.toFile(), validateName(name)).toPath();
        List<Path> sources = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (File file : selected) {
            Path from = checkSource(file);
            checkDestination(from, dir);
            if (!names.add(from.getFileName().toString())) throw new IOException("Nombres repetidos en el ZIP");
            sources.add(from);
        }
        Path temp = Files.createTempFile(dir, STAGE_PREFIX, ".zip");
        try {
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp))) {
                for (Path src : sources) zipTree(src, src.getFileName().toString(), out, p);
            }
            p.check();
            return Files.move(temp, target).toFile();
        } finally { cleanStage(temp); }
    }
    private static void zipTree(Path src, String name, ZipOutputStream out, Progress p) throws IOException {
        p.check();
        validateZipPath(name);
        if (Files.isSymbolicLink(src)) throw new IOException("No se archivan enlaces simbólicos");
        if (Files.isDirectory(src, NOFOLLOW_LINKS)) {
            out.putNextEntry(new ZipEntry(name + "/"));
            out.closeEntry();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(src)) {
                for (Path item : ds) zipTree(item, name + "/" + item.getFileName(), out, p);
            }
        } else if (Files.isRegularFile(src, NOFOLLOW_LINKS)) {
            out.putNextEntry(new ZipEntry(name));
            try (InputStream in = Files.newInputStream(src)) { transfer(in, out, p, name, Long.MAX_VALUE); }
            out.closeEntry();
        } else throw new IOException("Tipo no compatible: " + src);
    }
}
