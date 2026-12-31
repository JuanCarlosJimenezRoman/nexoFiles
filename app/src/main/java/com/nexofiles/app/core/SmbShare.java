package com.nexofiles.app.core;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.mserref.NtStatus;
import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.msfscc.fileinformation.FileAllInformation;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.mssmb2.*;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.SmbConfig;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.DiskEntry;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.Share;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/**
 * One shared folder of an SMB 2/3 server. Paths are relative to it and use "/"; "" is its top.
 * Like FileEngine, it never replaces existing items and publishes copies only when complete.
 */
public final class SmbShare implements Closeable {
    private static final int BUFFER = 256 * 1024;
    private static final int MAX_DEPTH = 200;
    public record Item(String name, boolean directory, long size, long modified) {}
    /** The server refused the user or password. */
    public static final class LoginFailed extends IOException {
        LoginFailed(Throwable cause) { super("El servidor rechazó el usuario o la contraseña", cause); }
    }
    private interface Call<T> { T run() throws IOException; }

    private final SMBClient client;
    private final Connection connection;
    private final DiskShare disk;

    private SmbShare(SMBClient client, Connection connection, DiskShare disk) { this.client = client; this.connection = connection; this.disk = disk; }

    /** An empty user means guest access. */
    public static SmbShare open(String host, int port, String share, String domain, String user, String password) throws IOException {
        SMBClient client = new SMBClient(SmbConfig.builder()
            .withTimeout(20, TimeUnit.SECONDS).withSoTimeout(60, TimeUnit.SECONDS).withEncryptData(true).withBufferSize(1024 * 1024).build());
        try {
            Connection connection = client.connect(host, port);
            AuthenticationContext login = user.isEmpty() ? AuthenticationContext.guest() : new AuthenticationContext(user, password.toCharArray(), domain);
            Session session = connection.authenticate(login);
            // Servers may turn an unknown user into a guest. Say so instead of showing a different view.
            if (!user.isEmpty() && session.isGuest()) throw new LoginFailed(null);
            Share opened = session.connectShare(share);
            if (!(opened instanceof DiskShare)) { opened.close(); throw new IOException("«" + share + "» no es una carpeta compartida"); }
            return new SmbShare(client, connection, (DiskShare) opened);
        } catch (IOException | RuntimeException failure) { client.close(); throw explain(failure); }
    }
    public boolean isConnected() { return connection.isConnected() && disk.isConnected(); }
    @Override public void close() { client.close(); }

