package com.nexofiles.app.core;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.Arrays;

/** A UTF-8 file opened for editing. Saving never overwrites changes made elsewhere unless forced. */
public final class TextDocument {
    public static final int MAX_BYTES = 512 * 1024;
    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    /** The file changed on disk since it was opened. */
    public static final class Conflict extends IOException {
        public Conflict() { super("El archivo cambió en el disco desde que lo abriste"); }
    }

    public final File file;
    /** Text with "\n" line ends whenever the file used only "\r\n". */
    public final String text;
    private final byte[] original;
    private final boolean bom, crlf;

    private TextDocument(File file, String text, byte[] original, boolean bom, boolean crlf) {
        this.file = file; this.text = text; this.original = original; this.bom = bom; this.crlf = crlf;
    }

    public static TextDocument open(File file) throws IOException {
        if (Files.isSymbolicLink(file.toPath()) || !file.isFile()) throw new IOException("Solo se pueden editar archivos");
        byte[] bytes = readLimited(file);
        if (bytes == null) throw new IOException("El editor admite archivos de hasta 512 KB");
        boolean bom = bytes.length >= 3 && Arrays.equals(Arrays.copyOf(bytes, 3), BOM);
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, bom ? 3 : 0, bytes.length - (bom ? 3 : 0))).toString();
        } catch (CharacterCodingException e) { throw new IOException("El archivo no es texto UTF-8; editarlo podría dañarlo", e); }
        if (text.indexOf('\0') >= 0) throw new IOException("El archivo contiene datos binarios");
        String unix = text.replace("\r\n", "\n");
        // Mixed line ends are left untouched so that saving changes only what the user edits.
        boolean crlf = !unix.equals(text) && unix.indexOf('\r') < 0 && unix.replace("\n", "\r\n").equals(text);
        return new TextDocument(file, crlf ? unix : text, bytes, bom, crlf);
    }
    private static byte[] readLimited(File file) throws IOException {
        try (InputStream in = Files.newInputStream(file.toPath())) {
            // InputStream.readNBytes needs API 33; the app supports API 30.
            byte[] bytes = new byte[MAX_BYTES + 1];
            int size = 0, n;
            while (size < bytes.length && (n = in.read(bytes, size, bytes.length - size)) > 0) size += n;
            return size > MAX_BYTES ? null : Arrays.copyOf(bytes, size);
        }
    }

    /** Write beside the file and swap it in one step. Returns the document as now stored. */
    public TextDocument save(String edited, boolean force) throws IOException {
        byte[] body = (crlf ? edited.replace("\r\n", "\n").replace("\n", "\r\n") : edited).getBytes(StandardCharsets.UTF_8);
        byte[] bytes = body;
        if (bom) {
            bytes = Arrays.copyOf(BOM, BOM.length + body.length);
            System.arraycopy(body, 0, bytes, BOM.length, body.length);
        }
        if (bytes.length > MAX_BYTES) throw new IOException("El texto supera el límite de 512 KB");
        Path path = file.toPath();
        Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), FileEngine.STAGE_PREFIX, ".tmp");
        try {
            try (FileChannel out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                ByteBuffer data = ByteBuffer.wrap(bytes);
                while (data.hasRemaining()) out.write(data);
                out.force(true);
            }
            if (!force && (!file.isFile() || !Arrays.equals(readLimited(file), original))) throw new Conflict();
            try { Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
        return new TextDocument(file, edited, bytes, bom, crlf);
    }
}
