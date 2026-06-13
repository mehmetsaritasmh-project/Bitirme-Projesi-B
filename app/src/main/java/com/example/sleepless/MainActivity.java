package com.example.sleepless;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Vibrator;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.view.PreviewView;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.toolbox.StringRequest;
import com.android.volley.toolbox.Volley;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private PreviewView previewView;
    private TextView tvEar, tvPerclos, tvHeadShift, tvYawn, tvAlarmReason;

    // Giriş yapan kullanıcının adını tutacak değişken
    private String currentUsername = "bilinmeyen_kullanici";

    private ExecutorService cameraExecutor;
    private FaceLandmarker faceLandmarker;
    private final String LOG_URL = "https://jujitsu-domain-onset.ngrok-free.dev/api/driver/log";
    private RequestQueue requestQueue;
    // Volley API Değişkenleri
    // TODO: ngrok'tan aldığın güncel backend adresini buraya yapıştır!

    // Python Kodundaki Nokta İndisleri (MediaPipe Standart)
    private final int[] LEFT_EYE = {33, 160, 158, 133, 153, 144};
    private final int[] RIGHT_EYE = {362, 385, 387, 263, 373, 380};
    private final int[] MOUTH = {13, 14, 78, 308};

    // Python Eşik Değerleri (Sınırlar) - DAHA AZ HASSAS YAPILANDIRMA
    private final double EYE_THRESHOLD = 0.15;
    private final double EYE_TIME_LIMIT = 3000;
    private final int HEAD_LVL3 = 180;
    private final int HEAD_SIDE_LIMIT = 120;
    private final double HEAD_SIDE_TIME_LIMIT = 4000;

    // Algoritma Değişkenleri ve Buffer Yapıları
    private Long eyeClosedStart = null;
    private Long headSideStart = null;
    private Float noseRefY = null;
    private long startTime;

    private final ArrayDeque<long[]> perclosBuffer = new ArrayDeque<>();
    private final ArrayDeque<Long> yawnTimes = new ArrayDeque<>();
    private boolean yawning = false;

    private Vibrator vibrator;
    private MediaPlayer mediaPlayer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        previewView = findViewById(R.id.previewView);
        tvEar = findViewById(R.id.tvEar);
        tvPerclos = findViewById(R.id.tvPerclos);
        tvHeadShift = findViewById(R.id.tvHeadShift);
        tvYawn = findViewById(R.id.tvYawn);
        tvAlarmReason = findViewById(R.id.tvAlarmReason);

        // Volley Kuyruğunu Başlatıyoruz
        requestQueue = Volley.newRequestQueue(this);

        // LoginActivity'den gönderilen kullanıcı adını alıyoruz
        if (getIntent() != null && getIntent().hasExtra("LOGGED_IN_USER")) {
            currentUsername = getIntent().getStringExtra("LOGGED_IN_USER");
        }

        startTime = System.currentTimeMillis();
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        // Alarm Sesini Başlatma Ayarı (res/raw/alarm_sound.mp3)
        mediaPlayer = MediaPlayer.create(this, R.raw.alarm_sound);
        if (mediaPlayer != null) {
            mediaPlayer.setLooping(true);
        }

        cameraExecutor = Executors.newSingleThreadExecutor();

        setupMediaPipe();

        if (allPermissionsGranted()) {
            startCamera();
        } else {
            ActivityCompat.requestPermissions(this, new String[]{android.Manifest.permission.CAMERA}, 101);
        }
    }

    private void setupMediaPipe() {
        try {
            FaceLandmarker.FaceLandmarkerOptions options = FaceLandmarker.FaceLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setResultListener(this::processDetectionResult)
                    .build();

            faceLandmarker = FaceLandmarker.createFromOptions(this, options);
        } catch (Exception e) {
            Toast.makeText(this, "Yapay zeka modeli yüklenemedi! assets klasörünü kontrol et.", Toast.LENGTH_LONG).show();
        }
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                ImageAnalysis imageAnalysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();

                imageAnalysis.setAnalyzer(cameraExecutor, imageProxy -> {
                    if (faceLandmarker != null) {
                        try {
                            MPImage mpImage = new BitmapImageBuilder(imageProxy.toBitmap()).build();
                            long timestampMs = imageProxy.getImageInfo().getTimestamp() / 1_000_000;

                            faceLandmarker.detectAsync(mpImage, timestampMs);
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                    imageProxy.close();
                });

                CameraSelector cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA;
                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis);

            } catch (ExecutionException | InterruptedException e) {
                e.printStackTrace();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    @SuppressLint("DefaultLocale")
    private void processDetectionResult(FaceLandmarkerResult result, MPImage mpImage) {
        if (result.faceLandmarks().isEmpty()) {
            runOnUiThread(() -> triggerAlarm("KADRAJDA YÜZ YOK!", 3));
            return;
        }

        List<NormalizedLandmark> landmarks = result.faceLandmarks().get(0);
        long now = System.currentTimeMillis();
        List<String> reasons = new ArrayList<>();
        int alarmLevel = 0;

        // 1. EAR (Göz Oranı) Hesaplama
        double leftEar = calculateEAR(landmarks, LEFT_EYE);
        double rightEar = calculateEAR(landmarks, RIGHT_EYE);
        double ear = (leftEar + rightEar) / 2.0;

        boolean eyeClosed = ear < EYE_THRESHOLD;

        // PERCLOS Buffer Güncelleme (Son 60 saniye)
        perclosBuffer.addLast(new long[]{now, eyeClosed ? 1 : 0});
        while (!perclosBuffer.isEmpty() && now - perclosBuffer.peekFirst()[0] > 60000) {
            perclosBuffer.pollFirst();
        }

        // PERCLOS Oranı Hesaplama
        double closedFrames = 0;
        for (long[] f : perclosBuffer) {
            closedFrames += f[1];
        }
        double perclos = perclosBuffer.isEmpty() ? 0 : closedFrames / perclosBuffer.size();

        // Göz Kapanma Süresi Kontrolü
        if (eyeClosed) {
            if (eyeClosedStart == null) eyeClosedStart = now;
            if (now - eyeClosedStart > EYE_TIME_LIMIT) {
                alarmLevel = Math.max(alarmLevel, 3);
                reasons.add("GÖZLER KAPALI UYUMA!");
            }
        } else {
            eyeClosedStart = null;
        }

        // Yorgunluk Limiti
        if (perclos > 0.60) {
            alarmLevel = Math.max(alarmLevel, 2);
            reasons.add("YORGUNLUK TESPİTİ (PERCLOS)");
        }

        // 2. Head Shift (Kafa Düşmesi)
        float noseY = landmarks.get(1).y() * previewView.getHeight();
        if (noseRefY == null && (now - startTime) > 2000) {
            noseRefY = noseY;
        }
        float headShift = noseRefY != null ? (noseY - noseRefY) : 0;

        if (Math.abs(headShift) > HEAD_LVL3) {
            alarmLevel = Math.max(alarmLevel, 3);
            reasons.add("KAFA AŞIRI DÜŞTÜ");
        }

        // 3. Kafa Yanlara Çevrildi mi? (Dikkat Dağınıklığı)
        float noseX = landmarks.get(1).x() * previewView.getWidth();
        float midX = previewView.getWidth() / 2f;
        if (noseX < (midX - HEAD_SIDE_LIMIT) || noseX > (midX + HEAD_SIDE_LIMIT)) {
            if (headSideStart == null) headSideStart = now;
            if (now - headSideStart > HEAD_SIDE_TIME_LIMIT) {
                alarmLevel = Math.max(alarmLevel, 2);
                reasons.add("DİKKAT YOLA BAKMIYOR");
            }
        } else {
            headSideStart = null;
        }

        // 4. Esneme Algılama (MAR)
        double mar = calculateMAR(landmarks, MOUTH);
        if (mar > 0.75) {
            if (!yawning) {
                yawnTimes.addLast(now);
                yawning = true;
            }
        } else {
            yawning = false;
        }

        // Son 1 dakikadaki esnemeleri say
        while (!yawnTimes.isEmpty() && now - yawnTimes.peekFirst() > 60000) {
            yawnTimes.pollFirst();
        }

        if (yawnTimes.size() > 2) {
            alarmLevel = Math.max(alarmLevel, 1);
            reasons.add("SÜREKLİ ESNEME");
        }

        // Arayüzü ve Alarmları Güncelle
        final int finalAlarmLevel = alarmLevel;
        final double finalEar = ear;
        final double finalPerclos = perclos;
        final float finalHeadShift = headShift;

        runOnUiThread(() -> {
            tvEar.setText(String.format("EAR: %.2f", finalEar));
            tvPerclos.setText(String.format("PERCLOS: %%%d", (int) (finalPerclos * 100)));
            tvHeadShift.setText(String.format("HEAD SHIFT: %d px", (int) finalHeadShift));
            tvYawn.setText("YAWN (1dk): " + yawnTimes.size());

            if (finalAlarmLevel > 0 && !reasons.isEmpty()) {
                triggerAlarm(android.text.TextUtils.join("\n", reasons), finalAlarmLevel);
            } else {
                tvAlarmReason.setVisibility(View.INVISIBLE);
                if (mediaPlayer != null && mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                    mediaPlayer.seekTo(0);
                }
            }
        });
    }

    private double dist(NormalizedLandmark p1, NormalizedLandmark p2) {
        return Math.hypot(p1.x() - p2.x(), p1.y() - p2.y());
    }

    private double calculateEAR(List<NormalizedLandmark> landmarks, int[] eye) {
        double v1 = dist(landmarks.get(eye[1]), landmarks.get(eye[5]));
        double v2 = dist(landmarks.get(eye[2]), landmarks.get(eye[4]));
        double h = dist(landmarks.get(eye[0]), landmarks.get(eye[3]));
        return (v1 + v2) / (2.0 * h);
    }

    private double calculateMAR(List<NormalizedLandmark> landmarks, int[] mouth) {
        double v = dist(landmarks.get(mouth[0]), landmarks.get(mouth[1]));
        double h = dist(landmarks.get(mouth[2]), landmarks.get(mouth[3]));
        return h != 0 ? (v / h) : 0;
    }

    // Sürücü Tehlike Logunu Asenkron Olarak Python API'sine Post Eden Yeni Metot
    private void sendDriverLog(String username, String event) {
        JSONObject jsonBody = new JSONObject();
        try {
            jsonBody.put("username", username);
            jsonBody.put("event", event);
        } catch (JSONException e) {
            Log.e("SLEEPLESS_API", "JSON Oluşturma Hatası", e);
        }
        final String requestBody = jsonBody.toString();

        StringRequest stringRequest = new StringRequest(Request.Method.POST, LOG_URL,
                response -> Log.d("SLEEPLESS_API", "Log başarıyla backend'e uçtu: " + response),
                error -> Log.e("SLEEPLESS_API", "Log gönderme hatası: " + error.toString())) {
            @Override
            public String getBodyContentType() {
                return "application/json; charset=utf-8";
            }

            @Override
            public byte[] getBody() {
                return requestBody.getBytes(StandardCharsets.UTF_8);
            }

            // NGROK UYARI EKRANINI BYPASS EDEN KRİTİK ADIM:
            @Override
            public java.util.Map<String, String> getHeaders() {
                java.util.Map<String, String> params = new java.util.HashMap<>();
                params.put("ngrok-skip-browser-warning", "true");
                return params;
            }
        };

        requestQueue.add(stringRequest);
    }

    @SuppressLint("MissingPermission")
    private void triggerAlarm(String rawReason, int level) {
        tvAlarmReason.setVisibility(View.VISIBLE);
        tvAlarmReason.setText(rawReason);

        // LogManager silindi, yeni Volley asenkron API metodumuz çağrılıyor
        sendDriverLog(currentUsername, rawReason);

        if (level >= 2) {
            if (mediaPlayer != null && !mediaPlayer.isPlaying()) {
                mediaPlayer.start();
            }

            if (level == 2) {
                vibrator.vibrate(new long[]{0, 200, 200, 200}, -1);
            } else {
                vibrator.vibrate(500);
            }
        }
    }

    private boolean allPermissionsGranted() {
        return ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 101 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            Toast.makeText(this, "Kamera izni olmadan sistem çalışamaz!", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cameraExecutor.shutdown();
        if (faceLandmarker != null) {
            faceLandmarker.close();
        }
        if (mediaPlayer != null) {
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }
}