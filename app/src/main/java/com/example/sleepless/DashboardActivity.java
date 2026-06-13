package com.example.sleepless;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import androidx.appcompat.app.AppCompatActivity;

public class DashboardActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dashboard);

        Button btnStartTest = findViewById(R.id.btnStartTest);
        Button btnLogout = findViewById(R.id.btnLogout);

        // Analizi Başlat Butonu: Kameranın olduğu ana ekrana geçirir
        btnStartTest.setOnClickListener(v -> {
            Intent intent = new Intent(DashboardActivity.this, MainActivity.class);
            startActivity(intent);
        });

        // Çıkış Yap Butonu: Kullanıcıyı login ekranına geri atar ve bu ekranı kapatır
        btnLogout.setOnClickListener(v -> {
            Intent intent = new Intent(DashboardActivity.this, LoginActivity.class);
            // Kullanıcı geri tuşuna basıp tekrar panele dönemesin diye geçmişi temizliyoruz
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
    }
}