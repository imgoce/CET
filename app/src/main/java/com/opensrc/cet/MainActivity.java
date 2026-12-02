package com.opensrc.cet;

import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.opensrc.cet.map.SensorMapRepository;
import com.opensrc.cet.results.SiteResultsActivity;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // 임시 진입점: ① 화면 구성이 들어오면 이 버튼을 그쪽 메뉴로 옮긴다
        findViewById(R.id.main_open_results).setOnClickListener(v ->
                startActivity(SiteResultsActivity.createIntent(this, null)));

        // SM-1: 앱 실행 시 최신 센서 정보를 미리 받아 둔다 (지도 화면은 SensorMapRepository 값을 그린다)
        if (savedInstanceState == null) {
            SensorMapRepository.get(this).refreshMarkers();
            SensorMapRepository.get(this).refreshShadow();
        }
    }
}
