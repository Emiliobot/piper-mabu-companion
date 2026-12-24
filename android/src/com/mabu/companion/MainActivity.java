/*
 * Piper (Mabu 2 companion) - Android wrapper.
 *
 * A full-screen WebView that serves the face page from http://127.0.0.1:47321 and adds what the tablet's old
 * WebView can't do itself: mic recording with voice-activity endpointing, the Vosk wake word, Groq/Google
 * speech-to-text, Google text-to-speech playback, a "Bridge" JavaScript interface, settings import,
 * calendar/HTTP helpers and self-update from the PC update server.
 *
 * NOTE: the original source was lost with its build workspace; this file was recovered from the v1.49 build
 * by decompiling it, and the few methods the decompiler mangled (wakeListen, voskListen, downloadModel,
 * netInfo, the HTTP helper threads) were rewritten by hand. Variable names are mostly the decompiler's.
 */
package com.mabu.companion;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PointF;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.FaceDetector;
import android.media.ToneGenerator;
import android.media.audiofx.NoiseSuppressor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

public class MainActivity extends Activity {
    private static final String MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip";
    private static final String[] PHANTOMS = {"thank you", "thank you so much", "thanks", "thank you very much", "thanks for watching", "thank you for watching", "you", "bye", "bye bye", "okay", "ok", "so", "uh", "um", "hmm", "please subscribe", "subtitles by the amara org community"};
    private Camera cam;
    private FaceDetector faceDet;
    private int faceDetH;
    private int faceDetW;
    private Handler faceH;
    private int[] facePx;
    private long faceT0;
    private SurfaceTexture faceTex;
    private HandlerThread faceThread;
    private byte[] htmlBytes;
    private Handler main;
    private byte[] motPrev;
    private SpeechRecognizer rec;
    private LocalServer server;
    private TextToSpeech tts;
    private WebView web;
    private boolean ttsReady = false;
    private boolean recAvailable = false;
    private int port = 0;
    private int idc = 0;
    private File lastImport = null;
    private volatile float ttsGain = 1.0f;
    private volatile boolean faceRun = false;
    private volatile String faceStatus = "off";
    private int faceRot = 0;
    private int faceMiss = 0;
    private int faceFrames = 0;
    private int faceHits = 0;
    private boolean faceLocked = false;
    private long faceLastNo = 0;
    private long faceLastT = 0;
    private float faceFps = 0.0f;
    private int faceRoiS = 0;
    private int faceRoiX = 0;
    private int faceRoiY = 0;
    private volatile String trackMode = "both";
    private volatile String calStatus = "";
    private volatile int camRotFixed = -1;
    private volatile float lastX = -1.0f;
    private volatile float lastY = -1.0f;
    private float motX = -1.0f;
    private float motY = -1.0f;
    private int motHits = 0;
    private final HashMap<Integer, FaceDetector> faceDets = new HashMap<>();
    private volatile Model voskModel = null;
    private volatile String voskStatus = "not loaded";
    // audio said right after the wake word ("hey piper, what's the news"), handed to the next cloud recording
    private volatile short[] preRoll = null;
    private volatile long preRollAt = 0;
    private volatile double wakeMaxLen = 1.6d;              // longest a wake call can take, in seconds
    private long wakeMissLog = 0;                           // rate-limits the "heard the name but skipped it" log
    // the wake listener's open mic, handed straight to the cloud recorder so nothing said during the switch is lost
    private final Object handLock = new Object();
    private AudioRecord handAr = null;
    private short[] handBuf = null;
    private int handLen = 0;
    private boolean handClaimed = false, handDone = false;
    private volatile boolean voskRec = false;
    private volatile boolean voskStop = false;
    private volatile boolean voskCancel = false;
    private volatile String cloudEngine = "google";
    private volatile String groqModel = "whisper-large-v3-turbo";
    private volatile String cloudWhy = "tap";
    private volatile boolean wakeRun = false;
    private volatile boolean wakeStop = false;
    private Thread wakeThread = null;
    private volatile double wakeConf = 0.75d;
    private volatile double wakePause = 0.5d;
    private volatile boolean wakeTalking = false;
    private volatile int endPauseFrames = 75;
    private volatile int noSpeechFrames = 350;
    private volatile boolean cloudRec = false;
    private volatile boolean cloudStop = false;
    private volatile boolean cloudCancel = false;
    private boolean usingHot = false;
    private String faceHash = "";
    private volatile int lastVoiced = 0;

