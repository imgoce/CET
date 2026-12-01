package com.opensrc.cet.map;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import androidx.activity.result.contract.ActivityResultContract;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * 지도에서 지점을 고르는 계약 (SM-4 → ① ES-1). 펫 화면(①)은 이렇게 쓴다.
 *
 * <pre>
 * private final ActivityResultLauncher&lt;Integer&gt; pickSensor =
 *         registerForActivityResult(new PickSensorOnMap(), sensorNo -&gt; {
 *             if (sensorNo != null) {
 *                 // ① 선택 지점을 기기에 저장하고 펫 화면을 그 지점으로 바꾼다
 *             }
 *         });
 *
 * pickSensor.launch(currentSensorNo); // 현재 선택(없으면 null)을 지도에 굵은 테두리로 표시
 * </pre>
 *
 * 지도에서 마커를 누를 때마다 결과가 그 센서로 바뀐다. 마지막으로 누른 센서가 돌아온다.
 * 아무것도 누르지 않고 닫으면 null.
 */
public final class PickSensorOnMap extends ActivityResultContract<Integer, Integer> {

    @NonNull
    @Override
    public Intent createIntent(@NonNull Context context, @Nullable Integer currentSensorNo) {
        return MapActivity.createIntent(context, currentSensorNo);
    }

    @Nullable
    @Override
    public Integer parseResult(int resultCode, @Nullable Intent intent) {
        return resultCode == Activity.RESULT_OK ? MapActivity.selectedSensorNo(intent) : null;
    }
}
