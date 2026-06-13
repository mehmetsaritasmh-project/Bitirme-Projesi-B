package com.example.sleepless;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.toolbox.StringRequest;
import com.android.volley.toolbox.Volley;
import org.json.JSONException;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;

public class LoginActivity extends AppCompatActivity {

    private EditText etUsername, etPassword;

    // Login için gerekli olan ana URL
    private final String BASE_URL = "https://jujitsu-domain-onset.ngrok-free.dev/api/auth/";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        etUsername = findViewById(R.id.etUsername);
        etPassword = findViewById(R.id.etPassword);
        Button btnLogin = findViewById(R.id.btnLogin);
        Button btnRegister = findViewById(R.id.btnRegister);

        btnLogin.setOnClickListener(v -> {
            String username = etUsername.getText().toString().trim();
            String password = etPassword.getText().toString().trim();

            if (!username.isEmpty() && !password.isEmpty()) {
                sendAuthRequest(username, password, "login");
            } else {
                Toast.makeText(this, "Lütfen tüm alanları doldurun!", Toast.LENGTH_SHORT).show();
            }
        });

        btnRegister.setOnClickListener(v -> {
            String username = etUsername.getText().toString().trim();
            String password = etPassword.getText().toString().trim();

            if (!username.isEmpty() && !password.isEmpty()) {
                sendAuthRequest(username, password, "register");
            } else {
                Toast.makeText(this, "Lütfen tüm alanları doldurun!", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void sendAuthRequest(String username, String password, String endpoint) {
        String url = BASE_URL + endpoint;
        RequestQueue queue = Volley.newRequestQueue(this);

        JSONObject jsonBody = new JSONObject();
        try {
            jsonBody.put("username", username);
            jsonBody.put("password", password);
        } catch (JSONException e) {
            e.printStackTrace();
        }
        final String requestBody = jsonBody.toString();

        StringRequest stringRequest = new StringRequest(Request.Method.POST, url,
                response -> {
                    try {
                        // KRİTİK DÜZELTME BURASI: Gelen bozuk yanıtı UTF-8 formatına dönüştürüyoruz
                        String utf8Response = new String(response.getBytes("ISO-8859-1"), "UTF-8");

                        // Artık JSONObject'i temizlenmiş utf8Response ile oluşturuyoruz
                        JSONObject jsonResponse = new JSONObject(utf8Response);
                        String mesaj = jsonResponse.getString("message");
                        boolean basarili = jsonResponse.getBoolean("success");

                        // Artık buradaki Toast mesajı "Giriş başarılı!" şeklinde tertemiz çıkacak
                        Toast.makeText(LoginActivity.this, mesaj, Toast.LENGTH_SHORT).show();

                        if (basarili && endpoint.equals("login")) {
                            Intent intent = new Intent(LoginActivity.this, HomeActivity.class);
                            intent.putExtra("LOGGED_IN_USER", username);
                            startActivity(intent);
                            finish();
                        }
                    } catch (Exception e) { // Karakter dönüşüm hatasını da yakalaması için Exception yaptık
                        e.printStackTrace();
                        Toast.makeText(LoginActivity.this, "Sunucu yanıtı çözülemedi!", Toast.LENGTH_SHORT).show();
                    }
                },
                error -> {
                    Log.e("VOLLEY_ERROR", error.toString());
                    Toast.makeText(LoginActivity.this, "Bağlantı hatası! Sunucu açık mı?", Toast.LENGTH_SHORT).show();
                }) {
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

        queue.add(stringRequest);
    }
}