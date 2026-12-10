package com.opensrc.cet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;

/**
 * 현장 피드백 사진 한 장 (계약서 r4 §09). 고른 사진을 긴 변 1600px 이하 JPEG 로 줄여 앱 캐시에 둔다.
 * 캐시 폴더(feedback-photos)는 게시 전 임시 사진만 담고, 제출·취소 후 지운다.
 */
final class FeedbackPhotos {
  static final int MAX_SIDE = 1600;
  /** Storage 버킷 한도 5 MB 보다 여유 있게 */
  static final int MAX_BYTES = 4_500_000;

  private FeedbackPhotos() {}

  static File dir(Context c) {
    File d = new File(c.getCacheDir(), "feedback-photos");
    if (!d.isDirectory() && !d.mkdirs()) throw new IllegalStateException("cache dir");
    return d;
  }

  /** 카메라 앱이 결과를 써 넣을 임시 파일 */
  static File captureFile(Context c) { return new File(dir(c), "capture.jpg"); }

  /** 게시 전까지 보관하는 사진 (업로드 대상) */
  static File draftFile(Context c) { return new File(dir(c), "draft.jpg"); }

  /** 임시 사진을 모두 지운다 (제출 완료·작성 취소) */
  static void clear(Context c) {
    File[] files = dir(c).listFiles();
    if (files != null) for (File f : files) //noinspection ResultOfMethodCallIgnored
      f.delete();
  }

  /** 카메라·앨범 사진을 회전 보정·축소한 JPEG 로 draft 파일에 저장한다 */
  static File prepare(Context c, Uri source) throws IOException {
    byte[] raw;
    try (InputStream in = c.getContentResolver().openInputStream(source)) {
      if (in == null) throw new IOException("사진을 열 수 없어요");
      raw = readAll(in);
    }
    byte[] jpeg = toJpeg(raw);
    File out = draftFile(c);
    try (FileOutputStream f = new FileOutputStream(out)) {
      f.write(jpeg);
    }
    return out;
  }

  static byte[] toJpeg(byte[] raw) throws IOException {
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("이미지가 아니에요");
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inSampleSize = sample(bounds.outWidth, bounds.outHeight, MAX_SIDE);
    Bitmap bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
    if (bitmap == null) throw new IOException("이미지를 읽지 못했어요");
    int longest = Math.max(bitmap.getWidth(), bitmap.getHeight());
    Matrix m = new Matrix();
    if (longest > MAX_SIDE) {
      float s = MAX_SIDE / (float) longest;
      m.postScale(s, s);
    }
    int rotation = rotation(raw);
    if (rotation != 0) m.postRotate(rotation);
    if (!m.isIdentity()) {
      Bitmap turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), m, true);
      if (turned != bitmap) bitmap.recycle();
      bitmap = turned;
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (int quality = 85; ; quality -= 15) {
      out.reset();
      bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out);
      if (out.size() <= MAX_BYTES || quality <= 40) break;
    }
    bitmap.recycle();
    if (out.size() > MAX_BYTES) throw new IOException("사진이 너무 커요");
    return out.toByteArray();
  }

  /** 미리보기·열람용으로 긴 변 maxSide 근처까지 줄여 읽는다 */
  static Bitmap decode(byte[] jpeg, int maxSide) {
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, bounds);
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inSampleSize = sample(bounds.outWidth, bounds.outHeight, maxSide);
    return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, opts);
  }

  static byte[] read(File f) throws IOException { return Files.readAllBytes(f.toPath()); }

  /** 게시판의 공개 사진 URL 을 내려받는다 (네트워크 스레드에서 호출) */
  static byte[] download(String url) throws IOException {
    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
    conn.setConnectTimeout(10_000);
    conn.setReadTimeout(20_000);
    try {
      int status = conn.getResponseCode();
      if (status != 200) throw new IOException("사진을 불러오지 못했어요 (" + status + ")");
      try (InputStream in = conn.getInputStream()) {
        return readAll(in);
      }
    } finally {
      conn.disconnect();
    }
  }

  private static int sample(int w, int h, int maxSide) {
    int s = 1;
    while (Math.max(w, h) / (s * 2) >= maxSide) s *= 2;
    return s;
  }

  private static int rotation(byte[] jpeg) {
    try {
      ExifInterface exif = new ExifInterface(new ByteArrayInputStream(jpeg));
      switch (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        case ExifInterface.ORIENTATION_ROTATE_90: return 90;
        case ExifInterface.ORIENTATION_ROTATE_180: return 180;
        case ExifInterface.ORIENTATION_ROTATE_270: return 270;
        default: return 0;
      }
    } catch (IOException e) {
      return 0;
    }
  }

  private static byte[] readAll(InputStream in) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[16 * 1024];
    for (int n; (n = in.read(buf)) > 0; ) {
      out.write(buf, 0, n);
      if (out.size() > 40_000_000) throw new IOException("사진이 너무 커요");
    }
    return out.toByteArray();
  }
}
