package com.nexofiles.app.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Compares two folder trees without changing them. */
public final class FolderCompare {
    private FolderCompare() {}
    public enum State { ONLY_LEFT, ONLY_RIGHT, DIFFERENT, SAME }
    /** relative uses "/" separators. A folder that exists on one side only is a single entry. */
    public record Entry(String relative, boolean directory, State state, long leftSize, long rightSize) {}

    /** Without content, files match when both size and date (within 2 s, FAT precision) match. */
    public static List<Entry> compare(File left, File right, boolean content, FileEngine.Progress progress) throws IOException {
        Path a = left.toPath().toRealPath(), b = right.toPath().toRealPath();
        if (a.equals(b)) throw new IOException("Los dos paneles muestran la misma carpeta");
        List<Entry> result = new ArrayList<>();
        walk(a, b, "", content, progress, result);
        return result;
    }
    private static SortedMap<String, Path> children(Path dir, FileEngine.Progress progress) throws IOException {
        SortedMap<String, Path> map = new TreeMap<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path p : stream) {
                progress.check();
                String name = p.getFileName().toString();
                if (!name.startsWith(".nexo-") && !Files.isSymbolicLink(p)) map.put(name, p);
            }
        } catch (DirectoryIteratorException e) { throw e.getCause(); }
        return map;
    }
    private static long size(Path p) throws IOException { return Files.isDirectory(p, NOFOLLOW_LINKS) ? 0 : Files.size(p); }
    private static void walk(Path a, Path b, String prefix, boolean content, FileEngine.Progress progress, List<Entry> out) throws IOException {
        SortedMap<String, Path> left = children(a, progress), right = children(b, progress);
        SortedSet<String> names = new TreeSet<>(left.keySet());
        names.addAll(right.keySet());
        for (String name : names) {
            progress.check();
            if (out.size() >= StorageAnalyzer.MAX_ITEMS) throw new IOException("Demasiados elementos para comparar");
            Path x = left.get(name), y = right.get(name);
            String relative = prefix + name;
            progress.advance(0, relative);
            if (y == null) { out.add(new Entry(relative, Files.isDirectory(x), State.ONLY_LEFT, size(x), 0)); continue; }
            if (x == null) { out.add(new Entry(relative, Files.isDirectory(y), State.ONLY_RIGHT, 0, size(y))); continue; }
            boolean dirX = Files.isDirectory(x), dirY = Files.isDirectory(y);
            if (dirX && dirY) { walk(x, y, relative + "/", content, progress, out); continue; }
            boolean same = dirX == dirY && Files.size(x) == Files.size(y);
            if (same) {
                same = content
                    ? StorageAnalyzer.hash(x.toFile(), Long.MAX_VALUE, progress).equals(StorageAnalyzer.hash(y.toFile(), Long.MAX_VALUE, progress))
                    : Math.abs(Files.getLastModifiedTime(x).toMillis() - Files.getLastModifiedTime(y).toMillis()) <= 2000;
            }
            out.add(new Entry(relative, false, same ? State.SAME : State.DIFFERENT, size(x), size(y)));
        }
    }
}
