package com.ziyad.stickman2dstudio;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaScannerConnection;
import java.nio.ByteBuffer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {
    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private static final int FILE_CHOOSER_REQUEST_CODE = 1001;
    private static final int PERMISSION_REQUEST_CODE = 1002;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        requestNeededPermissions();

        webView = new WebView(this);
        webView.setBackgroundColor(0xFF060913);
        webView.setVerticalScrollBarEnabled(true);
        webView.setHorizontalScrollBarEnabled(false);
        setContentView(webView);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setAllowFileAccessFromFileURLs(true);
        ws.setAllowUniversalAccessFromFileURLs(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        webView.clearCache(true);

        webView.addJavascriptInterface(new AndroidStudioBridge(), "AndroidStudioBridge");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && (url.startsWith("mailto:") || url.startsWith("whatsapp:") || url.contains("wa.me/") || url.contains("api.whatsapp.com"))) {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                        startActivity(intent);
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this, "تعذر فتح تطبيق المراسلة", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
                return false;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> request.grant(request.getResources()));
            }

            @Override
            public boolean onShowFileChooser(WebView vw, ValueCallback<Uri[]> filePathCb, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = filePathCb;
                try {
                    Intent pickIntent = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                    pickIntent.setType("image/*");
                    Intent contentIntent = new Intent(Intent.ACTION_GET_CONTENT);
                    contentIntent.addCategory(Intent.CATEGORY_OPENABLE);
                    contentIntent.setType("*/*");
                    Intent chooser = Intent.createChooser(contentIntent, "اختر من الاستوديو أو الملفات");
                    chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{pickIntent});
                    startActivityForResult(chooser, FILE_CHOOSER_REQUEST_CODE);
                } catch (Exception e) {
                    try {
                        Intent fallback = params.createIntent();
                        startActivityForResult(fallback, FILE_CHOOSER_REQUEST_CODE);
                    } catch (Exception ex) {
                        filePathCallback = null;
                        return false;
                    }
                }
                return true;
            }
        });

        webView.loadUrl("file:///android_asset/stickman_2d_studio.html?v=" + System.currentTimeMillis());
    }

    private void requestNeededPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            String[] perms = new String[]{
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_EXTERNAL_STORAGE
            };
            requestPermissions(perms, PERMISSION_REQUEST_CODE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQUEST_CODE) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                String dataString = data.getDataString();
                if (dataString != null) {
                    results = new Uri[]{Uri.parse(dataString)};
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript(
                "(function(){ if(document.body.classList.contains('cinema-mode-active')){ window.setCinemaFullscreenMode(false); return 'EXITED'; } return 'NONE'; })()",
                val -> {
                    if (val != null && val.contains("EXITED")) return;
                    if (webView.canGoBack()) webView.goBack();
                    else MainActivity.super.onBackPressed();
                }
            );
        } else {
            super.onBackPressed();
        }
    }

    public class AndroidStudioBridge {
        private File pendingTempFile;
        private BufferedOutputStream pendingOutStream;
        private String pendingFileName;
        private String pendingMimeType;

        @JavascriptInterface
        public synchronized boolean startVideoSave(String fileName, String mimeType) {
            try {
                closePendingStreamQuietly();
                pendingFileName = (fileName != null && !fileName.isEmpty()) ? fileName : ("Stickman_Studio_" + System.currentTimeMillis() + ".mp4");
                pendingMimeType = (mimeType != null && !mimeType.isEmpty()) ? mimeType : (pendingFileName.endsWith(".mp4") ? "video/mp4" : "video/webm");
                pendingTempFile = new File(getCacheDir(), "export_tmp_" + System.currentTimeMillis() + "_" + pendingFileName);
                pendingOutStream = new BufferedOutputStream(new FileOutputStream(pendingTempFile), 262144);
                return true;
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "⚠️ تعذر بدء ملف الفيديو: " + e.getMessage(), Toast.LENGTH_LONG).show());
                return false;
            }
        }

        @JavascriptInterface
        public synchronized boolean appendVideoChunk(String base64Chunk) {
            try {
                if (pendingOutStream == null || base64Chunk == null || base64Chunk.isEmpty()) return false;
                byte[] chunkBytes = Base64.decode(base64Chunk, Base64.DEFAULT);
                pendingOutStream.write(chunkBytes);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        private File tryRemuxToStandardMp4(File srcFile) {
            if (srcFile == null || !srcFile.exists() || srcFile.length() < 128) return null;
            // إذا كان الملف بصيغة WebM (يبدأ بـ 0x1A 0x45 0xDF 0xA3)، فقد تم حقن مدته الكاملة (0x4489) مسبقاً في JavaScript،
            // ولا نعيد تغليفه عبر MediaMuxer MP4 حتى لا يتوقف عند 99% أو يفقد مسار صوت المؤثرات (Opus)!
            try (FileInputStream magicFis = new FileInputStream(srcFile)) {
                byte[] magic = new byte[4];
                if (magicFis.read(magic) == 4) {
                    if ((magic[0] & 0xFF) == 0x1A && (magic[1] & 0xFF) == 0x45 && (magic[2] & 0xFF) == 0xDF && (magic[3] & 0xFF) == 0xA3) {
                        return null;
                    }
                }
            } catch (Exception ignored) {}

            File remuxFile = new File(getCacheDir(), "remux_" + System.currentTimeMillis() + ".mp4");
            MediaExtractor extractor = new MediaExtractor();
            MediaMuxer muxer = null;
            try {
                extractor.setDataSource(srcFile.getAbsolutePath());
                int trackCount = extractor.getTrackCount();
                if (trackCount <= 0) {
                    extractor.release();
                    return null;
                }
                int videoTrackIdx = -1;
                int audioTrackIdx = -1;
                int muxVideoTrack = -1;
                int muxAudioTrack = -1;

                muxer = new MediaMuxer(remuxFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                for (int i = 0; i < trackCount; i++) {
                    MediaFormat fmt = extractor.getTrackFormat(i);
                    String mime = fmt.getString(MediaFormat.KEY_MIME);
                    if (mime == null) continue;
                    if (mime.startsWith("video/") && videoTrackIdx == -1) {
                        if (!mime.equals("video/avc") && !mime.equals("video/hevc") && !mime.equals("video/mp4v-es")) {
                            muxer.release();
                            extractor.release();
                            remuxFile.delete();
                            return null;
                        }
                        videoTrackIdx = i;
                        muxVideoTrack = muxer.addTrack(fmt);
                    } else if (mime.startsWith("audio/") && audioTrackIdx == -1) {
                        if (!mime.equals("audio/mp4a-latm")) {
                            // إذا كان الصوت Opus أو غير مدعوم في MP4 Muxer نحفظ الملف الأصلي كما هو بكامل صوته ومدته!
                            muxer.release();
                            extractor.release();
                            remuxFile.delete();
                            return null;
                        }
                        audioTrackIdx = i;
                        muxAudioTrack = muxer.addTrack(fmt);
                    }
                }
                if (videoTrackIdx == -1) {
                    muxer.release();
                    extractor.release();
                    remuxFile.delete();
                    return null;
                }

                // تمريرة واحدة أمامية متزامنة بدون أي seekTo(0) مع فحص صارم لـ extractor.advance() ومؤقت أمان لمنع أي حلقة لا نهائية عند 99%!
                extractor.selectTrack(videoTrackIdx);
                if (audioTrackIdx != -1) {
                    extractor.selectTrack(audioTrackIdx);
                }
                muxer.start();
                ByteBuffer buffer = ByteBuffer.allocate(2 * 1024 * 1024);
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

                long lastVideoPtsUs = -1;
                long lastAudioPtsUs = -1;
                long lastRawVideoPts = -2;
                long lastRawAudioPts = -2;
                int stalledCount = 0;
                int sampleCount = 0;
                final int maxSamples = 60000;
                final long deadlineMs = System.currentTimeMillis() + 2200L;

                while (sampleCount < maxSamples) {
                    if ((sampleCount & 63) == 0 && System.currentTimeMillis() > deadlineMs) {
                        throw new RuntimeException("Remux time budget exceeded");
                    }
                    int sTrack = extractor.getSampleTrackIndex();
                    if (sTrack < 0) break;
                    info.offset = 0;
                    info.size = extractor.readSampleData(buffer, 0);
                    if (info.size <= 0) break;
                    long rawPts = extractor.getSampleTime();
                    int dTrack = (sTrack == videoTrackIdx) ? muxVideoTrack : ((sTrack == audioTrackIdx) ? muxAudioTrack : -1);
                    if (dTrack != -1) {
                        long pts = (rawPts >= 0) ? rawPts : 0;
                        if (sTrack == videoTrackIdx) {
                            if (rawPts == lastRawVideoPts) {
                                stalledCount++;
                                if (stalledCount > 3) break;
                            } else {
                                stalledCount = 0;
                            }
                            lastRawVideoPts = rawPts;
                            if (pts <= lastVideoPtsUs) pts = lastVideoPtsUs + 1000;
                            lastVideoPtsUs = pts;
                        } else {
                            if (rawPts == lastRawAudioPts) {
                                stalledCount++;
                                if (stalledCount > 3) break;
                            } else {
                                stalledCount = 0;
                            }
                            lastRawAudioPts = rawPts;
                            if (pts <= lastAudioPtsUs) pts = lastAudioPtsUs + 1000;
                            lastAudioPtsUs = pts;
                        }
                        info.presentationTimeUs = pts;
                        info.flags = extractor.getSampleFlags();
                        muxer.writeSampleData(dTrack, buffer, info);
                    }
                    sampleCount++;
                    if (!extractor.advance()) break;
                }
                muxer.stop();
                muxer.release();
                muxer = null;
                extractor.release();
                if (sampleCount > 5 && remuxFile.exists() && remuxFile.length() > 4096) {
                    return remuxFile;
                }
            } catch (Exception e) {
                try { if (muxer != null) muxer.release(); } catch (Exception ignored) {}
                try { extractor.release(); } catch (Exception ignored) {}
                try { remuxFile.delete(); } catch (Exception ignored) {}
            }
            return null;
        }

        @JavascriptInterface
        public synchronized void finishVideoSave() {
            finishVideoSaveWithDuration(0L);
        }

        @JavascriptInterface
        public synchronized void finishVideoSaveWithDuration(long durationMs) {
            try {
                if (pendingOutStream != null) {
                    pendingOutStream.flush();
                    pendingOutStream.close();
                    pendingOutStream = null;
                }
                if (pendingTempFile == null || !pendingTempFile.exists() || pendingTempFile.length() == 0) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "⚠️ ملف الفيديو فارغ!", Toast.LENGTH_LONG).show());
                    return;
                }

                // إذا كان الكودك H.264 نعيد تغليفه (Remux) عبر MediaMuxer الأصلي للأندرويد لبناء جدول الفهرس الكامل (moov/stbl)؛
                // أما إذا كان WebM فقد تم حقن مدة الفيديو الكاملة (0x4489 Duration) في ترويسته مسبقاً!
                File remuxedMp4 = tryRemuxToStandardMp4(pendingTempFile);
                File sourceToSave = (remuxedMp4 != null && remuxedMp4.exists()) ? remuxedMp4 : pendingTempFile;
                final long totalBytes = sourceToSave.length();
                final String finalName = (remuxedMp4 != null)
                        ? pendingFileName.replace(".webm", ".mp4")
                        : pendingFileName;
                final String finalMime = (remuxedMp4 != null) ? "video/mp4" : pendingMimeType;
                final long safeDurationMs = (durationMs > 500) ? durationMs : 10000L;

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Video.Media.DISPLAY_NAME, finalName);
                    values.put(MediaStore.Video.Media.MIME_TYPE, finalMime);
                    values.put(MediaStore.Video.Media.DURATION, safeDurationMs);
                    values.put(MediaStore.Video.Media.DATE_TAKEN, System.currentTimeMillis());
                    values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/StickmanStudio");
                    values.put(MediaStore.Video.Media.IS_PENDING, 1);

                    Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                    if (uri != null) {
                        try (OutputStream os = getContentResolver().openOutputStream(uri);
                             FileInputStream fis = new FileInputStream(sourceToSave)) {
                            if (os != null) {
                                byte[] buf = new byte[65536];
                                int r;
                                while ((r = fis.read(buf)) != -1) {
                                    os.write(buf, 0, r);
                                }
                                os.flush();
                            }
                        }
                        ContentValues doneValues = new ContentValues();
                        doneValues.put(MediaStore.Video.Media.DURATION, safeDurationMs);
                        doneValues.put(MediaStore.Video.Media.IS_PENDING, 0);
                        getContentResolver().update(uri, doneValues, null, null);
                    }
                } else {
                    File moviesDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "StickmanStudio");
                    if (!moviesDir.exists()) moviesDir.mkdirs();
                    File outFile = new File(moviesDir, finalName);
                    try (FileOutputStream fos = new FileOutputStream(outFile);
                         FileInputStream fis = new FileInputStream(sourceToSave)) {
                        byte[] buf = new byte[65536];
                        int r;
                        while ((r = fis.read(buf)) != -1) {
                            fos.write(buf, 0, r);
                        }
                        fos.flush();
                    }
                    MediaScannerConnection.scanFile(MainActivity.this, new String[]{outFile.getAbsolutePath()}, new String[]{finalMime}, null);
                }
                if (remuxedMp4 != null) {
                    try { remuxedMp4.delete(); } catch (Exception ignored) {}
                }

                try { pendingTempFile.delete(); } catch (Exception ignored) {}
                final String mbStr = String.format(java.util.Locale.US, "%.1f MB", totalBytes / (1024.0 * 1024.0));
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "✅ تم حفظ الفيديو فائق الدقة (" + mbStr + ") في الاستوديو (Movies/StickmanStudio)!", Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "⚠️ خطأ أثناء حفظ الفيديو: " + e.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                closePendingStreamQuietly();
            }
        }

        private void closePendingStreamQuietly() {
            try {
                if (pendingOutStream != null) {
                    pendingOutStream.close();
                }
            } catch (Exception ignored) {}
            pendingOutStream = null;
        }

        @JavascriptInterface
        public void openExternalUrl(String url) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "⚠️ تعذر فتح الرابط الخارجي: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }

        @JavascriptInterface
        public void saveVideoToGallery(String base64Data, String fileName) {
            if (startVideoSave(fileName, fileName.endsWith(".mp4") ? "video/mp4" : "video/webm")) {
                appendVideoChunk(base64Data);
                finishVideoSave();
            }
        }
    }
}
