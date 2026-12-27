package com.linkvideo.parser;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;

final class CoverBitmap {
    private CoverBitmap() { }

    static int sample(int width, int height, int maxSide) throws IOException {
        if (width <= 0 || height <= 0 || maxSide <= 0) throw new IOException("封面格式不支持");
        int sample = 1;
        while (Math.max(width, height) / sample > maxSide) sample *= 2;
        return sample;
    }

    static Bitmap decode(byte[] bytes, int maxSide) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        options.inSampleSize = sample(options.outWidth, options.outHeight, maxSide);
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap == null) throw new IOException("封面格式不支持");
        return bitmap;
    }
}
