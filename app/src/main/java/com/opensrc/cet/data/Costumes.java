package com.opensrc.cet.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 스킨 50종 (계약 r6.2 §11): SSR 10 · SR 15 · R 25, 도감 순서.
 * 기존 21개 서버 코드(SPROUT·RIBBON·STAR·CROWN 등)는 그대로 유지해 보유·착용·재전송 기록을 보존한다.
 */
public final class Costumes {
    public static final String SPROUT = "SPROUT";
    public static final String RIBBON = "RIBBON";
    public static final String STAR = "STAR";
    public static final String CROWN = "CROWN";

    public static final String SSR = "SSR";
    public static final String SR = "SR";
    public static final String R = "R";

    private static final Map<String, String> NAMES = new LinkedHashMap<>();
    private static final Map<String, String> RARITY = new LinkedHashMap<>();
    public static final List<String> ALL;

    private static void add(String rarity, String code, String name) {
        NAMES.put(code, name);
        RARITY.put(code, rarity);
    }

    static {
        add(SSR, "FIRE_BREATH", "원이 우왕이");
        add(SSR, STAR, "아이언 우왕");
        add(SSR, "CAPTAIN", "캡틴 우왕이");
        add(SSR, "BAT", "배트맨 우왕이");
        add(SSR, "SUPER", "우왕맨");
        add(SSR, "ORANGE_GI", "손오공 우왕이");
        add(SSR, "LION_UNIFORM", "호그와트 우왕이");
        add(SSR, "CLOUD_CLOAK", "아카츠키 우왕이");
        add(SSR, "LOUIS_XIV", "우왕 14세");
        add(SSR, "GAKURAN", "죠타로 우왕이");

        add(SR, CROWN, "우왕 전하");
        add(SR, "DETECTIVE", "괴도 우왕");
        add(SR, "ELVIS", "엘비스 우왕이");
        add(SR, "FREDDIE", "머큐리 우왕이");
        add(SR, "MJ", "잭슨 우왕이");
        add(SR, "TOKKO", "특공대장 우왕이");
        add(SR, "SANTA", "굴뚝 산타 우왕이");
        add(SR, "ELF", "선물공방 우왕이");
        add(SR, "PUMPKIN", "호박등 우왕이");
        add(SR, "HAKAMA", "단풍검객 우왕이");
        add(SR, "SILK_COAT", "태엽신사 우왕이");
        add(SR, "CAPE", "빙글안경 우왕이");
        add(SR, "NINJA", "그림자닌자 우왕이");
        add(SR, "GHOST", "꼬마유령 우왕이");
        add(SR, "WHITE_TUX", "눈꽃신사 우왕이");

        add(R, "ASTRONAUT", "별탐사대 우왕이");
        add(R, "FARMER", "새싹농부 우왕이");
        add(R, "BEEKEEPER", "꿀벌지기 우왕이");
        add(R, "BUSINESS", "출근길 우왕이");
        add(R, "KARATE", "검은띠 우왕이");
        add(R, "REAPER", "달밤검사 우왕이");
        add(R, "POLICE", "순찰대 우왕이");
        add(R, "SOLDIER", "충성 우왕이");
        add(R, "FIREFIGHTER", "불꽃구조대 우왕이");
        add(R, "ATTENDANT", "구름승무원 우왕이");
        add(R, "AVIATOR", "첫비행 우왕이");
        add(R, SPROUT, "현장반장 우왕이");
        add(R, "CHEF", "주방장 우왕이");
        add(R, "WADERS", "갯벌지기 우왕이");
        add(R, "DIVER", "바닷속 탐험가 우왕이");
        add(R, "RESEARCHER", "실험실 우왕이");
        add(R, "DOCTOR", "닥터 우왕이");
        add(R, "GOWN_BLUE", "신데렐라 우왕이");
        add(R, RIBBON, "백설공주 우왕이");
        add(R, "HANBOK_M", "꽃도령 우왕이");
        add(R, "HANBOK_F", "꽃고름 우왕이");
        add(R, "ORANGE_COAT", "귤빛 산책 우왕이");
        add(R, "BLUE_SILK_COAT", "파란 마술사 우왕이");
        add(R, "VARSITY", "새내기 우왕이");
        add(R, "STEALTH", "까만 잠복꾼 우왕이");
        ALL = Collections.unmodifiableList(new ArrayList<>(NAMES.keySet()));
    }

    public static String name(String code) {
        return code == null ? "기본 모습" : NAMES.getOrDefault(code, "알 수 없는 의상");
    }

    /** SSR / SR / R, 알 수 없는 코드는 null */
    public static String rarity(String code) {
        return code == null ? null : RARITY.get(code);
    }

    /** 등급별 추첨 비중 (SSR 5 · SR 25 · R 70) */
    public static int rarityWeight(String rarity) {
        if (SSR.equals(rarity)) return 5;
        if (SR.equals(rarity)) return 25;
        if (R.equals(rarity)) return 70;
        return 0;
    }

    public static final int MAX_STARS = 3;

    private Costumes() {}
}
