package com.example.sleepless;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.util.Log;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.toolbox.StringRequest;
import com.android.volley.toolbox.Volley;
import org.json.JSONObject;
import java.util.Collections;

public class DrivingActivity extends AppCompatActivity {

    private TextureView textureViewCamera;
    private TextView tvLiveStatusHeader, tvAlertTitle, tvEyeStatus, tvYawnStatus, tvRiskStatus, tvHeadStatus, tvGazeStatus, tvPerclosStatus;
    private LinearLayout liveTelemetryCard;

    // Kamera Değişkenleri
    private String cameraId;
    private CameraDevice cameraDevice;
    private CameraCaptureSession cameraCaptureSessions;
    private CaptureRequest.Builder captureRequestBuilder;
    private Size previewSize;

    // Ağ ve Alarm Değişkenleri
    private Handler pollingHandler;
    private Runnable pollingRunnable;
    private RequestQueue queue;
    private Vibrator vibrator;
    private Ringtone alarmRingtone;

    // Python API URL'i (Orijinal Kodundaki Ngrok Bağlantısı)
    private final String STATUS_URL = "https://jujitsu-domain-onset.ngrok-free.dev/api/auth/live-status";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_driving);

        // UI Elemanları bağlama
        textureViewCamera = findViewById(R.id.textureViewCamera);
        tvLiveStatusHeader = findViewById(R.id.tvLiveStatusHeader);
        tvAlertTitle = findViewById(R.id.tvAlertTitle);
        tvEyeStatus = findViewById(R.id.tvEyeStatus);
        tvYawnStatus = findViewById(R.id.tvYawnStatus);
        tvHeadStatus = findViewById(R.id.tvHeadStatus);
        tvGazeStatus = findViewById(R.id.tvGazeStatus);
        tvPerclosStatus = findViewById(R.id.tvPerclosStatus);
        tvRiskStatus = findViewById(R.id.tvRiskStatus);
        liveTelemetryCard = findViewById(R.id.liveTelemetryCard);
        Button btnEndDrive = findViewById(R.id.btnEndDrive);

        queue = Volley.newRequestQueue(this);
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        Uri alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (alarmUri == null) alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        alarmRingtone = RingtoneManager.getRingtone(getApplicationContext(), alarmUri);

        textureViewCamera.setSurfaceTextureListener(textureListener);

        btnEndDrive.setOnClickListener(v -> finish());

        // FastAPI Canlı Veri Döngüsü (1.5 saniyede bir tetiklenir)
        pollingHandler = new Handler(Looper.getMainLooper());
        pollingRunnable = new Runnable() {
            @Override
            public void run() {
                checkServerStatus();
                pollingHandler.postDelayed(this, 1500);
            }
        };
        pollingHandler.postDelayed(pollingRunnable, 1500);
    }

    private void checkServerStatus() {
        StringRequest stringRequest = new StringRequest(Request.Method.GET, STATUS_URL,
                response -> {
                    try {
                        String utf8Response = new String(response.getBytes("ISO-8859-1"), "UTF-8");
                        JSONObject json = new JSONObject(utf8Response);

                        // Python'daki Orijinal Koddan Gelen Metrikler
                        String eye = json.optString("eye_status", "AÇIK");
                        String yawn = json.optString("yawn_status", "Negatif");
                        String head = json.optString("head_status", "Normal");
                        String gaze = json.optString("gaze_status", "Normal");
                        int perclos = json.optInt("perclos_percentage", 0);
                        int risk = json.optInt("risk_percentage", 0);
                        boolean isAlert = json.optBoolean("is_alert", false);

                        // Arayüzü Gelen Gerçek Verilerle Güncelliyoruz
                        tvEyeStatus.setText("• Göz: " + eye);
                        tvYawnStatus.setText("• Esneme: " + yawn);
                        tvHeadStatus.setText("• Kafa: " + head);
                        tvGazeStatus.setText("• Bakış: " + gaze);
                        tvPerclosStatus.setText("• PERCLOS: %" + perclos);
                        tvRiskStatus.setText("• Risk: %" + risk);

                        // Herhangi bir bok olduğunda kıpkırmızı yap ve titret
                        if (isAlert || risk > 50 || !eye.equals("AÇIK") || !head.equals("Normal") || !gaze.equals("Normal")) {
                            updateUItoAlertMode(risk, head);
                        } else {
                            updateUItoSafeMode(risk);
                        }

                    } catch (Exception e) {
                        Log.e("LIVE_STATUS_ERR", e.getMessage());
                    }
                },
                error -> Log.e("VOLLEY_LIVE_ERR", error.toString())) {
            @Override
            public java.util.Map<String, String> getHeaders() {
                java.util.Map<String, String> params = new java.util.HashMap<>();
                params.put("ngrok-skip-browser-warning", "true");
                return params;
            }
        };
        queue.add(stringRequest);
    }

    private void updateUItoAlertMode(int risk, String headStatus) {
        tvLiveStatusHeader.setText("⚠️ TEHLİKE: DİKKAT!");
        tvLiveStatusHeader.setTextColor(Color.parseColor("#FF3366"));
        tvAlertTitle.setText("🚨 YAPAY ZEKA İHLAL TESPİT ETTİ!");
        tvAlertTitle.setTextColor(Color.parseColor("#FF3366"));
        liveTelemetryCard.setBackgroundColor(Color.parseColor("#3D1422"));
        tvRiskStatus.setTextColor(Color.parseColor("#FF3366"));

        // Hangi metrik hatalıysa onu da kırmızı yap (Örnek: Kafa)
        if (!headStatus.equals("Normal")) tvHeadStatus.setTextColor(Color.parseColor("#FF3366"));

        // Titreşim
        if (vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(800, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(800);
            }
        }
        // Alarm Sesi
        if (alarmRingtone != null && !alarmRingtone.isPlaying()) {
            alarmRingtone.play();
        }
    }

    private void updateUItoSafeMode(int risk) {
        tvLiveStatusHeader.setText("● CANLI YAPAY ZEKA ANALİZİ");
        tvLiveStatusHeader.setTextColor(Color.parseColor("#00FF66"));
        tvAlertTitle.setText("SÜRÜCÜ METRİKLERİ");
        tvAlertTitle.setTextColor(Color.parseColor("#FF7A00"));
        liveTelemetryCard.setBackgroundColor(Color.parseColor("#251F35"));
        tvRiskStatus.setTextColor(Color.parseColor("#00FF66"));

        // Tüm metrik renklerini normale döndür
        tvEyeStatus.setTextColor(Color.WHITE);
        tvHeadStatus.setTextColor(Color.WHITE);
        tvYawnStatus.setTextColor(Color.WHITE);
        tvGazeStatus.setTextColor(Color.WHITE);
        tvPerclosStatus.setTextColor(Color.WHITE);

        if (alarmRingtone != null && alarmRingtone.isPlaying()) {
            alarmRingtone.stop();
        }
    }

    // --- KAMERA MOTORU ---
    private final TextureView.SurfaceTextureListener textureListener = new TextureView.SurfaceTextureListener() {
        @Override
        public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
            openFrontCamera();
        }
        @Override public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {}
        @Override public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) { return false; }
        @Override public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {}
    };

    private void openFrontCamera() {
        CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        try {
            for (String id : manager.getCameraIdList()) {
                Integer facing = manager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT) {
                    cameraId = id;
                    StreamConfigurationMap map = manager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                    if (map != null) {
                        Size[] choices = map.getOutputSizes(SurfaceTexture.class);
                        previewSize = choices[0];
                    }
                    break;
                }
            }
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, 101);
                return;
            }
            manager.openCamera(cameraId, stateCallback, null);
        } catch (CameraAccessException e) {
            e.printStackTrace();
        }
    }

    private final CameraDevice.StateCallback stateCallback = new CameraDevice.StateCallback() {
        @Override
        public void onOpened(@NonNull CameraDevice camera) {
            cameraDevice = camera;
            createCameraPreview();
        }
        @Override
        public void onDisconnected(@NonNull CameraDevice camera) { cameraDevice.close(); }
        @Override
        public void onError(@NonNull CameraDevice camera, int error) { cameraDevice.close(); cameraDevice = null; }
    };

    private void createCameraPreview() {
        try {
            SurfaceTexture texture = textureViewCamera.getSurfaceTexture();
            assert texture != null;
            if (previewSize != null) {
                texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            } else {
                texture.setDefaultBufferSize(640, 480);
            }
            Surface surface = new Surface(texture);
            captureRequestBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            captureRequestBuilder.addTarget(surface);
            cameraDevice.createCaptureSession(Collections.singletonList(surface), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(@NonNull CameraCaptureSession session) {
                    if (cameraDevice == null) return;
                    cameraCaptureSessions = session;
                    captureRequestBuilder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                    try {
                        cameraCaptureSessions.setRepeatingRequest(captureRequestBuilder.build(), null, null);
                    } catch (CameraAccessException e) {
                        e.printStackTrace();
                    }
                }
                @Override public void onConfigureFailed(@NonNull CameraCaptureSession session) {
                    Toast.makeText(DrivingActivity.this, "Kamera yapılandırılamadı!", Toast.LENGTH_SHORT).show();
                }
            }, null);
        } catch (CameraAccessException e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void onPause() {
        if (pollingHandler != null) pollingHandler.removeCallbacks(pollingRunnable);
        if (alarmRingtone != null && alarmRingtone.isPlaying()) alarmRingtone.stop();
        if (cameraDevice != null) { cameraDevice.close(); cameraDevice = null; }
        super.onPause();
    }
}