    static IOException explain(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof LoginFailed) return (LoginFailed) t;
            if (t instanceof SMBApiException) {
                NtStatus status = ((SMBApiException) t).getStatus();
                switch (status) {
                    case STATUS_LOGON_FAILURE: case STATUS_ACCOUNT_DISABLED: case STATUS_PASSWORD_EXPIRED: case STATUS_LOGON_TYPE_NOT_GRANTED: return new LoginFailed(e);
                    case STATUS_BAD_NETWORK_NAME: return new IOException("El servidor no tiene esa carpeta compartida", e);
                    case STATUS_ACCESS_DENIED: return new IOException("El servidor no te da permiso para esto", e);
                    case STATUS_OBJECT_NAME_COLLISION: return new IOException("Ya existe un elemento con ese nombre", e);
                    case STATUS_OBJECT_NAME_NOT_FOUND: case STATUS_OBJECT_PATH_NOT_FOUND: return new IOException("El elemento ya no existe en el servidor", e);
                    case STATUS_SHARING_VIOLATION: return new IOException("Otro equipo está usando el archivo", e);
                    default: return new IOException("El servidor respondió con un error: " + status, e);
                }
            }
            if (t instanceof java.net.UnknownHostException) return new IOException("No se encontró el servidor", e);
            if (t instanceof java.net.ConnectException || t instanceof java.net.SocketTimeoutException || t instanceof java.net.NoRouteToHostException)
                return new IOException("No se pudo conectar con el servidor. Comprueba que estés en su red", e);
        }
        return e instanceof IOException ? (IOException) e : new IOException("Se perdió la conexión con el servidor", e);
    }
    private static <T> T guard(Call<T> call) throws IOException {
        try { return call.run(); }
        catch (java.util.concurrent.CancellationException cancelled) { throw cancelled; }
        catch (com.hierynomus.smbj.common.SMBRuntimeException e) { throw explain(e); }
    }
    private static String wire(String path) { return path.replace('/', '\\'); }
    private static String join(String folder, String name) { return folder.isEmpty() ? name : folder + "/" + name; }
    private static String nameOf(String path) { return path.substring(path.lastIndexOf('/') + 1); }
    private static String parentOf(String path) { return path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : ""; }
    private static boolean has(long attributes, FileAttributes one) { return (attributes & one.getValue()) != 0; }

    /** Links and names that could escape a folder are left out, since the server chooses them. */
    public List<Item> list(String folder) throws IOException {
        return guard(() -> {
            List<Item> result = new ArrayList<>();
            for (FileIdBothDirectoryInformation f : disk.list(wire(folder))) {
                String name = f.getFileName();
                if (name.equals(".") || name.equals("..") || has(f.getFileAttributes(), FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT)) continue;
                try { FileEngine.validateName(name); } catch (IOException unsafe) { continue; }
                boolean directory = has(f.getFileAttributes(), FileAttributes.FILE_ATTRIBUTE_DIRECTORY);
                result.add(new Item(name, directory, directory ? 0 : f.getEndOfFile(), f.getLastWriteTime().toEpochMillis()));
            }
            return result;
        });
    }
    private boolean exists(String path) { return disk.fileExists(wire(path)) || disk.folderExists(wire(path)); }
    private boolean isFolder(String path) { return path.isEmpty() || disk.folderExists(wire(path)); }
    private String unique(String folder, String name) throws IOException {
        if (!exists(join(folder, name))) return join(folder, name);
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; i < 10_000; i++) {
            String candidate = join(folder, stem + " (" + i + ")" + ext);
            if (!exists(candidate)) return candidate;
        }
        throw new IOException("Demasiados nombres duplicados");
    }
    private com.hierynomus.smbj.share.File openRead(String path) {
        return disk.openFile(wire(path), EnumSet.of(AccessMask.GENERIC_READ), null, EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ), SMB2CreateDisposition.FILE_OPEN, null);
    }
    private com.hierynomus.smbj.share.File createNew(String path) {
        return disk.openFile(wire(path), EnumSet.of(AccessMask.GENERIC_WRITE), null, EnumSet.noneOf(SMB2ShareAccess.class), SMB2CreateDisposition.FILE_CREATE, null);
    }

    public void createFolder(String folder, String name) throws IOException {
        FileEngine.validateName(name);
        guard(() -> { disk.mkdir(wire(join(folder, name))); return null; });
    }
    public void createFile(String folder, String name) throws IOException {
        FileEngine.validateName(name);
        guard(() -> { createNew(join(folder, name)).close(); return null; });
    }
    public void rename(String path, String name) throws IOException {
        FileEngine.validateName(name);
        guard(() -> { relocate(path, join(parentOf(path), name)); return null; });
    }
    /** Server-side rename; the server refuses it if the target exists. */
    private void relocate(String from, String to) {
        Set<AccessMask> access = EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES);
        try (DiskEntry entry = disk.open(wire(from), access, null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)) { entry.rename(wire(to), false); }
    }
    /** Permanent: a server has no trash of ours. Links are removed, never followed. */
    public void delete(String path, FileEngine.Progress progress) throws IOException {
        if (path.isEmpty()) throw new IOException("No se permite eliminar la carpeta compartida");
        guard(() -> { deleteTree(path, progress, 0); return null; });
    }
    private void deleteTree(String path, FileEngine.Progress progress, int depth) throws IOException {
        progress.check();
        if (depth > MAX_DEPTH) throw new IOException("Demasiadas carpetas anidadas");
        if (isFolder(path)) {
            FileAllInformation info = disk.getFileInformation(wire(path));
            if (!has(info.getBasicInformation().getFileAttributes(), FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT)) {
                for (FileIdBothDirectoryInformation f : disk.list(wire(path))) {
                    String name = f.getFileName();
                    if (!name.equals(".") && !name.equals("..")) deleteTree(join(path, name), progress, depth + 1);
                }
            }
            disk.rmdir(wire(path), false);
        } else disk.rm(wire(path));
        progress.advance(0, nameOf(path));
    }

    /** Copy to a local folder. */
    public File download(String path, File targetDir, FileEngine.Progress progress) throws IOException {
        return guard(() -> {
            Path dir = targetDir.toPath().toRealPath();
            Path staging = Files.createTempDirectory(dir, FileEngine.STAGE_PREFIX);
            try {
                Path staged = staging.resolve("item");
                boolean folder = isFolder(path);
                downloadTree(path, folder, staged, progress, 0);
                progress.check();
                return Files.move(staged, FileEngine.unique(dir.toFile(), nameOf(path)).toPath()).toFile();
            } finally { try { FileEngine.delete(staging.toFile(), FileEngine.NONE); } catch (IOException ignored) {} }
        });
    }
    private void downloadTree(String path, boolean folder, Path to, FileEngine.Progress progress, int depth) throws IOException {
        progress.check();
        if (depth > MAX_DEPTH) throw new IOException("Demasiadas carpetas anidadas");
        if (folder) {
            Files.createDirectory(to);
            for (Item child : list(path)) downloadTree(join(path, child.name), child.directory, to.resolve(child.name), progress, depth + 1);
            return;
        }
        try (com.hierynomus.smbj.share.File remote = openRead(path)) {
            FileAllInformation info = remote.getFileInformation();
            long expected = info.getStandardInformation().getEndOfFile();
            try (InputStream in = remote.getInputStream(); OutputStream out = Files.newOutputStream(to, StandardOpenOption.CREATE_NEW)) { transfer(in, out, progress, nameOf(path)); }
            if (Files.size(to) != expected) throw new IOException("La descarga quedó incompleta: " + nameOf(path));
            to.toFile().setLastModified(info.getBasicInformation().getLastWriteTime().toEpochMillis());
        }
    }
    /** Copy a local item to a remote folder. Returns its new path. */
    public String upload(File source, String targetFolder, FileEngine.Progress progress) throws IOException {
        Path from = source.toPath();
        if (Files.isSymbolicLink(from)) throw new IOException("No se siguen enlaces simbólicos");
        return publish(targetFolder, source.getName(), staged -> uploadTree(from, staged, progress), progress);
    }
    private interface Fill { void into(String staged) throws IOException; }
    /** Fill a hidden temporary item on the server and give it its name once complete. */
    private String publish(String folder, String name, Fill fill, FileEngine.Progress progress) throws IOException {
        return guard(() -> {
            String staged = join(folder, FileEngine.STAGE_PREFIX + UUID.randomUUID());
            boolean published = false;
            try {
                fill.into(staged);
                progress.check();
                String target = unique(folder, name);
                relocate(staged, target);
                published = true;
                return target;
            } finally {
                if (!published) try { if (exists(staged)) deleteTree(staged, FileEngine.NONE, 0); } catch (IOException | RuntimeException ignored) {}
            }
        });
    }
    private void uploadTree(Path from, String to, FileEngine.Progress progress) throws IOException {
        progress.check();
        if (Files.isDirectory(from, NOFOLLOW_LINKS)) {
            disk.mkdir(wire(to));
            try (DirectoryStream<Path> children = Files.newDirectoryStream(from)) {
                for (Path child : children) uploadTree(child, join(to, child.getFileName().toString()), progress);
            }
        } else if (Files.isRegularFile(from, NOFOLLOW_LINKS)) {
            long sent;
            try (InputStream in = Files.newInputStream(from)) { sent = write(in, to, from.getFileName().toString(), progress); }
            if (sent != Files.size(from)) throw new IOException("El archivo cambió durante la copia: " + from.getFileName());
        } else throw new IOException("Tipo de archivo no compatible: " + from.getFileName());
    }
    private long write(InputStream in, String to, String name, FileEngine.Progress progress) throws IOException {
        long sent;
        try (com.hierynomus.smbj.share.File remote = createNew(to)) {
            try (OutputStream out = remote.getOutputStream()) { sent = transfer(in, out, progress, name); }
            remote.flush();
        }
        if (disk.getFileInformation(wire(to)).getStandardInformation().getEndOfFile() != sent) throw new IOException("La copia quedó incompleta: " + name);
        return sent;
    }
    /** Copy between two folders of this or another server, passing through this device. */
    public String copyTo(String path, SmbShare other, String targetFolder, FileEngine.Progress progress) throws IOException {
        refuseInside(path, other, targetFolder);
        return other.publish(targetFolder, nameOf(path), staged -> guard(() -> { copyTree(path, isFolder(path), other, staged, progress, 0); return null; }), progress);
    }
    private void refuseInside(String path, SmbShare other, String targetFolder) throws IOException {
        // Windows servers ignore case, so compare the same way.
        String a = path.toLowerCase(Locale.ROOT) + "/", b = targetFolder.toLowerCase(Locale.ROOT) + "/";
        if (other == this && b.startsWith(a)) throw new IOException("No se puede copiar o mover una carpeta dentro de sí misma");
    }
    private void copyTree(String path, boolean folder, SmbShare other, String to, FileEngine.Progress progress, int depth) throws IOException {
        progress.check();
        if (depth > MAX_DEPTH) throw new IOException("Demasiadas carpetas anidadas");
        if (folder) {
            other.disk.mkdir(wire(to));
            for (Item child : list(path)) copyTree(join(path, child.name), child.directory, other, join(to, child.name), progress, depth + 1);
        } else try (com.hierynomus.smbj.share.File remote = openRead(path); InputStream in = remote.getInputStream()) { other.write(in, to, nameOf(path), progress); }
    }
    /** Move inside this share without transferring the contents. */
    public String moveInside(String path, String targetFolder) throws IOException {
        refuseInside(path, this, targetFolder);
        if (parentOf(path).equals(targetFolder)) return path;
        return guard(() -> { String target = unique(targetFolder, nameOf(path)); relocate(path, target); return target; });
    }
    /** True if the tree holds something list() hides, which a move would therefore lose. */
    public boolean hasSkipped(String path) throws IOException {
        return guard(() -> skipped(path, 0));
    }
    private boolean skipped(String path, int depth) throws IOException {
        if (depth > MAX_DEPTH) return true;
        if (!isFolder(path)) return false;
        List<FileIdBothDirectoryInformation> raw = disk.list(wire(path));
        int all = 0;
        for (FileIdBothDirectoryInformation f : raw) if (!f.getFileName().equals(".") && !f.getFileName().equals("..")) all++;
        List<Item> visible = new ArrayList<>();
        for (FileIdBothDirectoryInformation f : raw) {
            String name = f.getFileName();
            if (name.equals(".") || name.equals("..")) continue;
            if (has(f.getFileAttributes(), FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT)) continue;
            try { FileEngine.validateName(name); } catch (IOException unsafe) { continue; }
            boolean directory = has(f.getFileAttributes(), FileAttributes.FILE_ATTRIBUTE_DIRECTORY);
            visible.add(new Item(name, directory, directory ? 0 : f.getEndOfFile(), f.getLastWriteTime().toEpochMillis()));
        }
        if (visible.size() != all) return true;
        for (Item child : visible) if (child.directory && skipped(join(path, child.name), depth + 1)) return true;
        return false;
    }

    private static long transfer(InputStream in, OutputStream out, FileEngine.Progress progress, String name) throws IOException {
        byte[] buffer = new byte[BUFFER];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            progress.check();
            out.write(buffer, 0, n);
            total += n;
            progress.advance(n, name);
        }
        return total;
    }
}
