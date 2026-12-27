package com.linkvideo.parser;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One private file per track. Only its actual length can be used as a resume offset. */
final class ResumeFile {
    static final class Restart extends IOException {
        private static final long serialVersionUID = 1L;
        final MediaError.Code code;
        Restart(MediaError.Code code) {
            super(code.name());
            this.code = code;
        }
    }

    interface Progress { void update(long bytes, long total); }

    private static final int OVERLAP = 64 * 1024;
    private static final Pattern RANGE = Pattern.compile("bytes (\\d{1,18})-(\\d{1,18})/(\\d{1,18})", Pattern.CASE_INSENSITIVE);
    private static final String[] TRACKS = {"video", "audio", "image"};
    final File file;
    private final File meta, pending;
    private final Properties info = new Properties();
    private boolean useOverlap;

    ResumeFile(File directory, String track) {
        file = new File(directory, track + ".part");
        meta = new File(directory, track + ".meta");
        pending = new File(directory, track + ".tmp");
        if (meta.isFile()) {
            try (InputStream input = new FileInputStream(meta)) {
                info.load(input);
                // Old DASH checkpoints embedded both tracks in each profile.
                String saved = info.getProperty("profile", "");
                int video = saved.indexOf("|video|");
                int audio = saved.indexOf("|audio|");
                if (video > 0 && audio > video && !"image".equals(track)) {
                    info.setProperty("profile", "audio".equals(track)
                            ? saved.substring(0, video) + saved.substring(audio) : saved.substring(0, audio));
                }
            } catch (IOException | IllegalArgumentException bad) {
                info.clear();
            }
        }
    }

