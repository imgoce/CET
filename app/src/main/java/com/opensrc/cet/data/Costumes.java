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
        add(SSR, "FIRE_BREATH", "불 뿜기(장발)");
        add(SSR, STAR, "아이언맨 슈트");
        add(SSR, "CAPTAIN", "캡틴 아메리카복");
        add(SSR, "BAT", "히어로복(배트맨풍)");
        add(SSR, "SUPER", "히어로복(슈퍼맨풍)");
        add(SSR, "ORANGE_GI", "주황 도복");
        add(SSR, "LION_UNIFORM", "사자 문장 교복");
        add(SSR, "CLOUD_CLOAK", "구름 무늬 망토");
        add(SSR, "LOUIS_XIV", "루이 14세 스타일");
        add(SSR, "GAKURAN", "학모·롱코트");

        add(SR, CROWN, "곤룡포");
        add(SR, "DETECTIVE", "탐정 신사복");
        add(SR, "ELVIS", "엘비스 스타일");
        add(SR, "FREDDIE", "프레디 머큐리 스타일");
        add(SR, "MJ", "마이클 잭슨 스타일");
        add(SR, "TOKKO", "특공복");
        add(SR, "SANTA", "산타");
        add(SR, "ELF", "엘프");
        add(SR, "PUMPKIN", "호박");
        add(SR, "HAKAMA", "하카마");
        add(SR, "SILK_COAT", "고급 실크햇 코트");
        add(SR, "CAPE", "망토 복장");
        add(SR, "NINJA", "닌자복");
        add(SR, "GHOST", "유령복");
        add(SR, "WHITE_TUX", "흰 예복+실크햇");

        add(R, "ASTRONAUT", "우주복");
        add(R, "FARMER", "농부 작업복");
        add(R, "BEEKEEPER", "양봉복");
        add(R, "BUSINESS", "비즈니스 정장");
        add(R, "KARATE", "도복(가라테)");
        add(R, "REAPER", "사신복");
        add(R, "POLICE", "경찰 복장");
        add(R, "SOLDIER", "군인 복장");
        add(R, "FIREFIGHTER", "소방관 복장");
        add(R, "ATTENDANT", "승무원 복장");
        add(R, "AVIATOR", "비행사 복장");
        add(R, SPROUT, "안전 작업복");
        add(R, "CHEF", "요리사복");
        add(R, "WADERS", "작업복(웨이더)");
        add(R, "DIVER", "잠수부");
        add(R, "RESEARCHER", "연구원복");
        add(R, "DOCTOR", "의사복");
        add(R, "GOWN_BLUE", "드레스 A");
        add(R, RIBBON, "드레스 B");
        add(R, "HANBOK_M", "남자 한복");
        add(R, "HANBOK_F", "여자 한복");
        add(R, "ORANGE_COAT", "주황 코트");
        add(R, "BLUE_SILK_COAT", "파란 실크햇 코트");
        add(R, "VARSITY", "포켓볼 과잠");
        add(R, "STEALTH", "침입복");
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
