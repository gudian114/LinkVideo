package com.linkvideo.parser;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ImageDownloader {
    private ImageDownloader() { }

    static VideoDownloader.DownloadedFile download(Context context, ImageResource image,
            VideoDownloader.Progress progress, DownloadQueue.Item item, File directory) throws Exception {
        return download(context, image.urls, image.headers, progress, item, directory,
                PublicDownloadStore.FOLDER_IMAGE_POST + (item.albumFolder == null ? "" : "/" + item.albumFolder));
    }

    static VideoDownloader.DownloadedFile download(Context context, List<String> urls,
            Map<String, String> headers, VideoDownloader.Progress progress, DownloadQueue.Item item,
            File directory, String folder) throws Exception {
        Map<String, String> request = new LinkedHashMap<>(headers);
        request.put("Accept", "image/*");
        if (!request.containsKey("User-Agent")) request.put("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36");
        ResumeFile part = new ResumeFile(directory, "image");
        String profile = WorkIdentity.key(item.source) + "|" + item.kindLabel();
        for (int i = 0; i < urls.size(); i++) {
            try {
                VideoDownloader.fetch(part, urls.get(i), request, profile, 20L * 1024 * 1024, progress, false);
                HttpFetcher.checkInterrupted();
                byte[] bytes = Files.readAllBytes(part.file.toPath());
                ImageFormat format;
                try {
                    format = ImageFormat.detect(part.mime(), urls.get(i), bytes);
                } catch (IOException invalid) {
                    part.clear();
                    throw invalid;
                }
                return save(context, item, folder, bytes, format);
            } catch (IOException error) {
                if (part.file.length() != 0 || i + 1 == urls.size()) throw error;
                HttpFetcher.checkInterrupted();
            }
        }
        throw new MediaError(MediaError.Code.BAD_LINK, "没有可用的图片地址");
    }

    private static VideoDownloader.DownloadedFile save(Context context, DownloadQueue.Item item,
            String folder, byte[] bytes, ImageFormat format) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        PublicDownloadStore.CreatedFile created = PublicDownloadStore.create(context,
                folder, format.extension, format.mimeType, true, item.imageName());
        if (created == null) throw new MediaError(MediaError.Code.STORAGE, "无法在系统下载目录中创建图片文件");
        Uri output = created.uri;
        try {
            try (OutputStream target = resolver.openOutputStream(output, "w")) {
                if (target == null) throw new MediaError(MediaError.Code.STORAGE, "无法写入图片文件");
                target.write(bytes);
            }
            item.beginPublish();
            PublicDownloadStore.finish(resolver, output);
            String displayName = PublicDownloadStore.queryDisplayName(
                    resolver, output, created.requestedName);
            return new VideoDownloader.DownloadedFile(output, displayName, created.folder);
        } catch (Exception error) {
            resolver.delete(output, null, null);
            throw error;
        }
    }

}