    private void save() throws IOException {
        try (FileOutputStream output = new FileOutputStream(pending)) {
            info.store(output, null);
            output.getFD().sync();
        }
        Files.move(pending.toPath(), meta.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
    }

    void clear() throws IOException {
        Files.deleteIfExists(file.toPath());
        Files.deleteIfExists(meta.toPath());
        Files.deleteIfExists(pending.toPath());
        info.clear();
    }

    static void clearAll(File directory) throws IOException {
        for (String track : TRACKS) new ResumeFile(directory, track).clear();
        Files.deleteIfExists(directory.toPath());
    }

    static long[] saved(File directory) {
        long bytes = 0, total = 0;
        for (String track : TRACKS) {
            ResumeFile part = new ResumeFile(directory, track);
            if (part.file.length() == 0) continue;
            bytes += part.file.length();
            if (part.total() < 0) total = -1;
            else if (total >= 0) total += part.total();
        }
        return new long[]{bytes, total};
    }

    static void restoreCheckpoint(DownloadQueue.Item item, File directory) {
        long[] saved = saved(directory);
        item.savedBytes = saved[0];
        item.expectedBytes = saved[1];
        if (item.state != DownloadQueue.State.RESTART) return;
        boolean legacyVideo = item.kind == DownloadQueue.Kind.VIDEO && item.errorCode == MediaError.Code.RESUME_CHANGED;
        if (!legacyVideo && item.errorCode != MediaError.Code.INCOMPLETE) return;
        for (String track : TRACKS) {
            ResumeFile part = new ResumeFile(directory, track);
            if (legacyVideo && !part.info.getProperty("profile", "").contains("|")) continue;
            if (part.file.length() > 0 && part.canCheckOverlap()) {
                item.state = DownloadQueue.State.PAUSED;
                item.setFailure(null);
                return;
            }
        }
    }

    private boolean canCheckOverlap() {
        return !info.getProperty("resource", "").isEmpty()
                && !info.getProperty("profile", "").isEmpty()
                && !"yes".equals(info.getProperty("done"))
                && total() >= file.length();
    }

    private long total() {
        try { return Long.parseLong(info.getProperty("size", "-1")); }
        catch (NumberFormatException bad) { return -1; }
    }

    String mime() { return info.getProperty("mime", ""); }

    boolean complete(String profile) throws Restart {
        if (file.length() == 0) return false;
        String saved = info.getProperty("profile", "");
        if (saved.isEmpty()) throw new Restart(MediaError.Code.RESUME_METADATA);
        if (!profile.equals(saved)) {
            // A refreshed AAC track may report a slightly different bitrate label.
            int label = saved.lastIndexOf('|');
            if (!saved.contains("|audio|") || label != profile.lastIndexOf('|')
                    || !profile.regionMatches(0, saved, 0, label)) throw new Restart(MediaError.Code.RESUME_TRACK);
            useOverlap = true;
        }
        if (total() >= 0 && file.length() > total()) throw new Restart(MediaError.Code.RESUME_METADATA);
        return "yes".equals(info.getProperty("done")) && file.length() == total();
    }

    private static String validator(HttpURLConnection connection) {
        String tag = connection.getHeaderField("ETag");
        if (tag != null) return tag.matches("\"[^\"\\r\\n]*\"") ? tag : "";
        long changed = connection.getLastModified();
        if (changed <= 0 || connection.getDate() - changed < 60_000) return "";
        String value = connection.getHeaderField("Last-Modified");
        return value == null ? "" : value;
    }

    void prepare(HttpURLConnection connection, String profile) throws Restart {
        if (file.length() == 0) return;
        complete(profile);
        String validator = info.getProperty("validator", "");
        if (validator.isEmpty() && !canCheckOverlap()) throw new Restart(MediaError.Code.RESUME_METADATA);
        if (validator.isEmpty() || canCheckOverlap()
                && !connection.getURL().toExternalForm().equals(info.getProperty("resource"))) useOverlap = true;
        long start = useOverlap ? Math.max(0, file.length() - OVERLAP) : file.length();
        connection.setRequestProperty("Range", "bytes=" + start + "-");
        if (!useOverlap) connection.setRequestProperty("If-Range", validator);
    }

    // Some nodes omit the validator on a resumed response. Retry once, without writing that response.
    boolean retryByBytes(HttpURLConnection connection, int status) {
        if (useOverlap || file.length() == 0 || !canCheckOverlap()) return false;
        // The last byte may have reached disk before the completion flag was saved.
        if (status == 416) {
            if (file.length() != total() || !("bytes */" + total()).equals(connection.getHeaderField("Content-Range"))
                    || connection.getHeaderField("ETag") != null || connection.getHeaderField("Last-Modified") != null) return false;
        } else if (status != 206 && status != 200) return false;
        String current = validator(connection);
        String previous = info.getProperty("validator", "");
        if (!current.isEmpty() && previous.startsWith("\"") == current.startsWith("\"")) return false;
        useOverlap = true;
        return true;
    }

    void read(HttpURLConnection connection, String profile, long limit, Progress progress) throws IOException {
        long offset = file.length();
        int code = connection.getResponseCode();
        String range = connection.getHeaderField("Content-Range");
        long length = connection.getContentLengthLong();
        if (code != 200 && code != 206 && code != 416) throw new MediaTransfer.HttpFailure(code);
        String encoding = connection.getContentEncoding();
        if (encoding != null && !"identity".equalsIgnoreCase(encoding)) throw new Restart(MediaError.Code.RESUME_RANGE);
        String tag = validator(connection);
        String resource = connection.getURL().toExternalForm();
        long size;
        int overlap = 0;
        if (offset > 0) {
            complete(profile);
            if (code == 200) throw new Restart(MediaError.Code.RESUME_UNSUPPORTED);
            String old = info.getProperty("resource", "");
            boolean same = old.equals(resource) || tag.startsWith("\"")
                    && old.split("\\?", 2)[0].equals(resource.split("\\?", 2)[0]);
            String previous = info.getProperty("validator", "");
            if (useOverlap) {
                if (code != 206 || !canCheckOverlap()) throw new Restart(MediaError.Code.RESUME_RANGE);
                String weak = info.getProperty("weakTag", "");
                String raw = connection.getHeaderField("ETag");
                if (!weak.isEmpty() && raw != null && !weak.equals(raw)
                        || previous.startsWith("\"") && tag.startsWith("\"") && !previous.equals(tag)) {
                    throw new Restart(MediaError.Code.RESUME_VALIDATOR);
                }
                overlap = (int) Math.min(offset, OVERLAP);
            } else if (!same || tag.isEmpty() || !tag.equals(previous)) {
                throw new Restart(MediaError.Code.RESUME_VALIDATOR);
            }
            if (code == 416) {
                if (offset != total() || !("bytes */" + offset).equals(range)) throw new Restart(MediaError.Code.RESUME_RANGE);
                markComplete(offset);
                return;
            }
            Matcher match = RANGE.matcher(range == null ? "" : range.trim());
            if (!match.matches()) throw new Restart(MediaError.Code.RESUME_RANGE);
            size = Long.parseLong(match.group(3));
            long start = offset - overlap;
            if (Long.parseLong(match.group(1)) != start || Long.parseLong(match.group(2)) != size - 1
                    || size < offset || total() >= 0 && total() != size || length >= 0 && length != size - start) {
                throw new Restart(MediaError.Code.RESUME_RANGE);
            }
        } else {
            size = MediaTransfer.length(code, length, range);
            if (!file.getParentFile().isDirectory()) Files.createDirectories(file.getParentFile().toPath());
            info.clear();
            info.setProperty("profile", profile);
            info.setProperty("size", Long.toString(size));
            info.setProperty("validator", tag);
            String rawTag = connection.getHeaderField("ETag");
            if (rawTag != null && rawTag.startsWith("W/")) info.setProperty("weakTag", rawTag);
            info.setProperty("resource", resource);
            String mime = connection.getContentType();
            if (mime != null) info.setProperty("mime", mime);
            save();
        }
        if (size > limit) throw new MediaError(MediaError.Code.TOO_LARGE, "图片文件超过 20 MB");
        progress.update(offset, size);
        long written = offset, lastSync = offset, last = System.nanoTime();
        byte[] buffer = new byte[65536];
        try (InputStream in = connection.getInputStream()) {
            if (overlap > 0) verifyOverlap(in, offset, overlap, buffer);
            if (file.length() != offset) throw new Restart(MediaError.Code.RESUME_METADATA);
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                int count;
                while ((count = in.read(buffer)) != -1) {
                    HttpFetcher.checkInterrupted();
                    if (count > limit - written) throw new MediaError(MediaError.Code.TOO_LARGE, "图片文件超过 20 MB");
                    if (size >= 0 && count > size - written) throw new Restart(MediaError.Code.RESUME_RANGE);
                    out.write(buffer, 0, count);
                    written += count;
                    if (written - lastSync >= 4L * 1024 * 1024) {
                        out.getFD().sync();
                        lastSync = written;
                    }
                    if (System.nanoTime() - last >= 250_000_000L) {
                        progress.update(written, size);
                        last = System.nanoTime();
                    }
                }
                out.getFD().sync();
            }
        }
        if (written == 0 || size >= 0 && written != size) throw new EOFException("媒体数据不完整");
        markComplete(written);
        progress.update(written, written);
    }

    private void verifyOverlap(InputStream in, long offset, int count, byte[] remote) throws IOException {
        byte[] local = new byte[count];
        try (RandomAccessFile saved = new RandomAccessFile(file, "r")) {
            saved.seek(offset - count);
            saved.readFully(local);
        }
        int read = 0;
        while (read < count) {
            HttpFetcher.checkInterrupted();
            int n = in.read(remote, read, count - read);
            if (n < 0) throw new EOFException();
            read += n;
        }
        for (int i = 0; i < count; i++) {
            if (local[i] != remote[i]) throw new Restart(MediaError.Code.RESUME_OVERLAP);
        }
    }

    private void markComplete(long size) throws IOException {
        info.setProperty("size", Long.toString(size));
        info.setProperty("done", "yes");
        save();
    }
}