    static /* synthetic */ int access$3408(MainActivity mainActivity) {
        int i = mainActivity.idc;
        mainActivity.idc = i + 1;
        return i;
    }

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.main = new Handler(Looper.getMainLooper());
        getWindow().addFlags(128);
        this.web = new WebView(this);
        WebSettings settings = this.web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(0);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        WebView.setWebContentsDebuggingEnabled(true);
        this.web.addJavascriptInterface(new Bridge(), "Android");
        this.web.setWebViewClient(new WebViewClient());
        this.web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest permissionRequest) {
                try {
                    permissionRequest.grant(permissionRequest.getResources());
                } catch (Throwable th) {
                }
            }

            @Override
            public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                return true;
            }
        });
        setContentView(this.web);
        this.tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int i) {
                if (i == 0) {
                    MainActivity.this.ttsReady = true;
                    try {
                        MainActivity.this.tts.setLanguage(Locale.US);
                    } catch (Throwable th) {
                    }
                    MainActivity.this.tts.setSpeechRate(0.97f);
                    MainActivity.this.tts.setPitch(1.02f);
                    MainActivity.this.tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        @Override
                        public void onStart(String str) {
                            MainActivity.this.eval("window.__mabuSpeakStart&&window.__mabuSpeakStart('" + MainActivity.this.jsEsc(str) + "')");
                        }

                        @Override
                        public void onDone(String str) {
                            MainActivity.this.eval("window.__mabuSpeakEnd&&window.__mabuSpeakEnd('" + MainActivity.this.jsEsc(str) + "')");
                        }

                        @Override
                        public void onError(String str) {
                            MainActivity.this.eval("window.__mabuSpeakEnd&&window.__mabuSpeakEnd('" + MainActivity.this.jsEsc(str) + "')");
                        }
                    });
                }
            }
        });
        this.recAvailable = SpeechRecognizer.isRecognitionAvailable(this);
        if (this.recAvailable) {
            this.rec = SpeechRecognizer.createSpeechRecognizer(this);
            this.rec.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle bundle2) {
                    MainActivity.this.eval("window.__mabuListen&&window.__mabuListen(1)");
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float f) {
                }

                @Override
                public void onBufferReceived(byte[] bArr) {
                }

                @Override
                public void onEndOfSpeech() {
                }

                @Override
                public void onError(int i) {
                    MainActivity.this.eval("window.__mabuSttErr?window.__mabuSttErr(" + i + "):(window.__mabuHeard&&window.__mabuHeard(''))");
                }

                @Override
                public void onResults(Bundle bundle2) {
                    ArrayList<String> stringArrayList = bundle2.getStringArrayList("results_recognition");
                    MainActivity.this.eval("window.__mabuHeard&&window.__mabuHeard('" + MainActivity.this.jsEsc((stringArrayList == null || stringArrayList.size() <= 0) ? "" : stringArrayList.get(0)) + "')");
                }

                @Override
                public void onPartialResults(Bundle bundle2) {
                }

                @Override
                public void onEvent(int i, Bundle bundle2) {
                }
            });
        }
        loadPage();
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                MainActivity.this.loadVosk();
            }
        });
        thread.setDaemon(true);
        thread.setPriority(1);
        thread.start();
        try {
            this.server = new LocalServer();
            this.port = this.server.getPort();
            this.server.start();
        } catch (IOException e) {
            this.port = 0;
        }
        this.web.loadUrl("http://127.0.0.1:" + this.port + "/");
        immersive();
    }

    @Override
    public void onWindowFocusChanged(boolean z) {
        super.onWindowFocusChanged(z);
        if (z) {
            immersive();
        }
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(5894);
    }

    @Override
    public void onBackPressed() {
        if (this.web == null || !this.web.canGoBack()) {
            moveTaskToBack(true);
        } else {
            this.web.goBack();
        }
    }

    @Override
    protected void onPause() {
        try {
            if (this.web != null) {
                this.web.evaluateJavascript("window.__mabuPush&&window.__mabuPush()", null);
            }
        } catch (Throwable th) {
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            stopFaceNative();
        } catch (Throwable th) {
        }
        try {
            if (this.server != null) {
                this.server.stopServer();
            }
        } catch (Throwable th2) {
        }
        try {
            if (this.rec != null) {
                this.rec.destroy();
            }
        } catch (Throwable th3) {
        }
        try {
            if (this.tts != null) {
                this.tts.stop();
                this.tts.shutdown();
            }
        } catch (Throwable th4) {
        }
        try {
            if (this.web != null) {
                this.web.destroy();
            }
        } catch (Throwable th5) {
        }
        super.onDestroy();
    }

    public void eval(final String str) {
        this.main.post(new Runnable() {
            @Override
            public void run() {
                if (MainActivity.this.web != null) {
                    try {
                        MainActivity.this.web.evaluateJavascript(str, null);
                    } catch (Throwable th) {
                    }
                }
            }
        });
    }

    public String jsEsc(String str) {
        if (str == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < str.length(); i++) {
            char charAt = str.charAt(i);
            if (charAt == '\\' || charAt == '\'') {
                sb.append('\\');
                sb.append(charAt);
            } else if (charAt == '\n' || charAt == '\r') {
                sb.append(' ');
            } else {
                sb.append(charAt);
            }
        }
        return sb.toString();
    }

    public File hotFile() {
        return new File(getFilesDir(), "face_hot.html");
    }

    public File hotVer() {
        return new File(getFilesDir(), "face_hot.ver");
    }

    public int versionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Throwable th) {
            return 0;
        }
    }

    private byte[] readFile(File file) throws IOException {
        FileInputStream fileInputStream = new FileInputStream(file);
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        byte[] bArr = new byte[8192];
        while (true) {
            int read = fileInputStream.read(bArr);
            if (read == -1) {
                fileInputStream.close();
                return byteArrayOutputStream.toByteArray();
            }
            byteArrayOutputStream.write(bArr, 0, read);
        }
    }

    private static String sha16(byte[] bArr) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(bArr);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", Byte.valueOf(digest[i])));
            }
            return sb.toString();
        } catch (Throwable th) {
            return "";
        }
    }

    public void loadPage() {
        String str;
        try {
            if (hotFile().exists() && hotVer().exists() && new String(readFile(hotVer()), "UTF-8").trim().equals(String.valueOf(versionCode()))) {
                byte[] readFile = readFile(hotFile());
                this.faceHash = sha16(readFile);
                str = new String(readFile, "UTF-8");
            } else {
                hotFile().delete();
                hotVer().delete();
                str = null;
            }
        } catch (Throwable th) {
            str = null;
        }
        try {
            this.usingHot = str != null;
            if (str == null) {
                byte[] readAsset = readAsset("face.html");
                this.faceHash = sha16(readAsset);
                str = new String(readAsset, "UTF-8");
            }
            String str2 = new String(readAsset("bridge.html"), "UTF-8");
            int lastIndexOf = str.lastIndexOf("</body>");
            this.htmlBytes = (lastIndexOf >= 0 ? str.substring(0, lastIndexOf) + str2 + "\n" + str.substring(lastIndexOf) : str + str2).getBytes("UTF-8");
        } catch (Throwable th2) {
            this.htmlBytes = "<h1>Could not load Mabu</h1>".getBytes();
        }
    }

    public byte[] download(String str, int i) throws IOException {
        HttpURLConnection httpURLConnection = (HttpURLConnection) new URL(str).openConnection();
        httpURLConnection.setConnectTimeout(6000);
        httpURLConnection.setReadTimeout(30000);
        int responseCode = httpURLConnection.getResponseCode();
        if (responseCode != 200) {
            throw new IOException("HTTP " + responseCode + (responseCode == 403 ? " (the update server only answers the tablet's reserved address)" : ""));
        }
        InputStream inputStream = httpURLConnection.getInputStream();
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        byte[] bArr = new byte[16384];
        do {
            int read = inputStream.read(bArr);
            if (read == -1) {
                inputStream.close();
                return byteArrayOutputStream.toByteArray();
            }
            byteArrayOutputStream.write(bArr, 0, read);
        } while (byteArrayOutputStream.size() <= i);
        throw new IOException("too big");
    }

    private byte[] readAsset(String str) throws IOException {
        InputStream open = getAssets().open(str);
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        byte[] bArr = new byte[8192];
        while (true) {
            int read = open.read(bArr);
            if (read == -1) {
                open.close();
                return byteArrayOutputStream.toByteArray();
            }
            byteArrayOutputStream.write(bArr, 0, read);
        }
    }

    public class Bridge {
        public Bridge() {
        }

        @JavascriptInterface
        public String isNative() {
            return "1";
        }

        @JavascriptInterface
        public int sttAvailable() {
            return MainActivity.this.recAvailable ? 1 : 0;
        }

        @JavascriptInterface
        public String importSettings() {
            try {
                File externalStorageDirectory = Environment.getExternalStorageDirectory();
                String[] strArr = {"bluetooth", "Bluetooth", "Download", "Downloads", "download", ""};
                File file = null;
                for (int i = 0; i < strArr.length; i++) {
                    File[] listFiles = (strArr[i].length() == 0 ? externalStorageDirectory : new File(externalStorageDirectory, strArr[i])).listFiles();
                    if (listFiles != null) {
                        for (File file2 : listFiles) {
                            String lowerCase = file2.getName().toLowerCase(Locale.US);
                            if (file2.isFile() && lowerCase.startsWith("mabu_settings") && ((lowerCase.endsWith(".json") || lowerCase.endsWith(".txt")) && (file == null || file2.lastModified() > file.lastModified()))) {
                                file = file2;
                            }
                        }
                    }
                }
                if (file == null) {
                    return "";
                }
                if (file.length() > 200000) {
                    return "ERR:That settings file is too large.";
                }
                FileInputStream fileInputStream = new FileInputStream(file);
                ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                byte[] bArr = new byte[4096];
                while (true) {
                    int read = fileInputStream.read(bArr);
                    if (read == -1) {
                        fileInputStream.close();
                        MainActivity.this.lastImport = file;
                        return new String(byteArrayOutputStream.toByteArray(), "UTF-8");
                    }
                    byteArrayOutputStream.write(bArr, 0, read);
                }
            } catch (Throwable th) {
                return "ERR:Could not read the settings file (" + th.getClass().getSimpleName() + ").";
            }
        }

        @JavascriptInterface
        public int deleteSettings() {
            try {
                if (MainActivity.this.lastImport != null && MainActivity.this.lastImport.delete()) {
                    MainActivity.this.lastImport = null;
                    return 1;
                }
            } catch (Throwable th) {
            }
            return 0;
        }

        @JavascriptInterface
        public String startFace() {
            if (MainActivity.this.faceRun) {
                return "";
            }
            final String[] strArr = {"timed out opening the camera"};
            final CountDownLatch countDownLatch = new CountDownLatch(1);
            MainActivity.this.main.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        strArr[0] = MainActivity.this.startFaceNative();
                    } catch (Throwable th) {
                        strArr[0] = String.valueOf(th);
                    }
                    countDownLatch.countDown();
                }
            });
            try {
                countDownLatch.await(6L, TimeUnit.SECONDS);
            } catch (Throwable th) {
            }
            return strArr[0];
        }

        @JavascriptInterface
        public void stopFace() {
            MainActivity.this.main.post(new Runnable() {
                @Override
                public void run() {
                    MainActivity.this.stopFaceNative();
                }
            });
        }

        @JavascriptInterface
        public String faceInfo() {
            return MainActivity.this.faceStatus;
        }

        @JavascriptInterface
        public void setBrightness(final float f) {
            MainActivity.this.main.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        WindowManager.LayoutParams attributes = MainActivity.this.getWindow().getAttributes();
                        attributes.screenBrightness = f;
                        MainActivity.this.getWindow().setAttributes(attributes);
                    } catch (Throwable th) {
                    }
                }
            });
        }

        @JavascriptInterface
        public int voskAvailable() {
            return MainActivity.this.voskModel != null ? 1 : 0;
        }

        @JavascriptInterface
        public String voskInfo() {
            return MainActivity.this.voskStatus;
        }

        @JavascriptInterface
        public void startListenVosk() {
            if (MainActivity.this.voskRec || MainActivity.this.voskModel == null) {
                if (MainActivity.this.voskModel == null) {
                    MainActivity.this.eval("window.__mabuSttFail&&window.__mabuSttFail('On-device speech is still loading (" + MainActivity.this.jsEsc(MainActivity.this.voskStatus) + ").')");
                    return;
                }
                return;
            }
            MainActivity.this.stopWakeNow();
            MainActivity.this.voskRec = true;
            MainActivity.this.voskStop = false;
            MainActivity.this.voskCancel = false;
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    MainActivity.this.voskListen();
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        @JavascriptInterface
        public void stopListenVosk(int i) {
            if (i == 0) {
                MainActivity.this.voskCancel = true;
            }
            MainActivity.this.voskStop = true;
        }

        @JavascriptInterface
        public String prefGet(String str) {
            try {
                return MainActivity.this.getSharedPreferences("mabu_store", 0).getString(str, "");
            } catch (Throwable th) {
                return "";
            }
        }

        @JavascriptInterface
        public void prefSet(String str, String str2) {
            try {
                MainActivity.this.getSharedPreferences("mabu_store", 0).edit().putString(str, str2).commit();
            } catch (Throwable th) {
            }
        }

        @JavascriptInterface
        public void setCamRotation(int i) {
            MainActivity mainActivity = MainActivity.this;
            if (i != 0 && i != 90 && i != 180 && i != 270) {
                i = -1;
            }
            mainActivity.camRotFixed = i;
            if (MainActivity.this.camRotFixed >= 0) {
                MainActivity.this.faceRot = MainActivity.this.camRotFixed;
                MainActivity.this.faceLocked = true;
            } else {
                MainActivity.this.faceLocked = false;
                MainActivity.this.faceMiss = 0;
            }
            MainActivity.this.getSharedPreferences("mabu", 0).edit().putInt("rotFixed", MainActivity.this.camRotFixed).apply();
        }

        @JavascriptInterface
        public void setTrackMode(String str) {
            if ("face".equals(str) || "motion".equals(str) || "both".equals(str)) {
                MainActivity.this.trackMode = str;
            }
        }

        @JavascriptInterface
        public void httpGetIcs(final String str, final int i) {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    String valueOf = "";
                    int i2 = 0;
                    try {
                        if (!str.startsWith("https://")) {
                            throw new IllegalArgumentException("https only");
                        }
                        URL url = new URL(str);
                        HttpURLConnection httpURLConnection = null;
                        int i3 = 0;
                        while (i3 < 5) {
                            httpURLConnection = (HttpURLConnection) url.openConnection();
                            httpURLConnection.setConnectTimeout(10000);
                            httpURLConnection.setReadTimeout(30000);
                            httpURLConnection.setInstanceFollowRedirects(false);
                            httpURLConnection.setRequestProperty("User-Agent", "MabuCompanion/1.0");
                            i2 = httpURLConnection.getResponseCode();
                            if (i2 < 300 || i2 >= 400 || httpURLConnection.getHeaderField("Location") == null) {
                                break;
                            }
                            URL url2 = new URL(url, httpURLConnection.getHeaderField("Location"));
                            httpURLConnection.disconnect();
                            i3++;
                            url = url2;
                        }
                        if (i2 != 200) {
                            valueOf = "HTTP " + i2;
                        } else {
                            BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(httpURLConnection.getInputStream(), "UTF-8"));
                            Calendar calendar = Calendar.getInstance();
                            calendar.add(5, -3);
                            String format = String.format(Locale.US, "%04d%02d%02d", Integer.valueOf(calendar.get(1)), Integer.valueOf(calendar.get(2) + 1), Integer.valueOf(calendar.get(5)));
                            StringBuilder sb = new StringBuilder();
                            StringBuilder sb2 = null;
                            String str2 = "";
                            boolean z = false;
                            long j = 0;
                            int i4 = 0;
                            int i5 = 0;
                            while (true) {
                                String readLine = bufferedReader.readLine();
                                if (readLine == null) {
                                    break;
                                }
                                j += readLine.length();
                                if (j > 60000000) {
                                    break;
                                }
                                if (sb2 == null) {
                                    if (readLine.startsWith("BEGIN:VEVENT")) {
                                        sb2 = new StringBuilder();
                                        str2 = "";
                                        z = false;
                                        sb2.append(readLine).append('\n');
                                    } else if (!readLine.startsWith("BEGIN:VTIMEZONE") && sb.length() < 2000) {
                                        sb.append(readLine).append('\n');
                                    }
                                } else {
                                    sb2.append(readLine).append('\n');
                                    if (readLine.startsWith("DTSTART")) {
                                        int indexOf = readLine.indexOf(58);
                                        if (indexOf >= 0 && readLine.length() >= indexOf + 9) {
                                            str2 = readLine.substring(indexOf + 1, indexOf + 9);
                                        }
                                    } else if (readLine.startsWith("RRULE")) {
                                        z = true;
                                    } else if (readLine.startsWith("END:VEVENT")) {
                                        i5++;
                                        if (z || str2.compareTo(format) >= 0) {
                                            sb.append((CharSequence) sb2);
                                            i4++;
                                        }
                                        sb2 = null;
                                        if (sb.length() > 3000000) {
                                            break;
                                        }
                                    } else {
                                        continue;
                                    }
                                }
                            }
                            bufferedReader.close();
                            sb.append("END:VCALENDAR\n");
                            valueOf = sb.toString();
                            MainActivity.this.calStatus = "kept " + i4 + " of " + i5 + " events";
                        }
                    } catch (Throwable th) {
                        i2 = 0;
                        valueOf = String.valueOf(th);
                    }
                    MainActivity.this.eval("window.__mabuHttp&&window.__mabuHttp(" + i + "," + i2 + ",'" + valueOf.replace("\\", "\\\\").replace("'", "\\'").replace("\r", "").replace("\n", "\\n").replace("\u2028", " ").replace("\u2029", " ") + "')");
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        @JavascriptInterface
        public String calInfo() {
            return MainActivity.this.calStatus;
        }

        @JavascriptInterface
        public void httpPost(final String str, final String str2, final String str3, final String str4, final int i) {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    String valueOf = "";
                    int i2 = 0;
                    try {
                        if (!str.startsWith("https://")) {
                            throw new IllegalArgumentException("https only");
                        }
                        HttpURLConnection httpURLConnection = (HttpURLConnection) new URL(str).openConnection();
                        httpURLConnection.setConnectTimeout(10000);
                        httpURLConnection.setReadTimeout(30000);
                        httpURLConnection.setRequestMethod("POST");
                        httpURLConnection.setDoOutput(true);
                        httpURLConnection.setRequestProperty("Content-Type", str3);
                        if (str2 != null && str2.length() > 0) {
                            httpURLConnection.setRequestProperty("Authorization", str2);
                        }
                        OutputStream outputStream = httpURLConnection.getOutputStream();
                        outputStream.write(str4.getBytes("UTF-8"));
                        outputStream.close();
                        i2 = httpURLConnection.getResponseCode();
                        InputStream errorStream = i2 >= 400 ? httpURLConnection.getErrorStream() : httpURLConnection.getInputStream();
                        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                        if (errorStream != null) {
                            byte[] bArr = new byte[4096];
                            while (true) {
                                int read = errorStream.read(bArr);
                                if (read == -1 || byteArrayOutputStream.size() >= 500000) {
                                    break;
                                } else {
                                    byteArrayOutputStream.write(bArr, 0, read);
                                }
                            }
                            errorStream.close();
                        }
                        valueOf = new String(byteArrayOutputStream.toByteArray(), "UTF-8");
                    } catch (Throwable th) {
                        valueOf = String.valueOf(th);
                        i2 = 0;
                    }
                    MainActivity.this.eval("window.__mabuHttp&&window.__mabuHttp(" + i + "," + i2 + ",'" + MainActivity.this.jsEsc(valueOf) + "')");
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        @JavascriptInterface
        public void httpGet(final String str, final int i) {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    String valueOf = "";
                    int i2 = 0;
                    try {
                        if (!str.startsWith("https://")) {
                            throw new IllegalArgumentException("https only");
                        }
                        HttpURLConnection httpURLConnection = (HttpURLConnection) new URL(str).openConnection();
                        httpURLConnection.setConnectTimeout(8000);
                        httpURLConnection.setReadTimeout(10000);
                        httpURLConnection.setRequestProperty("User-Agent", "MabuCompanion/1.0");
                        i2 = httpURLConnection.getResponseCode();
                        InputStream errorStream = i2 >= 400 ? httpURLConnection.getErrorStream() : httpURLConnection.getInputStream();
                        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                        if (errorStream != null) {
                            byte[] bArr = new byte[4096];
                            while (true) {
                                int read = errorStream.read(bArr);
                                if (read == -1 || byteArrayOutputStream.size() >= 500000) {
                                    break;
                                } else {
                                    byteArrayOutputStream.write(bArr, 0, read);
                                }
                            }
                            errorStream.close();
                        }
                        valueOf = new String(byteArrayOutputStream.toByteArray(), "UTF-8");
                    } catch (Throwable th) {
                        valueOf = String.valueOf(th);
                        i2 = 0;
                    }
                    MainActivity.this.eval("window.__mabuHttp&&window.__mabuHttp(" + i + "," + i2 + ",'" + MainActivity.this.jsEsc(valueOf) + "')");
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        @JavascriptInterface
        public void fetchText(final String str, final int i) {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    int i2 = 200;
                    String str2 = "";
                    try {
                        str2 = Base64.encodeToString(MainActivity.this.download(str, 2000000), 2);
                    } catch (Throwable th) {
                        i2 = 0;
                        try {
                            str2 = Base64.encodeToString(String.valueOf(th.getMessage()).getBytes("UTF-8"), 2);
                        } catch (Throwable th2) {
                        }
                    }
                    MainActivity.this.eval("window.__mabuText&&window.__mabuText(" + i + "," + i2 + ",'" + str2 + "')");
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        @JavascriptInterface
        public void updateHtml(final String str) {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        byte[] download = MainActivity.this.download(str, 3000000);
                        String str2 = new String(download, "UTF-8");
                        if (download.length < 20000 || str2.indexOf("</body>") < 0 || str2.indexOf("<script") < 0) {
                            throw new IOException("that doesn't look like the face page");
                        }
                        File file = new File(MainActivity.this.getFilesDir(), "face_hot.tmp");
                        FileOutputStream fileOutputStream = new FileOutputStream(file);
                        fileOutputStream.write(download);
                        fileOutputStream.close();
                        if (!file.renameTo(MainActivity.this.hotFile())) {
                            MainActivity.this.hotFile().delete();
                            if (!file.renameTo(MainActivity.this.hotFile())) {
                                throw new IOException("couldn't save it");
                            }
                        }
                        FileOutputStream fileOutputStream2 = new FileOutputStream(MainActivity.this.hotVer());
                        fileOutputStream2.write(String.valueOf(MainActivity.this.versionCode()).getBytes("UTF-8"));
                        fileOutputStream2.close();
                        MainActivity.this.loadPage();
                        MainActivity.this.eval("window.__mabuUpd&&window.__mabuUpd('html',1,'')");
                    } catch (Throwable th) {
                        MainActivity.this.eval("window.__mabuUpd&&window.__mabuUpd('html',0,'" + MainActivity.this.jsEsc(String.valueOf(th.getMessage())) + "')");
                    }
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        @JavascriptInterface
        public void clearHtml() {
            MainActivity.this.hotFile().delete();
            MainActivity.this.hotVer().delete();
            MainActivity.this.loadPage();
        }

        @JavascriptInterface
        public String pageHash() {
            return MainActivity.this.faceHash;
        }

        @JavascriptInterface
        public int pageFromPc() {
            return MainActivity.this.usingHot ? 1 : 0;
        }

        @JavascriptInterface
        public void reloadPage() {
            MainActivity.this.main.post(new Runnable() {
                @Override
                public void run() {
                    MainActivity.this.web.reload();
                }
            });
        }

        @JavascriptInterface
        public void installApk(final String str) {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        byte[] download = MainActivity.this.download(str, 120000000);
                        if (download.length < 100000 || download[0] != 80 || download[1] != 75) {
                            throw new IOException("that isn't an APK");
                        }
                        File externalStoragePublicDirectory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                        externalStoragePublicDirectory.mkdirs();
                        final File file = new File(externalStoragePublicDirectory, "piper-update.apk");
                        FileOutputStream fileOutputStream = new FileOutputStream(file);
                        fileOutputStream.write(download);
                        fileOutputStream.close();
                        MainActivity.this.eval("window.__mabuUpd&&window.__mabuUpd('apk',1,'')");
                        MainActivity.this.main.post(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    Intent intent = new Intent("android.intent.action.VIEW");
                                    intent.setDataAndType(Uri.fromFile(file), "application/vnd.android.package-archive");
                                    intent.addFlags(268435456);
                                    MainActivity.this.startActivity(intent);
                                } catch (Throwable th) {
                                    MainActivity.this.eval("window.__mabuUpd&&window.__mabuUpd('apk',0,'" + MainActivity.this.jsEsc("Android wouldn't open the installer: " + th.getMessage()) + "')");
                                }
                            }
                        });
                    } catch (Throwable th) {
                        MainActivity.this.eval("window.__mabuUpd&&window.__mabuUpd('apk',0,'" + MainActivity.this.jsEsc(String.valueOf(th.getMessage())) + "')");
                    }
                }
            });
            thread.setDaemon(true);
            thread.start();
        }
        @JavascriptInterface
        public String netInfo() {
            // the tablet's IPv4 address and MAC (Wi-Fi preferred), shown in settings for DHCP reservations
            String ip = "", mac = "";
            try {
                Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
                while (ifs != null && ifs.hasMoreElements()) {
                    NetworkInterface ni = ifs.nextElement();
                    if (!ni.isUp() || ni.isLoopback()) continue;
                    String v4 = "";
                    Enumeration<InetAddress> as = ni.getInetAddresses();
                    while (as.hasMoreElements()) {
                        InetAddress a = as.nextElement();
                        if (a instanceof Inet4Address) v4 = a.getHostAddress();
                    }
                    if (v4.length() == 0) continue;
                    if (ip.length() > 0 && !ni.getName().startsWith("wlan")) continue;
                    ip = v4;
                    mac = "";
                    try {
                        byte[] hw = ni.getHardwareAddress();
                        if (hw != null) {
                            StringBuilder sb = new StringBuilder();
                            for (int k = 0; k < hw.length; k++) { if (k > 0) sb.append(':'); sb.append(String.format("%02X", Byte.valueOf(hw[k]))); }
                            mac = sb.toString();
                        }
                    } catch (Throwable ignored) { }
                }
            } catch (Throwable ignored) { }
            return ip + (mac.length() > 0 ? "  \u00b7  " + mac : "");
        }

        @JavascriptInterface
        public String appVersion() {
            try {
                return MainActivity.this.getPackageManager().getPackageInfo(MainActivity.this.getPackageName(), 0).versionName;
            } catch (Throwable th) {
                return "?";
            }
        }

        @JavascriptInterface
        public int setVolume(int i) {
            try {
                AudioManager audioManager = (AudioManager) MainActivity.this.getSystemService("audio");
                int streamMaxVolume = audioManager.getStreamMaxVolume(3);
                try {
                    audioManager.setStreamVolume(3, Math.round((Math.max(0, Math.min(100, i)) * streamMaxVolume) / 100.0f), 0);
                } catch (Throwable th) {
                }
                return Math.round((audioManager.getStreamVolume(3) * 100.0f) / streamMaxVolume);
            } catch (Throwable th2) {
                return -1;
            }
        }

        @JavascriptInterface
        public int getVolume() {
            try {
                AudioManager audioManager = (AudioManager) MainActivity.this.getSystemService("audio");
                return Math.round((audioManager.getStreamVolume(3) * 100.0f) / audioManager.getStreamMaxVolume(3));
            } catch (Throwable th) {
                return -1;
            }
        }

        @JavascriptInterface
        public void setTtsGain(int i) {
            MainActivity.this.ttsGain = Math.max(0.0f, Math.min(1.0f, i / 100.0f));
        }

        @JavascriptInterface
        public void speakId(final String str, final int i) {
            if (!MainActivity.this.ttsReady || MainActivity.this.tts == null) {
                MainActivity.this.eval("window.__mabuSpeakEnd&&window.__mabuSpeakEnd('m" + i + "')");
            } else {
                MainActivity.this.main.post(new Runnable() {
                    @Override
                    public void run() {
                        HashMap<String, String> hashMap = new HashMap<>();
                        hashMap.put("utteranceId", "m" + i);
                        hashMap.put("volume", String.valueOf(MainActivity.this.ttsGain));
                        MainActivity.this.tts.speak(str, 0, hashMap);
                    }
                });
            }
        }

        @JavascriptInterface
        public void speak(final String str) {
            if (!MainActivity.this.ttsReady || MainActivity.this.tts == null) {
                MainActivity.this.eval("window.__mabuSpeakEnd&&window.__mabuSpeakEnd()");
            } else {
                MainActivity.this.main.post(new Runnable() {
                    @Override
                    public void run() {
                        HashMap<String, String> hashMap = new HashMap<>();
                        hashMap.put("utteranceId", "mabu" + MainActivity.access$3408(MainActivity.this));
                        MainActivity.this.tts.speak(str, 0, hashMap);
                    }
                });
            }
        }

        @JavascriptInterface
        public void stopSpeak() {
            if (MainActivity.this.tts != null) {
                try {
                    MainActivity.this.tts.stop();
                } catch (Throwable th) {
                }
            }
        }

        @JavascriptInterface
        public void startListen() {
            MainActivity.this.main.post(new Runnable() {
                @Override
                public void run() {
                    if (MainActivity.this.rec == null) {
                        MainActivity.this.eval("window.__mabuHeard&&window.__mabuHeard('')");
                        return;
                    }
                    Intent intent = new Intent("android.speech.action.RECOGNIZE_SPEECH");
                    intent.putExtra("android.speech.extra.LANGUAGE_MODEL", "free_form");
                    intent.putExtra("android.speech.extra.LANGUAGE", "en-US");
                    intent.putExtra("calling_package", MainActivity.this.getPackageName());
                    intent.putExtra("android.speech.extra.PARTIAL_RESULTS", false);
                    try {
                        MainActivity.this.rec.startListening(intent);
                    } catch (Throwable th) {
                        MainActivity.this.eval("window.__mabuHeard&&window.__mabuHeard('')");
                    }
                }
            });
        }

        @JavascriptInterface
        public void startListenGroq(final String str) {
            if (!MainActivity.this.cloudRec) {
                MainActivity.this.stopWakeNow();
                MainActivity.this.cloudRec = true;
                MainActivity.this.cloudStop = false;
                MainActivity.this.cloudCancel = false;
                MainActivity.this.cloudEngine = "groq";
                Thread thread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        MainActivity.this.cloudListen(str);
                    }
                });
                thread.setDaemon(true);
                thread.start();
            }
        }

        @JavascriptInterface
        public int startWake(final String str, final String str2) {
            if (MainActivity.this.voskModel == null) {
                return 0;
            }
            if (MainActivity.this.wakeRun || MainActivity.this.cloudRec || MainActivity.this.voskRec) {
                return !MainActivity.this.wakeRun ? 0 : 1;
            }
            MainActivity.this.wakeRun = true;
            MainActivity.this.wakeStop = false;
            MainActivity.this.wakeThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    MainActivity.this.wakeListen(str, str2);
                }
            });
            MainActivity.this.wakeThread.setDaemon(true);
            MainActivity.this.wakeThread.start();
            return 1;
        }

        @JavascriptInterface
        public void stopWake() {
            MainActivity.this.stopWakeNow();
        }

        @JavascriptInterface
        public void setWakeSensitivity(int i) {
            MainActivity.this.wakeMaxLen = 1.6d;
            if (i <= 0) {
                MainActivity.this.wakeConf = 0.88d;
                MainActivity.this.wakePause = 0.35d;
            } else if (i >= 3) {                       // very loose: noisy rooms; the quiet-before check is effectively off
                MainActivity.this.wakeConf = 0.45d;
                MainActivity.this.wakePause = 1.1d;
                MainActivity.this.wakeMaxLen = 2.2d;
            } else if (i == 2) {
                MainActivity.this.wakeConf = 0.55d;
                MainActivity.this.wakePause = 0.85d;
                MainActivity.this.wakeMaxLen = 1.9d;
            } else {
                MainActivity.this.wakeConf = 0.75d;
                MainActivity.this.wakePause = 0.5d;
            }
        }

        @JavascriptInterface
        public void setEndPauseMs(int i) {
            MainActivity.this.endPauseFrames = Math.max(25, Math.min(200, i / 20));
        }

        @JavascriptInterface
        public void setNoSpeechMs(int i) {
            MainActivity.this.noSpeechFrames = Math.max(50, Math.min(1000, i / 20));
        }

        @JavascriptInterface
        public void setGroqModel(String str) {
            if (str == null || !str.startsWith("whisper")) {
                return;
            }
            MainActivity.this.groqModel = str;
        }

        @JavascriptInterface
        public void chime() {
            try {
                new ToneGenerator(3, 35).startTone(28, 140);
            } catch (Throwable th) {
            }
        }

        @JavascriptInterface
        public void startListenCloud(final String str) {
            if (!MainActivity.this.cloudRec) {
                MainActivity.this.stopWakeNow();
                MainActivity.this.cloudEngine = "google";
                MainActivity.this.cloudRec = true;
                MainActivity.this.cloudStop = false;
                MainActivity.this.cloudCancel = false;
                Thread thread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        MainActivity.this.cloudListen(str);
                    }
                });
                thread.setDaemon(true);
                thread.start();
            }
        }

        @JavascriptInterface
        public void stopListenCloud(int i) {
            if (i == 0) {
                MainActivity.this.cloudCancel = true;
            }
            MainActivity.this.cloudStop = true;
        }

        @JavascriptInterface
        public void stopListen() {
            MainActivity.this.main.post(new Runnable() {
                @Override
                public void run() {
                    if (MainActivity.this.rec != null) {
                        try {
                            MainActivity.this.rec.cancel();
                        } catch (Throwable th) {
                        }
                    }
                }
            });
        }
    }

    public String startFaceNative() {
        boolean z;
        Camera.Size size = null;
        try {
            int numberOfCameras = Camera.getNumberOfCameras();
            if (numberOfCameras <= 0) {
                return "this tablet reports no camera";
            }
            Camera.CameraInfo cameraInfo = new Camera.CameraInfo();
            int i = 0;
            while (true) {
                if (i >= numberOfCameras) {
                    z = false;
                    i = 0;
                    break;
                }
                Camera.getCameraInfo(i, cameraInfo);
                if (cameraInfo.facing == 1) {
                    z = true;
                    break;
                }
                i++;
            }
            this.cam = Camera.open(i);
            if (this.cam == null) {
                return "the camera would not open";
            }
            try {
                Camera.Parameters parameters = this.cam.getParameters();
                List<Camera.Size> supportedPreviewSizes = parameters.getSupportedPreviewSizes();
                if (supportedPreviewSizes != null) {
                    int i2 = 0;
                    while (i2 < supportedPreviewSizes.size()) {
                        Camera.Size size2 = supportedPreviewSizes.get(i2);
                        if (size2.width < 320) {
                            size2 = size;
                        } else if (size != null && Math.abs(size2.width - 640) >= Math.abs(size.width - 640)) {
                            size2 = size;
                        }
                        i2++;
                        size = size2;
                    }
                }
                if (size != null) {
                    parameters.setPreviewSize(size.width, size.height);
                    this.cam.setParameters(parameters);
                }
            } catch (Throwable th) {
            }
            Camera.Size previewSize = this.cam.getParameters().getPreviewSize();
            final int i3 = previewSize.width;
            final int i4 = previewSize.height;
            this.faceTex = new SurfaceTexture(10);
            this.cam.setPreviewTexture(this.faceTex);
            this.faceThread = new HandlerThread("mabu-face", 10);
            this.faceThread.start();
            this.faceH = new Handler(this.faceThread.getLooper());
            this.faceRot = 0;
            this.faceMiss = 0;
            this.faceFrames = 0;
            this.faceHits = 0;
            this.faceLocked = false;
            this.faceT0 = System.currentTimeMillis();
            this.faceRoiS = 0;
            this.faceFps = 0.0f;
            this.faceLastT = 0L;
            this.motPrev = null;
            this.motX = -1.0f;
            this.motHits = 0;
            this.faceRot = getSharedPreferences("mabu", 0).getInt("rot", 0);
            this.camRotFixed = getSharedPreferences("mabu", 0).getInt("rotFixed", -1);
            if (this.camRotFixed >= 0) {
                this.faceRot = this.camRotFixed;
                this.faceLocked = true;
            }
            final String str = "camera " + i + (z ? " (front)" : "") + " " + i3 + "x" + i4;
            this.faceStatus = str + ", starting";
            this.cam.addCallbackBuffer(new byte[((i3 * i4) * 3) / 2]);
            this.cam.setPreviewCallbackWithBuffer(new Camera.PreviewCallback() {
                @Override
                public void onPreviewFrame(final byte[] bArr, final Camera camera) {
                    Handler handler = MainActivity.this.faceH;
                    if (handler != null && MainActivity.this.faceRun && bArr != null) {
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    MainActivity.this.trackFrame(bArr, i3, i4, str);
                                } catch (Throwable th2) {
                                    MainActivity.this.faceStatus = str + ", detector error: " + th2;
                                }
                                try {
                                    Thread.sleep(MainActivity.this.faceRoiS > 0 ? 15L : 45L);
                                } catch (Throwable th3) {
                                }
                                if (MainActivity.this.faceRun) {
                                    try {
                                        camera.addCallbackBuffer(bArr);
                                    } catch (Throwable th4) {
                                    }
                                }
                            }
                        });
                    }
                }
            });
            this.faceRun = true;
            this.cam.startPreview();
            return "";
        } catch (Throwable th2) {
            stopFaceNative();
            String message = th2.getMessage();
            return th2.getClass().getSimpleName() + (message != null ? ": " + message : "");
        }
    }

    public void stopFaceNative() {
        this.faceRun = false;
        try {
            if (this.cam != null) {
                this.cam.setPreviewCallbackWithBuffer(null);
                this.cam.stopPreview();
                this.cam.release();
            }
        } catch (Throwable th) {
        }
        this.cam = null;
        try {
            if (this.faceThread != null) {
                this.faceThread.quit();
            }
        } catch (Throwable th2) {
        }
        this.faceThread = null;
        this.faceH = null;
        try {
            if (this.faceTex != null) {
                this.faceTex.release();
            }
        } catch (Throwable th3) {
        }
        this.faceTex = null;
        this.faceStatus = "off";
    }

    public void trackFrame(byte[] bArr, int i, int i2, String str) {
        String str2;
        String str3;
        boolean z = !"motion".equals(this.trackMode);
        float[] motionDetect = !"face".equals(this.trackMode) ? motionDetect(bArr, i, i2) : null;
        boolean z2 = false;
        if (z) {
            z2 = faceDetect(bArr, i, i2, str, motionDetect == null);
        }
        long currentTimeMillis = System.currentTimeMillis();
        if (this.faceLastT > 0) {
            float max = Math.max(1L, currentTimeMillis - this.faceLastT);
            this.faceFps = this.faceFps == 0.0f ? 1000.0f / max : ((1000.0f / max) * 0.15f) + (this.faceFps * 0.85f);
        }
        this.faceLastT = currentTimeMillis;
        this.faceFrames++;
        if (z2) {
            str2 = "FACE SEEN";
        } else if (motionDetect != null) {
            str2 = "MOTION";
            this.motHits++;
            this.lastX = motionDetect[0];
            this.lastY = motionDetect[1];
            eval("window.__mabuFace&&window.__mabuFace(2," + motionDetect[0] + "," + motionDetect[1] + ")");
        } else {
            str2 = "nothing";
            if (currentTimeMillis - this.faceLastNo > 500) {
                this.faceLastNo = currentTimeMillis;
                eval("window.__mabuFace&&window.__mabuFace(0,0,0)");
            }
        }
        StringBuilder append = new StringBuilder().append(str).append(", mode ").append(this.trackMode).append(", ").append(Math.round(this.faceFps * 10.0f) / 10.0f).append(" fps, rotation ").append(this.faceRot);
        if (this.faceLocked) {
            str3 = " (locked)";
        } else {
            str3 = z ? " (searching)" : "";
        }
        this.faceStatus = append.append(str3).append(", ").append(str2).append(this.lastX >= 0.0f ? String.format(Locale.US, " at x %.2f y %.2f", Float.valueOf(this.lastX), Float.valueOf(this.lastY)) : "").append(", faces ").append(this.faceHits).append(" / motion ").append(this.motHits).append(" of ").append(this.faceFrames).append(" frames").toString();
    }

    private float[] motionDetect(byte[] bArr, int i, int i2) {
        int max = Math.max(1, Math.round(Math.max(i, i2) / 160.0f));
        int i3 = i / max;
        int i4 = i2 / max;
        int i5 = i3 * i4;
        byte[] bArr2 = new byte[i5];
        for (int i6 = 0; i6 < i4; i6++) {
            int i7 = i6 * max * i;
            for (int i8 = 0; i8 < i3; i8++) {
                bArr2[(i6 * i3) + i8] = bArr[(i8 * max) + i7];
            }
        }
        byte[] bArr3 = this.motPrev;
        this.motPrev = bArr2;
        if (bArr3 == null || bArr3.length != i5) {
            return null;
        }
        int i9 = 0;
        long j = 0;
        float f = 2.0f;
        float[] fArr = new float[1];
        float[] fArr2 = new float[1];
        for (int i10 = 0; i10 < i4; i10++) {
            for (int i11 = 0; i11 < i3; i11++) {
                int i12 = (i10 * i3) + i11;
                if (Math.abs((bArr2[i12] & 255) - (bArr3[i12] & 255)) >= 28) {
                    i9++;
                    upright(i11 / (float) i3, i10 / (float) i4, fArr, fArr2);   // float division (the decompiler had dropped the cast)
                    j += (long) (fArr[0] * 10000.0f);
                    if (fArr2[0] < f) {
                        f = fArr2[0];
                    }
                }
            }
        }
        if (i9 < i5 / 250 || i9 > (i5 * 2) / 5) {
            if (i9 < i5 / 250 && this.motX >= 0.0f) {
                this.motX = -1.0f;
                this.motY = -1.0f;
            }
            return null;
        }
        float f2 = (j / i9) / 10000.0f;
        float min = Math.min(1.0f, f + 0.08f);
        if (this.motX < 0.0f) {
            this.motX = f2;
            this.motY = min;
        } else {
            this.motX = (f2 * 0.45f) + (this.motX * 0.55f);
            this.motY = (min * 0.45f) + (this.motY * 0.55f);
        }
        return new float[]{this.motX, this.motY};
    }

    private void upright(float f, float f2, float[] fArr, float[] fArr2) {
        if (this.faceRot != 0) {
            if (this.faceRot != 90) {
                if (this.faceRot != 180) {
                    fArr[0] = f2;
                    fArr2[0] = 1.0f - f;
                    return;
                } else {
                    fArr[0] = 1.0f - f;
                    fArr2[0] = 1.0f - f2;
                    return;
                }
            }
            fArr[0] = 1.0f - f2;
            fArr2[0] = f;
            return;
        }
        fArr[0] = f;
        fArr2[0] = f2;
    }

    private boolean faceDetect(byte[] bArr, int i, int i2, String str, boolean z) {
        int i3;
        int i4;
        int i5;
        int i6;
        int max = Math.max(1, Math.round(Math.max(i, i2) / 320.0f));
        int i7 = i / max;
        int i8 = i2 / max;
        boolean z2 = this.faceRot == 90 || this.faceRot == 270;
        int i9 = z2 ? i8 : i7;
        int i10 = z2 ? i7 : i8;
        int i11 = 0;
        int i12 = 0;
        int i13 = i9 & (-2);
        boolean z3 = this.faceRoiS > 0 && this.faceRoiS < Math.min(i9, i10);
        if (z3) {
            i13 = this.faceRoiS;
            i3 = this.faceRoiS;
            i11 = Math.max(0, Math.min(i9 - i13, this.faceRoiX - (i13 / 2)));
            i12 = Math.max(0, Math.min(i10 - i3, this.faceRoiY - (i3 / 2)));
        } else {
            i3 = i10;
        }
        if (this.facePx == null || this.facePx.length != i13 * i3) {
            this.facePx = new int[i13 * i3];
        }
        for (int i14 = 0; i14 < i3; i14++) {
            int i15 = i12 + i14;
            for (int i16 = 0; i16 < i13; i16++) {
                int i17 = i11 + i16;
                if (this.faceRot == 0) {
                    i6 = i15;
                    i5 = i17;
                } else if (this.faceRot == 90) {
                    i6 = (i8 - 1) - i17;
                    i5 = i15;
                } else if (this.faceRot == 180) {
                    i5 = (i7 - 1) - i17;
                    i6 = (i8 - 1) - i15;
                } else {
                    i5 = (i7 - 1) - i15;
                    i6 = i17;
                }
                if (i5 < 0) {
                    i5 = 0;
                }
                if (i6 < 0) {
                    i6 = 0;
                }
                if (i5 >= i7) {
                    i5 = i7 - 1;
                }
                if (i6 >= i8) {
                    i6 = i8 - 1;
                }
                int i18 = bArr[(i6 * max * i) + (i5 * max)] & 255;
                this.facePx[(i14 * i13) + i16] = i18 | (-16777216) | (i18 << 16) | (i18 << 8);
            }
        }
        Bitmap createBitmap = Bitmap.createBitmap(this.facePx, i13, i3, Bitmap.Config.RGB_565);
        Integer valueOf = Integer.valueOf((i13 * 10000) + i3);
        FaceDetector faceDetector = this.faceDets.get(valueOf);
        if (faceDetector == null) {
            if (this.faceDets.size() > 6) {
                this.faceDets.clear();
            }
            faceDetector = new FaceDetector(i13, i3, 1);
            this.faceDets.put(valueOf, faceDetector);
        }
        FaceDetector.Face[] faceArr = new FaceDetector.Face[1];
        int findFaces = faceDetector.findFaces(createBitmap, faceArr);
        createBitmap.recycle();
        boolean z4 = findFaces > 0 && faceArr[0] != null && faceArr[0].confidence() >= 0.3f;
        if (z4) {
            PointF pointF = new PointF();
            faceArr[0].getMidPoint(pointF);
            float f = i11 + pointF.x;
            float f2 = i12 + pointF.y;
            float f3 = f / i9;
            float f4 = f2 / i10;
            this.faceLocked = true;
            this.faceMiss = 0;
            this.faceHits++;
            if (this.camRotFixed < 0) {
                getSharedPreferences("mabu", 0).edit().putInt("rot", this.faceRot).apply();
            }
            this.lastX = f3;
            this.lastY = f4;
            int eyesDistance = (int) (faceArr[0].eyesDistance() * 5.0f);
            if (eyesDistance <= 96) {
                i4 = 96;
            } else {
                i4 = eyesDistance <= 128 ? 128 : eyesDistance <= 176 ? 176 : 0;
            }
            this.faceRoiS = i4;
            this.faceRoiX = (int) f;
            this.faceRoiY = (int) f2;
            eval("window.__mabuFace&&window.__mabuFace(1," + f3 + "," + f4 + ")");
        } else if (z3) {
            this.faceRoiS = 0;
        } else {
            this.faceMiss++;
            if (!this.faceLocked && z && this.faceMiss >= 10) {
                this.faceRot = (this.faceRot + 90) % 360;
                this.faceMiss = 0;
            }
        }
        return z4;
    }

    public void loadVosk() {
        InputStream inputStream;
        File downloadModel;
        File findOnStorage;
        File file = new File(getFilesDir(), "vosk-model-small-en-us-0.15");
        File file2 = new File(file, ".ready");
        while (!file2.exists()) {
            try {
                try {
                    inputStream = getAssets().open("vosk-model.zip");
                } catch (Throwable th) {
                    inputStream = null;
                }
                if (inputStream == null && (findOnStorage = findOnStorage("vosk-model", ".zip")) != null) {
                    inputStream = new FileInputStream(findOnStorage);
                }
                if (inputStream == null && (downloadModel = downloadModel()) != null) {
                    inputStream = new FileInputStream(downloadModel);
                }
                if (inputStream == null) {
                    Thread.sleep(30000L);
                } else {
                    this.voskStatus = "unpacking model (about a minute)";
                    deleteTree(file);
                    file.mkdirs();
                    ZipInputStream zipInputStream = new ZipInputStream(inputStream);
                    byte[] bArr = new byte[65536];
                    int i = 0;
                    while (true) {
                        ZipEntry nextEntry = zipInputStream.getNextEntry();
                        if (nextEntry == null) {
                            break;
                        }
                        String name = nextEntry.getName();
                        int indexOf = name.indexOf(47);
                        if (indexOf >= 0) {
                            name = name.substring(indexOf + 1);
                        }
                        if (name.length() != 0 && !name.contains("..")) {
                            File file3 = new File(file, name);
                            if (nextEntry.isDirectory()) {
                                file3.mkdirs();
                            } else {
                                file3.getParentFile().mkdirs();
                                FileOutputStream fileOutputStream = new FileOutputStream(file3);
                                while (true) {
                                    int read = zipInputStream.read(bArr);
                                    if (read <= 0) {
                                        break;
                                    } else {
                                        fileOutputStream.write(bArr, 0, read);
                                    }
                                }
                                fileOutputStream.close();
                                i++;
                            }
                        }
                    }
                    zipInputStream.close();
                    if (new File(file, "am/final.mdl").exists()) {
                        new FileOutputStream(file2).close();
                        new File(getCacheDir(), "vosk-model.zip").delete();
                    } else {
                        this.voskStatus = "that zip isn't a Vosk model (" + i + " files)";
                        deleteTree(file);
                        Thread.sleep(20000L);
                    }
                }
            } catch (Throwable th2) {
                this.voskModel = null;
                this.voskStatus = "failed: " + th2.getClass().getSimpleName() + (th2.getMessage() != null ? " " + th2.getMessage() : "");
                return;
            }
        }
        this.voskStatus = "loading model";
        long currentTimeMillis = System.currentTimeMillis();
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS);
        } catch (Throwable th3) {
        }
        this.voskModel = new Model(file.getAbsolutePath());
        this.voskStatus = "ready (loaded in " + (((System.currentTimeMillis() - currentTimeMillis) / 100) / 10.0f) + " s)";
    }

    // One-time download of the Vosk wake-word model (follows redirects by hand so it works on old Android).
    private File downloadModel() {
        File zip = new File(getCacheDir(), "vosk-model.zip");
        File part = new File(getCacheDir(), "vosk-model.zip.part");
        if (zip.exists() && zip.length() > 30000000) return zip;
        HttpURLConnection c = null;
        try {
            this.voskStatus = "downloading model over Wi-Fi (one time, about 40 MB)";
            URL url = new URL(MODEL_URL);
            for (int hop = 0; hop < 5; hop++) {
                c = (HttpURLConnection) url.openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", "MabuCompanion/1.0");
                int code = c.getResponseCode();
                String loc = c.getHeaderField("Location");
                if (code >= 300 && code < 400 && loc != null) {
                    URL next = new URL(url, loc);
                    c.disconnect();
                    c = null;
                    url = next;
                    continue;
                }
                if (code != 200) {
                    this.voskStatus = "model download failed (HTTP " + code + "), will retry - or send the zip by Bluetooth";
                    return null;
                }
                long total = c.getContentLength();
                InputStream in = c.getInputStream();
                FileOutputStream out = new FileOutputStream(part);
                byte[] buf = new byte[65536];
                long got = 0, lastPct = -1;
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    got += n;
                    long pct = total > 0 ? (100 * got) / total : -1;
                    if (pct != lastPct) {
                        this.voskStatus = "downloading model over Wi-Fi: " + (pct >= 0 ? pct + "%" : (got / 1048576) + " MB");
                        lastPct = pct;
                    }
                }
                out.close();
                in.close();
                if (got >= 30000000 && (total <= 0 || got == total)) {
                    part.renameTo(zip);
                    return zip;
                }
                part.delete();
                this.voskStatus = "model download incomplete, will retry";
                return null;
            }
            this.voskStatus = "model download failed (too many redirects), will retry";
            return null;
        } catch (Throwable t) {
            part.delete();
            this.voskStatus = "model download failed (" + t.getClass().getSimpleName() + "), will retry - or send the zip by Bluetooth";
            return null;
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
        }
    }


    private File findOnStorage(String str, String str2) {
        File externalStorageDirectory = Environment.getExternalStorageDirectory();
        String[] strArr = {"bluetooth", "Bluetooth", "Download", "Downloads", "download", ""};
        File file = null;
        for (int i = 0; i < strArr.length; i++) {
            File[] listFiles = (strArr[i].length() == 0 ? externalStorageDirectory : new File(externalStorageDirectory, strArr[i])).listFiles();
            if (listFiles != null) {
                for (int i2 = 0; i2 < listFiles.length; i2++) {
                    String lowerCase = listFiles[i2].getName().toLowerCase(Locale.US);
                    if (listFiles[i2].isFile() && lowerCase.startsWith(str) && lowerCase.endsWith(str2) && (file == null || listFiles[i2].lastModified() > file.lastModified())) {
                        file = listFiles[i2];
                    }
                }
            }
        }
        return file;
    }

    private void deleteTree(File file) {
        if (file != null && file.exists()) {
            File[] listFiles = file.listFiles();
            if (listFiles != null) {
                for (File file2 : listFiles) {
                    deleteTree(file2);
                }
            }
            file.delete();
        }
    }

    // On-device dictation with Vosk (kept for reference; the UI uses Groq/Google for dictation and Vosk only for the wake word).
    public void voskListen() {
        Recognizer rec = null;
        AudioRecord ar = null;
        try {
            rec = new Recognizer(this.voskModel, 16000.0f);
            int min = AudioRecord.getMinBufferSize(16000, 16, 2);
            int[] sources = {6, 1};                      // VOICE_RECOGNITION, then MIC
            for (int i = 0; i < sources.length && ar == null; i++) {
                try {
                    AudioRecord a = new AudioRecord(sources[i], 16000, 16, 2, Math.max(min, 16000));
                    if (a.getState() == 1) ar = a; else a.release();
                } catch (Throwable ignored) { }
            }
            if (ar == null) { voskFail(rec, "Could not open the microphone."); return; }
            noiseSuppress(ar);
            ar.startRecording();
            eval("window.__mabuListen&&window.__mabuListen(1)");
            short[] buf = new short[1600];
            String why = "tap", text = "", lastPartial = "";
            long start = System.currentTimeMillis(), partialAt = 0, peak = 0;
            int n;
            while (!this.voskStop && (n = ar.read(buf, 0, buf.length)) > 0) {
                for (int i = 0; i < n; i++) { int v = Math.abs((int) buf[i]); if (v > peak) peak = v; }
                if (rec.acceptWaveForm(buf, n)) {
                    String t = new JSONObject(rec.getResult()).optString("text", "").trim();
                    if (t.length() > 0) { why = "pause"; text = t; break; }
                } else {
                    String p = new JSONObject(rec.getPartialResult()).optString("partial", "").trim();
                    if (p.length() > 0 && !p.equals(lastPartial)) {
                        partialAt = System.currentTimeMillis();
                        eval("window.__mabuPartial&&window.__mabuPartial('" + jsEsc(p) + "')");
                        lastPartial = p;
                    }
                    if (p.length() > 0 && System.currentTimeMillis() - partialAt > 900) { why = "pause"; break; }
                }
                long el = System.currentTimeMillis() - start;
                if (lastPartial.length() == 0 && el > 7000) { why = "nothing heard"; break; }
                if (el > 15000) { why = "15 s limit"; break; }
            }
            try { ar.stop(); } catch (Throwable ignored) { }
            ar.release();
            ar = null;
            if (this.voskCancel) { rec.close(); this.voskRec = false; return; }
            if (peak < 8) { voskFail(rec, "The microphone is recording pure silence - it may be muted or disconnected."); return; }
            long t0 = System.currentTimeMillis();
            String heard = text.length() == 0 ? new JSONObject(rec.getFinalResult()).optString("text", "").trim() : text;
            rec.close();
            this.voskRec = false;
            eval("window.__mabuSttTime&&window.__mabuSttTime(" + ((int) Math.ceil((t0 - start) / 1000.0d)) + ",'" + why + "'," + (System.currentTimeMillis() - t0) + ")");
            eval("window.__mabuHeard&&window.__mabuHeard('" + jsEsc(heard) + "')");
        } catch (Throwable th) {
            if (ar != null) { try { ar.release(); } catch (Throwable ignored) { } }
            voskFail(rec, "On-device speech failed (" + th.getClass().getSimpleName() + (th.getMessage() != null ? ": " + th.getMessage() : "") + ").");
        }
    }


    private void voskFail(Recognizer recognizer, String str) {
        if (recognizer != null) {
            try {
                recognizer.close();
            } catch (Throwable th) {
            }
        }
        this.voskRec = false;
        sttFail(str);
    }

    private void groqTranscribe(byte[] bArr, int i, String str) throws Exception {
        String str2 = this.groqModel;
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        int length = bArr.length;
        byteArrayOutputStream.write(new byte[]{82, 73, 70, 70});
        le32(byteArrayOutputStream, length + 36);
        byteArrayOutputStream.write(new byte[]{87, 65, 86, 69, 102, 109, 116, 32});
        le32(byteArrayOutputStream, 16);
        le16(byteArrayOutputStream, 1);
        le16(byteArrayOutputStream, 1);
        le32(byteArrayOutputStream, i);
        le32(byteArrayOutputStream, i * 2);
        le16(byteArrayOutputStream, 2);
        le16(byteArrayOutputStream, 16);
        byteArrayOutputStream.write(new byte[]{100, 97, 116, 97});
        le32(byteArrayOutputStream, length);
        byteArrayOutputStream.write(bArr);
        String str3 = "----mabu" + System.currentTimeMillis();
        ByteArrayOutputStream byteArrayOutputStream2 = new ByteArrayOutputStream();
        String[][] strArr = {new String[]{"model", str2}, new String[]{"language", "en"}, new String[]{"response_format", "verbose_json"}, new String[]{"temperature", "0"}};
        for (int i2 = 0; i2 < strArr.length; i2++) {
            byteArrayOutputStream2.write(("--" + str3 + "\r\nContent-Disposition: form-data; name=\"" + strArr[i2][0] + "\"\r\n\r\n" + strArr[i2][1] + "\r\n").getBytes("UTF-8"));
        }
        byteArrayOutputStream2.write(("--" + str3 + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\n").getBytes("UTF-8"));
        byteArrayOutputStream2.write(byteArrayOutputStream.toByteArray());
        byteArrayOutputStream2.write(("\r\n--" + str3 + "--\r\n").getBytes("UTF-8"));
        long currentTimeMillis = System.currentTimeMillis();
        HttpURLConnection httpURLConnection = (HttpURLConnection) new URL("https://api.groq.com/openai/v1/audio/transcriptions").openConnection();
        httpURLConnection.setConnectTimeout(10000);
        httpURLConnection.setReadTimeout(20000);
        httpURLConnection.setRequestMethod("POST");
        httpURLConnection.setDoOutput(true);
        httpURLConnection.setRequestProperty("Authorization", "Bearer " + str);
        httpURLConnection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + str3);
        OutputStream outputStream = httpURLConnection.getOutputStream();
        outputStream.write(byteArrayOutputStream2.toByteArray());
        outputStream.close();
        int responseCode = httpURLConnection.getResponseCode();
        InputStream errorStream = responseCode >= 400 ? httpURLConnection.getErrorStream() : httpURLConnection.getInputStream();
        ByteArrayOutputStream byteArrayOutputStream3 = new ByteArrayOutputStream();
        if (errorStream != null) {
            byte[] bArr2 = new byte[4096];
            while (true) {
                int read = errorStream.read(bArr2);
                if (read == -1) {
                    break;
                } else {
                    byteArrayOutputStream3.write(bArr2, 0, read);
                }
            }
            errorStream.close();
        }
        String str4 = new String(byteArrayOutputStream3.toByteArray(), "UTF-8");
        if (responseCode >= 400) {
            String str5 = "";
            try {
                str5 = new JSONObject(str4).getJSONObject("error").getString("message");
            } catch (Throwable th) {
            }
            if (str5.length() > 180) {
                str5 = str5.substring(0, 180);
            }
            sttFail("Groq speech error " + responseCode + (str5.length() > 0 ? ": " + str5 : ""));
            return;
        }
        JSONObject jSONObject = new JSONObject(str4);
        String trim = jSONObject.optString("text", "").trim();
        JSONArray optJSONArray = jSONObject.optJSONArray("segments");
        if (optJSONArray != null && optJSONArray.length() > 0) {
            StringBuilder sb = new StringBuilder();
            double d = 0.0d;
            int i3 = 0;
            for (int i4 = 0; i4 < optJSONArray.length(); i4++) {
                JSONObject jSONObject2 = optJSONArray.getJSONObject(i4);
                double optDouble = jSONObject2.optDouble("no_speech_prob", 0.0d);
                double optDouble2 = jSONObject2.optDouble("avg_logprob", 0.0d);
                double optDouble3 = jSONObject2.optDouble("compression_ratio", 1.0d);
                if ((optDouble <= 0.8d || optDouble2 >= -0.6d) && optDouble2 >= -1.6d && optDouble3 <= 2.6d) {
                    d = Math.max(d, optDouble);
                    sb.append(jSONObject2.optString("text", "")).append(' ');
                } else {
                    i3++;
                }
            }
            trim = sb.toString().trim().replaceAll("\\s+", " ");
            if (i3 > 0) {
                eval("window.__mabuLog&&window.__mabuLog('stt','Groq: dropped " + i3 + " of " + optJSONArray.length() + " segments as not speech')");
            }
            if (trim.length() > 0 && isPhantom(trim) && (this.lastVoiced < 30 || d > 0.2d)) {
                trim = "";
            }
        } else if (isPhantom(trim) && this.lastVoiced < 30) {
            trim = "";
        }
        this.cloudRec = false;
        eval("window.__mabuSttTime&&window.__mabuSttTime(" + ((int) Math.ceil(bArr.length / (i * 2))) + ",'" + this.cloudWhy + "'," + (System.currentTimeMillis() - currentTimeMillis) + ",'Groq')");
        eval("window.__mabuHeard&&window.__mabuHeard('" + jsEsc(trim) + "')");
    }

    private static void le32(ByteArrayOutputStream byteArrayOutputStream, int i) {
        byteArrayOutputStream.write(i & 255);
        byteArrayOutputStream.write((i >> 8) & 255);
        byteArrayOutputStream.write((i >> 16) & 255);
        byteArrayOutputStream.write((i >> 24) & 255);
    }

    private static void le16(ByteArrayOutputStream byteArrayOutputStream, int i) {
        byteArrayOutputStream.write(i & 255);
        byteArrayOutputStream.write((i >> 8) & 255);
    }

    public void stopWakeNow() {
        this.wakeStop = true;
        synchronized (this.handLock) { if (this.handAr != null) return; }   // mid-handoff: the cloud recorder takes that mic over
        Thread thread = this.wakeThread;
        if (thread == null || thread == Thread.currentThread()) {
            return;
        }
        try {
            thread.join(800L);
        } catch (Throwable th) {
        }
    }

    // Wake word: Vosk with a tiny grammar (the wake phrases + [unk]). A match counts only if
    //   1) it's confident enough and has at most one unknown word around it,
    //   2) the room was quieter just before the name than during it (a call, not a word inside a sentence),
    //   3) the call itself is short.
    // Then it tells the page whether the person is already talking again, so the "yes?" can be skipped.
    private void wakeMiss(String why, double conf) {         // heard the name but a check rejected it: log why (no audio or words)
        long now = System.currentTimeMillis();
        if (now - this.wakeMissLog < 2500) return;
        this.wakeMissLog = now;
        eval("window.__mabuLog&&window.__mabuLog('wake','heard the name but skipped it: " + why + ", confidence " + Math.round(conf * 100) + "%')");
    }

    public void wakeListen(String grammar, String phrasesCsv) {
        Recognizer rec = null;
        AudioRecord ar = null;
        String[] phrases = phrasesCsv.toLowerCase(Locale.US).split(",");
        try {
            rec = new Recognizer(this.voskModel, 16000.0f, grammar);
            int min = AudioRecord.getMinBufferSize(16000, 16, 2);
            int[] sources = {6, 1};
            for (int i = 0; i < sources.length && ar == null; i++) {
                try {
                    AudioRecord a = new AudioRecord(sources[i], 16000, 16, 2, Math.max(min, 16000));
                    if (a.getState() == 1) ar = a; else a.release();
                } catch (Throwable ignored) { }
            }
            if (ar == null) {
                eval("window.__mabuWakeErr&&window.__mabuWakeErr('could not open the microphone')");
                return;
            }
            noiseSuppress(ar);
            ar.startRecording();
            short[] buf = new short[1600];            // 100 ms chunks
            short[] ring = new short[16000 * 20];     // the last 20 s of audio, so words after the name aren't lost
            long tot = 0;
            this.preRoll = null;
            rec.setWords(true);
            float[] lvl = new float[600];             // last 60 s of chunk levels (RMS)
            int chunk = 0, lastFinal = 0;
            boolean hit = false;
            while (!this.wakeStop) {
                int n = ar.read(buf, 0, buf.length);
                if (n <= 0) break;
                double sum = 0;
                for (int i = 0; i < n; i++) sum += buf[i] * buf[i];
                lvl[chunk % lvl.length] = (float) Math.sqrt(sum / n);
                chunk++;
                for (int i = 0; i < n; i++) ring[(int) ((tot + i) % ring.length)] = buf[i];
                tot += n;
                String rs;
                if (rec.acceptWaveForm(buf, n)) { rs = rec.getResult(); lastFinal = chunk; }
                else if (chunk - lastFinal >= 60) { rs = rec.getFinalResult(); lastFinal = chunk; }   // 6 s without a pause (TV, music): look at it anyway
                else continue;
                JSONObject res = new JSONObject(rs);
                JSONArray words = res.optJSONArray("result");
                if (words == null || words.length() == 0) continue;
                String text = res.optString("text", "");
                int unk = 0;
                double wStart = -1, wEnd = -1, conf = 0, callStart = -1;
                for (int w = 0; w < words.length(); w++) {
                    JSONObject o = words.getJSONObject(w);
                    String word = o.optString("word");
                    if ("[unk]".equals(word)) continue;
                    for (String p : phrases) {
                        String[] pw = p.trim().split("\\s+");
                        if (pw.length > 0 && pw[0].length() > 0 && word.equals(pw[0]) && wStart < 0) {
                            wStart = o.optDouble("start");
                            conf = o.optDouble("conf");
                        }
                        if (pw.length > 0 && word.equals(pw[pw.length - 1])) wEnd = o.optDouble("end");
                    }
                }
                // unknown words only count if they came right before the name (within 1.2 s, like "hey" or "okay");
                // earlier chatter in a long stretch, and the request after the name, don't
                for (int w = 0; w < words.length() && wStart >= 0; w++) {
                    JSONObject o = words.getJSONObject(w);
                    if (!"[unk]".equals(o.optString("word"))) continue;
                    double st = o.optDouble("start");
                    if (st < wStart && o.optDouble("end") > wStart - 1.2) { unk++; if (callStart < 0 || st < callStart) callStart = st; }
                }
                boolean said = false;
                for (String p : phrases) {
                    String t = p.trim();
                    if (t.length() > 0 && (" " + text + " ").contains(" " + t + " ")) said = true;
                }
                // 1) the phrase, confidently, with at most one unknown word before it ("hey")
                if (!said || wStart < 0) continue;
                if (unk > 1) { wakeMiss("other words right before the name (" + unk + ")", conf); continue; }
                if (conf < this.wakeConf) { wakeMiss("not sure it was the name", conf); continue; }
                int s0 = (int) Math.floor(wStart * 10);
                int s1 = Math.max(s0 + 1, (int) Math.ceil((wEnd > 0 ? wEnd : wStart + 0.4) * 10));
                // 2) quieter just before the name than during it
                if (s0 >= 6 && chunk - s0 < lvl.length - 10) {
                    double before = 0, during = 0;
                    int nb = 0, nd = 0;
                    for (int c = s0 - 6; c < s0 - 1; c++) { before += lvl[c % lvl.length]; nb++; }
                    for (int c = s0; c < s1 && c < chunk; c++) { during += lvl[c % lvl.length]; nd++; }
                    if (nb > 0 && nd > 0 && before / nb > (during / nd) * this.wakePause) { wakeMiss("room not quieter before the name", conf); continue; }
                }
                // 3) a wake call is short
                if (wEnd > 0 && wEnd - wStart > this.wakeMaxLen) { wakeMiss("call too long", conf); continue; }
                // 4) already talking again? compare the last few chunks with how loud the name itself was
                int e0 = Math.max(0, (int) Math.ceil((wEnd > 0 ? wEnd : wStart + 0.4) * 10));
                double dSum = 0;
                int dN = 0;
                for (int c = Math.max(0, s0); c < Math.min(e0, chunk); c++) { dSum += lvl[c % lvl.length]; dN++; }
                double dAvg = dN > 0 ? dSum / dN : 0;
                // (Vosk only finishes a phrase after a pause, so look at everything since the name, not just the last moment)
                int loud = 0;
                for (int c = Math.max(e0 + 1, chunk - lvl.length + 1); c < chunk; c++)
                    if (dAvg > 0 && lvl[c % lvl.length] > dAvg * 0.45 && lvl[c % lvl.length] > 300) loud++;
                this.wakeTalking = loud >= 1;
                // 5) keep what they said after the name: a little of the quiet before the call (so the next recording
                //    learns the room's noise level), then everything after the name. The name itself is left out.
                if (this.wakeTalking) {
                    long cs = (long) (((callStart >= 0 && callStart < wStart) ? callStart : wStart) * 16000) - 800;
                    long q0 = Math.max(0, cs - 6400), q1 = Math.max(0, cs);
                    long a0 = (long) ((wEnd > 0 ? wEnd : wStart + 0.4) * 16000) + 800;
                    long oldest = Math.max(0, tot - ring.length + 1);
                    q0 = Math.max(q0, oldest);
                    a0 = Math.max(a0, Math.max(oldest, tot - 16000L * 15));
                    int qn = (int) Math.max(0, q1 - q0), an = (int) Math.max(0, tot - a0);
                    if (an > 0) {
                        short[] pr = new short[qn + an];
                        for (int i = 0; i < qn; i++) pr[i] = ring[(int) ((q0 + i) % ring.length)];
                        for (int i = 0; i < an; i++) pr[qn + i] = ring[(int) ((a0 + i) % ring.length)];
                        this.preRoll = pr;
                        this.preRollAt = System.currentTimeMillis();
                        eval("window.__mabuLog&&window.__mabuLog('wake','kept " + (an / 1600) / 10.0 + " s said after the name')");
                    }
                }
                hit = true;
                break;
            }
            rec.close();
            rec = null;
            short[] pr = this.preRoll;
            if (hit && pr != null && !this.wakeStop) {
                // they kept talking: keep this mic running and hand it to the cloud recorder (no gap between the two)
                this.preRoll = null;
                AudioRecord mine = ar;
                ar = null;
                synchronized (this.handLock) {
                    this.handBuf = new short[pr.length + 16000 * 4];
                    System.arraycopy(pr, 0, this.handBuf, 0, pr.length);
                    this.handLen = pr.length;
                    this.handClaimed = false;
                    this.handDone = false;
                    this.handAr = mine;
                }
                eval("window.__mabuWake&&window.__mabuWake(1)");        // (wakeRun stays set until the handoff ends, so no second wake mic opens)
                long t0 = System.currentTimeMillis();
                short[] b = new short[320];
                while (System.currentTimeMillis() - t0 < 3000) {
                    int n = mine.read(b, 0, b.length);
                    if (n <= 0) break;
                    synchronized (this.handLock) {
                        if (this.handLen + n > this.handBuf.length) this.handBuf = java.util.Arrays.copyOf(this.handBuf, this.handBuf.length + 16000 * 2);
                        System.arraycopy(b, 0, this.handBuf, this.handLen, n);
                        this.handLen += n;
                        if (this.handClaimed) break;
                    }
                }
                boolean claimed;
                synchronized (this.handLock) {
                    claimed = this.handClaimed;
                    if (!claimed) { this.handAr = null; this.handBuf = null; }
                    this.handDone = true;
                    this.handLock.notifyAll();
                }
                if (!claimed) { try { mine.stop(); } catch (Throwable ignored) { } mine.release(); }
                return;
            }
            try { ar.stop(); } catch (Throwable ignored) { }
            ar.release();
            ar = null;
            this.wakeRun = false;
            if (hit && !this.wakeStop) eval("window.__mabuWake&&window.__mabuWake(" + (this.wakeTalking ? 1 : 0) + ")");
        } catch (Throwable th) {
            if (ar != null) { try { ar.release(); } catch (Throwable ignored) { } }
            if (rec != null) { try { rec.close(); } catch (Throwable ignored) { } }
            this.wakeRun = false;
            eval("window.__mabuWakeErr&&window.__mabuWakeErr('" + jsEsc(th.getClass().getSimpleName() + (th.getMessage() != null ? ": " + th.getMessage() : "")) + "')");
        } finally {
            this.wakeRun = false;
        }
    }

    private Object noiseSuppress(AudioRecord audioRecord) {
        NoiseSuppressor create;
        try {
            if (NoiseSuppressor.isAvailable() && (create = NoiseSuppressor.create(audioRecord.getAudioSessionId())) != null) {
                create.setEnabled(true);
                return create;
            }
        } catch (Throwable th) {
        }
        return null;
    }

    private static double voicing(short[] sArr) {
        int length = sArr.length;
        double d = 0.0d;
        int i = 40;
        while (i <= 228 && i < length - 60) {
            double d2 = 0.0d;
            double d3 = 0.0d;
            double d4 = 0.0d;
            for (int i2 = 0; i2 + i < length; i2++) {
                d2 += sArr[i2] * sArr[i2 + i];
                d3 += sArr[i2] * sArr[i2];
                d4 += sArr[i2 + i] * sArr[i2 + i];
            }
            double sqrt = d2 / Math.sqrt((d3 * d4) + 1.0E-9d);
            if (sqrt <= d) {
                sqrt = d;
            }
            i += 2;
            d = sqrt;
        }
        return d;
    }

    private byte[] louder(byte[] bArr) {
        int length = bArr.length / 2;
        if (length >= 1000) {
            int[] iArr = new int[33];
            for (int i = 0; i < length; i++) {
                int min = Math.min(32, Math.abs((int) ((short) ((bArr[i * 2] & 255) | (bArr[(i * 2) + 1] << 8)))) >> 10);
                iArr[min] = iArr[min] + 1;
            }
            int i2 = length / 1000;
            int i3 = 32;
            int i4 = 0;
            while (true) {
                if (i3 < 0) {
                    i3 = 32;
                    break;
                }
                i4 += iArr[i3];
                if (i4 > i2) {
                    break;
                }
                i3--;
            }
            double min2 = Math.min(8.0d, 16000.0d / Math.max(512.0d, (i3 + 1) * 1024.0d));
            if (min2 >= 1.25d) {
                byte[] bArr2 = new byte[bArr.length];
                for (int i5 = 0; i5 < length; i5++) {
                    int max = (int) Math.max(-32767L, Math.min(32767L, Math.round(((short) ((bArr[i5 * 2] & 255) | (bArr[(i5 * 2) + 1] << 8))) * min2)));
                    bArr2[i5 * 2] = (byte) (max & 255);
                    bArr2[(i5 * 2) + 1] = (byte) ((max >> 8) & 255);
                }
                eval("window.__mabuLog&&window.__mabuLog('stt','recording turned up " + String.format(Locale.US, "%.1f", Double.valueOf(min2)) + "x')");
                return bArr2;
            }
            return bArr;
        }
        return bArr;
    }

    private static boolean isPhantom(String str) {
        String trim = str.toLowerCase(Locale.US).replaceAll("[^a-z ]", " ").replaceAll("\\s+", " ").trim();
        if (trim.length() == 0) {
            return true;
        }
        for (int i = 0; i < PHANTOMS.length; i++) {
            if (trim.equals(PHANTOMS[i])) {
                return true;
            }
        }
        return false;
    }

    private void sttFail(String str) {
        this.cloudRec = false;
        eval("window.__mabuSttFail&&window.__mabuSttFail('" + jsEsc(str) + "')");
    }

    // the next frame for the cloud recorder: audio kept from right after the wake word first (if it's fresh), then the live mic
    private short[] prBuf = null;
    private int prPos = 0;
    private int readMic(AudioRecord ar, short[] out) {
        if (this.prBuf != null) {
            int n = Math.min(out.length, this.prBuf.length - this.prPos);
            if (n > 0) {
                System.arraycopy(this.prBuf, this.prPos, out, 0, n);
                this.prPos += n;
                if (n == out.length) return n;
                int m = ar.read(out, n, out.length - n);
                this.prBuf = null;
                return m > 0 ? n + m : n;
            }
            this.prBuf = null;
        }
        return ar.read(out, 0, out.length);
    }

    public void cloudListen(String str) {
        short[] pr = this.preRoll;
        this.preRoll = null;
        this.prBuf = (pr != null && System.currentTimeMillis() - this.preRollAt < 5000) ? pr : null;
        this.prPos = 0;
        AudioRecord handed = null;                     // take over the wake listener's mic, with everything it heard since the name
        synchronized (this.handLock) {
            if (this.handAr != null) {
                this.handClaimed = true;
                long w0 = System.currentTimeMillis();
                while (!this.handDone && System.currentTimeMillis() - w0 < 600) { try { this.handLock.wait(100); } catch (InterruptedException ignored) { } }
                if (this.handDone && this.handAr != null) {
                    handed = this.handAr;
                    this.prBuf = java.util.Arrays.copyOf(this.handBuf, this.handLen);
                    this.prPos = 0;
                    eval("window.__mabuLog&&window.__mabuLog('wake','mic handed over with " + (this.handLen / 1600) / 10.0 + " s already heard')");
                }
                this.handAr = null;
                this.handBuf = null;
            }
        }
        String str2;
        double d;
        int i;
        AudioRecord audioRecord;
        AudioRecord audioRecord2 = null;
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        boolean z = false;
        int i2 = 0;
        try {
            int minBufferSize = AudioRecord.getMinBufferSize(16000, 16, 2);
            if (handed != null) audioRecord2 = handed;
            if (minBufferSize > 0) {
                int[] iArr = {6, 1};
                int i3 = 0;
                while (i3 < iArr.length && audioRecord2 == null) {
                    try {
                        audioRecord = new AudioRecord(iArr[i3], 16000, 16, 2, Math.max(minBufferSize, 16000));
                        if (audioRecord.getState() != 1) {
                            audioRecord.release();
                            audioRecord = audioRecord2;
                        }
                    } catch (Throwable th) {
                        audioRecord = audioRecord2;
                    }
                    i3++;
                    audioRecord2 = audioRecord;
                }
                if (audioRecord2 != null) {
                    if (handed == null) noiseSuppress(audioRecord2);
                    audioRecord2.startRecording();
                    if (audioRecord2.getRecordingState() == 3) {
                        eval("window.__mabuListen&&window.__mabuListen(1)");
                        short[] sArr = new short[320];
                        short[] sArr2 = new short[640];
                        double d2 = 0.0d;
                        int i4 = 0;
                        int i5 = 0;
                        int i6 = -1;
                        int i7 = 0;
                        double d3 = 0.0d;
                        long j = 0;
                        int i8 = 0;
                        while (true) {
                            if (this.cloudStop) {
                                str2 = "tap";
                                d = d3;
                                break;
                            }
                            int read = readMic(audioRecord2, sArr);
                            if (read <= 0) {
                                str2 = "tap";
                                d = d3;
                                break;
                            }
                            double d4 = 0.0d;
                            for (int i9 = 0; i9 < read; i9++) {
                                d4 += sArr[i9] * sArr[i9];
                                int abs = Math.abs((int) sArr[i9]);
                                if (abs > j) {
                                    j = abs;
                                }
                            }
                            double sqrt = Math.sqrt(d4 / read);
                            int i10 = i4 + 1;
                            if (d2 <= 0.0d) {
                                d2 = sqrt;
                            } else if (sqrt < d2) {
                                d2 = (0.3d * sqrt) + (0.7d * d2);
                            } else if (sqrt < 3.0d * d2) {
                                d2 += (sqrt - d2) * 0.01d;
                            }
                            double max = Math.max(80.0d, Math.min(d2, 2000.0d));
                            System.arraycopy(sArr2, read, sArr2, 0, sArr2.length - read);
                            System.arraycopy(sArr, 0, sArr2, sArr2.length - read, read);
                            boolean z2 = i10 > 2 && sqrt > Math.max(1.5d * max, 250.0d) && voicing(sArr2) > 0.5d;
                            boolean z3 = i10 > 10 && sqrt > Math.max(1.8d * max, 400.0d);
                            if (z2 && z3) {
                                i5++;
                                i2++;
                                if (i5 >= 8) {
                                    z = true;
                                }
                            }
                            if (z2 && z3) {
                                if (d3 == 0.0d || sqrt > 0.4d * d3) {
                                    d3 = d3 == 0.0d ? sqrt : (0.95d * d3) + (0.05d * sqrt);
                                } else {
                                    d3 *= 0.995d;
                                }
                            }
                            if (z && z2 && sqrt > 0.3d * d3) {
                                i7 = i10;
                            }
                            if (z2) {
                                i = 0;
                            } else {
                                int i11 = i8 + 1;
                                if (z || i11 <= 10) {
                                    i = i11;
                                } else {
                                    i = i11;
                                    i5 = 0;
                                }
                            }
                            byte[] bArr = new byte[read * 2];
                            for (int i12 = 0; i12 < read; i12++) {
                                bArr[i12 * 2] = (byte) (sArr[i12] & 255);
                                bArr[(i12 * 2) + 1] = (byte) ((sArr[i12] >> 8) & 255);
                            }
                            byteArrayOutputStream.write(bArr, 0, bArr.length);
                            int min = (int) Math.min(9.0d, sqrt / 300.0d);
                            if (i10 % 5 != 0 || min == i6) {
                                min = i6;
                            } else {
                                eval("window.__mabuLevel&&window.__mabuLevel(" + min + ")");
                            }
                            if (z && i >= this.endPauseFrames) {
                                str2 = "pause";
                                d = d3;
                                i4 = i10;
                                break;
                            }
                            if (z && i10 - i7 >= this.endPauseFrames + 25) {
                                str2 = "quiet vs your voice";
                                d = d3;
                                i4 = i10;
                                break;
                            } else if (!z && i10 >= this.noSpeechFrames) {
                                str2 = "nothing heard";
                                d = d3;
                                i4 = i10;
                                break;
                            } else if (i10 >= 1250) {
                                str2 = "25 s limit";
                                d = d3;
                                i4 = i10;
                                break;
                            } else {
                                i6 = min;
                                i8 = i;
                                i4 = i10;
                            }
                        }
                        try {
                            audioRecord2.stop();
                        } catch (Throwable th2) {
                        }
                        audioRecord2.release();
                        audioRecord2 = null;
                        if (this.cloudCancel) {
                            this.cloudRec = false;
                            return;
                        }
                        if (j >= 8) {
                            if ((z && i2 >= 15) || this.cloudStop) {
                                this.lastVoiced = i2;
                                eval("window.__mabuLog&&window.__mabuLog('listen','levels: room " + Math.round(d2) + ", your voice " + Math.round(d) + ", voice frames " + i2 + " of " + i4 + ", ended by " + jsEsc(str2) + "')");
                                this.cloudWhy = str2;
                                eval("window.__mabuListen&&window.__mabuListen(2)");
                                if ("groq".equals(this.cloudEngine)) {
                                    byte[] louder = louder(byteArrayOutputStream.toByteArray());
                                    int i13 = 0;
                                    while (true) {
                                        int i14 = i13;
                                        try {
                                            groqTranscribe(louder, 16000, str);
                                            return;
                                        } catch (IOException e) {
                                            if (i14 >= 2 || this.cloudCancel) {
                                                throw e;
                                            }
                                            eval("window.__mabuNetRetry&&window.__mabuNetRetry('" + jsEsc(e.getClass().getSimpleName()) + "'," + (i14 + 1) + ")");
                                            try {
                                                Thread.sleep(i14 == 0 ? 1000L : 2500L);
                                                i13 = i14 + 1;
                                            } catch (InterruptedException e2) {
                                                return;
                                            }
                                        }
                                    }
                                }
                                JSONObject jSONObject = new JSONObject();
                                jSONObject.put("encoding", "LINEAR16");
                                jSONObject.put("sampleRateHertz", 16000);
                                jSONObject.put("languageCode", "en-US");
                                jSONObject.put("enableAutomaticPunctuation", true);
                                JSONObject jSONObject2 = new JSONObject();
                                jSONObject2.put("content", Base64.encodeToString(louder(byteArrayOutputStream.toByteArray()), 2));
                                JSONObject jSONObject3 = new JSONObject();
                                jSONObject3.put("config", jSONObject);
                                jSONObject3.put("audio", jSONObject2);
                                byte[] bytes = jSONObject3.toString().getBytes("UTF-8");
                                long currentTimeMillis = System.currentTimeMillis();
                                HttpURLConnection httpURLConnection = (HttpURLConnection) new URL("https://speech.googleapis.com/v1/speech:recognize?key=" + URLEncoder.encode(str, "UTF-8")).openConnection();
                                httpURLConnection.setConnectTimeout(10000);
                                httpURLConnection.setReadTimeout(20000);
                                httpURLConnection.setRequestMethod("POST");
                                httpURLConnection.setDoOutput(true);
                                httpURLConnection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                                OutputStream outputStream = httpURLConnection.getOutputStream();
                                outputStream.write(bytes);
                                outputStream.close();
                                int responseCode = httpURLConnection.getResponseCode();
                                InputStream errorStream = responseCode >= 400 ? httpURLConnection.getErrorStream() : httpURLConnection.getInputStream();
                                ByteArrayOutputStream byteArrayOutputStream2 = new ByteArrayOutputStream();
                                if (errorStream != null) {
                                    byte[] bArr2 = new byte[4096];
                                    while (true) {
                                        int read2 = errorStream.read(bArr2);
                                        if (read2 == -1) {
                                            break;
                                        } else {
                                            byteArrayOutputStream2.write(bArr2, 0, read2);
                                        }
                                    }
                                    errorStream.close();
                                }
                                String str3 = new String(byteArrayOutputStream2.toByteArray(), "UTF-8");
                                if (responseCode >= 400) {
                                    String str4 = "";
                                    try {
                                        str4 = new JSONObject(str3).getJSONObject("error").getString("message");
                                    } catch (Throwable th3) {
                                    }
                                    if (str4.length() > 180) {
                                        str4 = str4.substring(0, 180);
                                    }
                                    sttFail("Google speech error " + responseCode + (str4.length() > 0 ? ": " + str4 : ""));
                                    return;
                                }
                                StringBuilder sb = new StringBuilder();
                                JSONArray optJSONArray = new JSONObject(str3).optJSONArray("results");
                                if (optJSONArray != null) {
                                    for (int i15 = 0; i15 < optJSONArray.length(); i15++) {
                                        JSONArray optJSONArray2 = optJSONArray.getJSONObject(i15).optJSONArray("alternatives");
                                        if (optJSONArray2 != null && optJSONArray2.length() > 0) {
                                            sb.append(optJSONArray2.getJSONObject(0).optString("transcript", "")).append(' ');
                                        }
                                    }
                                }
                                this.cloudRec = false;
                                eval("window.__mabuSttUsed&&window.__mabuSttUsed(" + ((int) Math.ceil(byteArrayOutputStream.size() / 32000.0d)) + ",'" + str2 + "'," + (System.currentTimeMillis() - currentTimeMillis) + ")");
                                eval("window.__mabuHeard&&window.__mabuHeard('" + jsEsc(sb.toString().trim()) + "')");
                                return;
                            }
                            this.cloudRec = false;
                            eval("window.__mabuHeard&&window.__mabuHeard('')");
                            return;
                        }
                        sttFail("The microphone is recording pure silence - it may be muted or disconnected.");
                        return;
                    }
                    sttFail("The microphone is busy or blocked.");
                    return;
                }
                sttFail("Could not open the microphone.");
                return;
            }
            sttFail("The microphone does not support 16 kHz recording.");
        } catch (Throwable th4) {
            if (audioRecord2 != null) {
                try {
                    audioRecord2.release();
                } catch (Throwable th5) {
                }
            }
            sttFail("Speech recognition failed (" + th4.getClass().getSimpleName() + (th4.getMessage() != null ? ": " + th4.getMessage() : "") + ").");
        }
    }

    private class LocalServer extends Thread {
        private volatile boolean run = true;
        private ServerSocket ss;

        LocalServer() throws IOException {
            int[] iArr = {47321, 47322, 47323};
            for (int i = 0; i < iArr.length && this.ss == null; i++) {
                try {
                    this.ss = new ServerSocket(iArr[i], 4, InetAddress.getByName("127.0.0.1"));
                } catch (IOException e) {
                    this.ss = null;
                }
            }
            if (this.ss == null) {
                this.ss = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            }
        }

        int getPort() {
            if (this.ss != null) {
                return this.ss.getLocalPort();
            }
            return 0;
        }

        @Override
        public void run() {
            while (this.run) {
                try {
                    final Socket accept = this.ss.accept();
                    Thread thread = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            LocalServer.this.serve(accept);
                        }
                    });
                    thread.setDaemon(true);
                    thread.start();
                } catch (IOException e) {
                    return;
                }
            }
        }

        public void serve(Socket socket) {
            byte[] byteArray;
            int length;
            try {
                InputStream inputStream = socket.getInputStream();
                ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                int i = 0;
                while (true) {
                    int read = inputStream.read();
                    if (read == -1) {
                        break;
                    }
                    byteArrayOutputStream.write(read);
                    i++;
                    if (i > 8192 || ((length = (byteArray = byteArrayOutputStream.toByteArray()).length) >= 4 && byteArray[length - 4] == 13 && byteArray[length - 3] == 10 && byteArray[length - 2] == 13 && byteArray[length - 1] == 10)) {
                        break;
                    }
                }
                String str = new String(byteArrayOutputStream.toByteArray(), "UTF-8");
                OutputStream outputStream = socket.getOutputStream();
                if (!str.startsWith("GET /favicon")) {
                    byte[] bArr = MainActivity.this.htmlBytes;
                    outputStream.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + bArr.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                    outputStream.write(bArr);
                } else {
                    outputStream.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
                }
                outputStream.flush();
                try {
                    socket.close();
                } catch (IOException e) {
                }
            } catch (IOException e2) {
                try {
                    socket.close();
                } catch (IOException e3) {
                }
            } catch (Throwable th) {
                try {
                    socket.close();
                } catch (IOException e4) {
                }
                throw th;
            }
        }

        void stopServer() {
            this.run = false;
            try {
                if (this.ss != null) {
                    this.ss.close();
                }
            } catch (IOException e) {
            }
        }
    }
}
