package com.example.sleepless;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.toolbox.JsonObjectRequest;
import com.android.volley.toolbox.Volley;

import org.json.JSONException;
import java.util.HashMap;
import java.util.Map;

public class HomeActivity extends AppCompatActivity {

    private TextView tvWelcome, tvStats;
    private RequestQueue requestQueue;
    private String username;

    // ngrok URL altyapın aynen korunuyor
    private final String STATS_URL_BASE = "https://jujitsu-domain-onset.ngrok-free.dev/api/driver/stats/";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);

        // Arayüz elemanları bağlama
        tvWelcome = findViewById(R.id.tvWelcome);
        tvStats = findViewById(R.id.tvStats);
        Button btnStartDrive = findViewById(R.id.btnStartDrive);

        requestQueue = Volley.newRequestQueue(this);

        // LoginActivity'den gelen gerçek kullanıcı adını çekiyoruz
        username = getIntent().getStringExtra("LOGGED_IN_USER");
        if (username == null || username.isEmpty()) {
            username = "Mehmet"; // Boş kalırsa varsayılan olarak Mehmet ayarla
        }

        tvWelcome.setText("Hoş Geldin, " + username);

        // Sürüşü Başlat butonuna tıklandığında hem ekrana geçecek hem kullanıcı adını taşıyacak
        btnStartDrive.setOnClickListener(v -> {
            Intent intent = new Intent(HomeActivity.this, DrivingActivity.class);
            intent.putExtra("LOGGED_IN_USER", username); // Kullanıcı adını sürüş ekranına da aktar ki loglar karışmasın
            startActivity(intent);
        });
    }

    /**
     * Sürüş ekranından geri dönüldüğünde (Sürüşü Bitir denildiğinde)
     * veritabanındaki güncel logları ve sürüş özetini anlık olarak yeniler.
     */
    @Override
    protected void onResume() {
        super.onResume();
        if (username != null) {
            fetchDriverStats(username);
        }
    }

    // Python API'sinden Kullanıcı İstatistiklerini Chken ve Ekrana Basan Metot
    private void fetchDriverStats(String username) {
        String fullUrl = STATS_URL_BASE + username.trim();

        JsonObjectRequest jsonObjectRequest = new JsonObjectRequest(Request.Method.GET, fullUrl, null,
                response -> {
                    try {
                        // Python API'sinden dönen dinamik MongoDB verileri
                        int totalAlerts = response.getInt("total_alerts");
                        int safeDriveHours = response.getInt("safe_drive_hours");
                        String lastAlert = response.getString("last_alert");

                        // Log terminaline uygun estetik ve okunaklı formatlama
                        StringBuilder terminalBuilder = new StringBuilder();
                        terminalBuilder.append("[TELEMETRİ ÖZETİ]\n")
                                .append("• Toplam Uyarı : ").append(totalAlerts).append(" Adet\n")
                                .append("• Güvenli Sürüş: ").append(safeDriveHours).append(" Saat\n")
                                .append("• Son İhlal    : ").append(lastAlert);

                        // Arayüzü güncelliyoruz
                        tvStats.setText(terminalBuilder.toString());

                    } catch (JSONException e) {
                        Log.e("SLEEPLESS_STATS", "JSON Ayrıştırma Hatası", e);
                        tvStats.setText("[HATA]: Veri paketi çözümlenemedi.");
                    }
                },
                error -> {
                    Log.e("SLEEPLESS_STATS", "İstatistik çekme hatası: " + error.toString());
                    tvStats.setText("[BAĞLANTI HATASI]: Sunucu verilerine ulaşılamadı.\nNgrok veya API durumunu kontrol edin.");
                }) {

            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> params = new HashMap<>();
                params.put("ngrok-skip-browser-warning", "true"); // Ngrok arayüz engelini bypass eder
                return params;
            }
        };

        requestQueue.add(jsonObjectRequest);
    }
}