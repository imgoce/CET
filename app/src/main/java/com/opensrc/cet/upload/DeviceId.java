package com.opensrc.cet.upload;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.UUID;

/**
 * 이 폰의 기기 UUID (요구사항 US-1-2, 계약서 §05·§08).
 * 처음 한 번 만들어 폰에 보관하고, 앱을 다시 켜도 같은 값을 쓴다. 다른 폰에는 복사하지 않는다
 * (같은 닉네임이라도 폰마다 다르다). 공용 API 2 의 sender 로 쓴다.
 */
public final class DeviceId {

    static final String PREFS = "cet.device";
    static final String KEY = "deviceId";

    private DeviceId() {
    }

    /** 앱에서 쓰는 값 */
    public static String get(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return get(new SavedPendingStore.Text() {
            @Override
            public String read() {
                return prefs.getString(KEY, null);
            }

            @Override
            public void write(String value) {
                prefs.edit().putString(KEY, value).commit();   // 바로 써 둔다 (다음 실행에서 같은 값)
            }
        });
    }

    /** 저장된 값이 올바른 UUID 면 그대로, 없거나 깨졌으면 새로 만들어 저장한다 */
    static synchronized String get(SavedPendingStore.Text text) {
        String saved = text.read();
        if (saved != null) {
            try {
                return UUID.fromString(saved).toString();
            } catch (IllegalArgumentException broken) {
                // 아래에서 새로 만든다
            }
        }
        String created = UUID.randomUUID().toString();
        text.write(created);
        return created;
    }
}
