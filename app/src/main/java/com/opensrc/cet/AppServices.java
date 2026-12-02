package com.opensrc.cet;

import com.opensrc.cet.db.SupabaseTeamDb;
import com.opensrc.cet.db.TeamDb;
import com.opensrc.cet.publicapi.PublicApiClient;

/**
 * 앱 전체가 함께 쓰는 통신 객체 (운영용). 화면마다 새로 만들지 않고 여기서 하나씩 꺼내 쓴다.
 * 팀 DB 접속 정보는 프로젝트 루트 local.properties 의 supabase.url / supabase.key 에서 온다.
 *
 * <p>테스트 모드(DC-7)는 ③의 안내대로 {@code new SupabaseTeamDb(url, key, true)}를 따로 만든다.
 */
public final class AppServices {

    private static TeamDb teamDb;
    private static PublicApiClient publicApi;

    private AppServices() {
    }

    /** 운영 팀 DB */
    public static synchronized TeamDb teamDb() {
        if (teamDb == null) {
            teamDb = new SupabaseTeamDb(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, false);
        }
        return teamDb;
    }

    /** 수업 공용 서버 (API 1·2) */
    public static synchronized PublicApiClient publicApi() {
        if (publicApi == null) {
            publicApi = new PublicApiClient();
        }
        return publicApi;
    }
}
