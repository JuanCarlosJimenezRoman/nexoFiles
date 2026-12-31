package com.nexofiles.app.core;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** On-demand storage report. Reads only: it never changes or deletes anything. */
public final class StorageAnalyzer {
    private StorageAnalyzer() {}
    public static final int MAX_ITEMS = 300_000;
    private static final int TOP = 200;
    private static final long DAY = 86_400_000L;
    private static final Set<String> LEFTOVERS = Set.of("tmp", "temp", "log", "bak", "old", "part", "crdownload", "apk", "dmp");

    public record Item(String path, long size, long modified) {}
    public record Folder(String path, long size, int files) {}
    public static final class Report {
        public final List<Item> largest = new ArrayList<>();
        public final List<Item> recent = new ArrayList<>();
        /** Topmost folders without any file inside, at any depth. */
        public final List<Item> emptyFolders = new ArrayList<>();
        /** Temporary files, logs and installers worth a look. Candidates only. */
        public final List<Item> leftovers = new ArrayList<>();
        /** Groups of identical content, the ones that waste most first. */
        public final List<List<Item>> duplicates = new ArrayList<>();
        /** Direct children of the analyzed folder, by total size. */
        public final List<Folder> folders = new ArrayList<>();
        /** Items of our own trash found on disk, so a lost index can be rebuilt. */
        public final List<String> trashed = new ArrayList<>();
        public long bytes;
        public int files;
        public int unreadable;
        public boolean truncated;
    }

    private static final class Walk {
        final Path root; final FileEngine.Progress progress; final long now;
        final Report report = new Report();
        final Comparator<Item> bySize = Comparator.comparingLong(Item::size), byDate = Comparator.comparingLong(Item::modified);
        final PriorityQueue<Item> largest = new PriorityQueue<>(bySize), recent = new PriorityQueue<>(byDate);
        final Map<Long, List<Item>> sizes = new HashMap<>();
        int seen;
        Walk(Path root, FileEngine.Progress progress, long now) { this.root = root; this.progress = progress; this.now = now; }

        /** Result of one folder: total size, files, and whether it is certainly free of files. */
        private record Sum(long bytes, int files, boolean empty) {}

