package com.opensrc.cet;

import android.os.Bundle;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.opensrc.cet.map.PickSensorOnMap;
import com.opensrc.cet.map.SensorMapRepository;
import com.opensrc.cet.map.SensorMarkers;
import com.opensrc.cet.results.SiteResultsActivity;

public class MainActivity extends AppCompatActivity {

    private static final String STATE_SELECTED = "selectedSensorNo";

    /**
     * 임시 진입점 (② 지도·결과 화면 확인용). ① 펫 화면이 생기면 아래 연결을 그쪽으로 옮기고,
     * 지도에서 돌려받은 센서 번호는 ① ES-1 규칙대로 기기에 저장·복원한다.
     */
    private Integer selectedSensorNo;
    private TextView selectedText;

    private final ActivityResultLauncher<Integer> pickSensor =
            registerForActivityResult(new PickSensorOnMap(), sensorNo -> {
                if (sensorNo != null) {
                    selectedSensorNo = sensorNo;
                    showSelected();
                }
            });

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

        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_SELECTED)) {
            selectedSensorNo = savedInstanceState.getInt(STATE_SELECTED);
        }
        selectedText = findViewById(R.id.main_selected_sensor);
        showSelected();
        findViewById(R.id.main_open_map).setOnClickListener(v -> pickSensor.launch(selectedSensorNo));
        findViewById(R.id.main_open_results).setOnClickListener(v ->
                startActivity(SiteResultsActivity.createIntent(this, null)));

        // SM-1: 앱 실행 시 최신 센서 정보를 미리 받아 둔다
        if (savedInstanceState == null) {
            SensorMapRepository.get(this).refreshMarkers();
            SensorMapRepository.get(this).refreshShadow();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (selectedSensorNo != null) {
            outState.putInt(STATE_SELECTED, selectedSensorNo);
        }
    }

    private void showSelected() {
        selectedText.setText("선택한 지점: "
                + (selectedSensorNo == null ? "--" : SensorMarkers.publicName(selectedSensorNo)));
    }
}
