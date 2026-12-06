package com.opensrc.cet.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Full-body outfits in collection order. Existing server IDs retain ownership and replay history. */
public final class Costumes {
    public static final String SPROUT = "SPROUT";
    public static final String RIBBON = "RIBBON";
    public static final String STAR = "STAR";
    public static final String CROWN = "CROWN";
    private static final Map<String, String> NAMES = new LinkedHashMap<>();
    public static final List<String> ALL;

    static {
        NAMES.put(SPROUT, "안전 작업복");
        NAMES.put("DETECTIVE", "탐정 신사복");
        NAMES.put("CHEF", "요리사복");
        NAMES.put("STEALTH", "침입복");
        NAMES.put("GHOST", "유령복");
        NAMES.put("WADERS", "작업복(웨이더)");
        NAMES.put("DIVER", "잠수복");
        NAMES.put("BAT", "히어로복(배트맨풍)");
        NAMES.put("SUPER", "히어로복(슈퍼맨풍)");
        NAMES.put(STAR, "아이언맨 슈트");
        NAMES.put("CAPTAIN", "캡틴 아메리카복");
        NAMES.put("GOWN_BLUE", "드레스 A");
        NAMES.put(RIBBON, "드레스 B");
        NAMES.put("CAPE", "망토 복장");
        NAMES.put("NINJA", "닌자복");
        NAMES.put("HAKAMA", "하카마");
        NAMES.put("HANBOK_M", "남자 한복");
        NAMES.put("HANBOK_F", "여자 한복");
        NAMES.put(CROWN, "곤룡포");
        NAMES.put("RESEARCHER", "연구원복");
        NAMES.put("DOCTOR", "의사복");
        ALL = Collections.unmodifiableList(new ArrayList<>(NAMES.keySet()));
    }

    public static String name(String code) {
        return code == null ? "기본 모습" : NAMES.getOrDefault(code, "알 수 없는 의상");
    }

    private Costumes() {}
}