        Sum folder(Path dir, int depth) {
            progress.check();
            long bytes = 0; int files = 0; boolean empty = true;
            List<Item> emptyChildren = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                for (Path child : stream) {
                    progress.check();
                    if (++seen > MAX_ITEMS) { report.truncated = true; empty = false; break; }
                    String name = child.getFileName().toString();
                    if (name.startsWith(FileEngine.TRASH_PREFIX)) {
                        if (FileEngine.trashOrigin(child.toFile()) != null) report.trashed.add(child.toString());
                        empty = false; continue;
                    }
                    BasicFileAttributes info;
                    try { info = Files.readAttributes(child, BasicFileAttributes.class, NOFOLLOW_LINKS); }
                    catch (IOException unreadable) { report.unreadable++; empty = false; continue; }
                    long modified = info.lastModifiedTime().toMillis();
                    if (name.startsWith(FileEngine.STAGE_PREFIX)) {
                        // May belong to a running operation; only stale ones are offered.
                        empty = false;
                        if (now - modified > DAY) report.leftovers.add(new Item(child.toString(), safeSize(child), modified));
                        continue;
                    }
                    if (info.isDirectory()) {
                        // Other apps' private areas are not ours to report.
                        if (depth == 1 && dir.getFileName().toString().equals("Android") && (name.equals("data") || name.equals("obb"))) { empty = false; continue; }
                        Sum sum = folder(child, depth + 1);
                        bytes += sum.bytes; files += sum.files;
                        if (sum.empty) emptyChildren.add(new Item(child.toString(), 0, modified)); else empty = false;
                        if (depth == 0) report.folders.add(new Folder(child.toString(), sum.bytes, sum.files));
                        if (report.truncated) { empty = false; break; }
                    } else {
                        empty = false;
                        if (!info.isRegularFile()) continue;
                        files++; bytes += info.size();
                        file(new Item(child.toString(), info.size(), modified), name);
                    }
                }
            } catch (IOException | DirectoryIteratorException | SecurityException unreadable) { report.unreadable++; empty = false; }
            // Folders at the top of a volume (DCIM, Music…) are recreated by Android; leave them out.
            // An empty one is not reported itself, so list what it holds.
            if (depth == 1 || (depth > 1 && !empty)) report.emptyFolders.addAll(emptyChildren);
            return new Sum(bytes, files, empty);
        }
        private long safeSize(Path path) {
            try { return FileEngine.size(path.toFile(), progress); } catch (IOException unreadable) { return 0; }
        }
        private void file(Item item, String name) {
            progress.advance(0, name);
            keep(largest, item);
            if (now - item.modified <= 30 * DAY) keep(recent, item);
            if (item.size > 0) sizes.computeIfAbsent(item.size, key -> new ArrayList<>(1)).add(item);
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && LEFTOVERS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))) report.leftovers.add(item);
        }
        private static void keep(PriorityQueue<Item> queue, Item item) {
            queue.add(item);
            if (queue.size() > TOP) queue.poll();
        }
    }

    /** Walk the folder once and, if asked, compare contents of equal-sized files with SHA-256. */
    public static Report analyze(File folder, boolean duplicates, long now, FileEngine.Progress progress) throws IOException {
        Path root = folder.toPath().toRealPath();
        if (!Files.isDirectory(root) || !Files.isReadable(root)) throw new IOException("No se puede leer esta carpeta");
        Walk walk = new Walk(root, progress, now);
        Walk.Sum sum = walk.folder(root, 0);
        Report report = walk.report;
        report.bytes = sum.bytes(); report.files = sum.files();
        report.largest.addAll(walk.largest); report.largest.sort(walk.bySize.reversed());
        report.recent.addAll(walk.recent); report.recent.sort(walk.byDate.reversed());
        report.leftovers.sort(walk.bySize.reversed());
        report.emptyFolders.sort(Comparator.comparing(Item::path));
        report.folders.sort(Comparator.comparingLong(Folder::size).reversed());
        if (duplicates) findDuplicates(walk.sizes, report, progress);
        return report;
    }

    private static void findDuplicates(Map<Long, List<Item>> sizes, Report report, FileEngine.Progress progress) {
        for (List<Item> sameSize : sizes.values()) {
            if (sameSize.size() < 2) continue;
            // A short prefix discards most files without reading them whole.
            for (List<Item> samePrefix : group(sameSize, 64 * 1024, report, progress)) {
                List<List<Item>> equal = samePrefix.get(0).size <= 64 * 1024 ? List.of(samePrefix) : group(samePrefix, Long.MAX_VALUE, report, progress);
                for (List<Item> copies : equal) {
                    copies.sort(Comparator.comparingLong(Item::modified).thenComparing(Item::path));
                    report.duplicates.add(copies);
                }
            }
        }
        report.duplicates.sort(Comparator.comparingLong((List<Item> g) -> g.get(0).size * (g.size() - 1)).reversed());
    }
    private static List<List<Item>> group(List<Item> items, long limit, Report report, FileEngine.Progress progress) {
        Map<String, List<Item>> byHash = new LinkedHashMap<>();
        for (Item item : items) {
            try { byHash.computeIfAbsent(hash(new File(item.path), limit, progress), key -> new ArrayList<>()).add(item); }
            catch (IOException unreadable) { report.unreadable++; }
        }
        List<List<Item>> result = new ArrayList<>();
        for (List<Item> group : byHash.values()) if (group.size() > 1) result.add(group);
        return result;
    }
    static String hash(File file, long limit, FileEngine.Progress progress) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IOException(impossible); }
        byte[] buffer = new byte[64 * 1024];
        long left = limit;
        try (InputStream in = Files.newInputStream(file.toPath())) {
            while (left > 0) {
                progress.check();
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (n < 0) break;
                digest.update(buffer, 0, n); left -= n;
                progress.advance(n, file.getName());
            }
        }
        StringBuilder text = new StringBuilder();
        for (byte b : digest.digest()) text.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return text.toString();
    }
}
