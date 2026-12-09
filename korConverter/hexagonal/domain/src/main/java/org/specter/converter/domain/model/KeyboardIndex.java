package org.specter.converter.domain.model;

import java.util.HashMap;
import java.util.Map;

/// 두벌식 QWERTY 키보드 영문 키와 한글 자모(초성·중성·종성·복자음·복모음) 간 불변 조회 테이블.
///
/// 값 객체(`record`)가 아닌 정적 상수 매핑 테이블로, 인스턴스화를 막기 위해 `private` 생성자를 둔다.
/// 모든 인덱스·조합·분해 맵은 [Map#copyOf]로 불변화되어
/// [org.specter.converter.domain.service.ConversionDomainService]가 무상태로 안전하게 참조한다.
public class KeyboardIndex {

    private KeyboardIndex() {}

    private static final String ENG_KEY = "rRseEfaqQtTdwWczxvgkoiOjpuPhynbml"; // 키보드 영어 한글순
    /// `ENG_KEY`의 각 영문 키 위치에 1:1 대응하는 한글 자모(초성 19자 + 중성 14자) 순서 문자열.
    public static final String KOR_KEY = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎㅏㅐㅑㅒㅓㅔㅕㅖㅗㅛㅜㅠㅡㅣ";
    /// 유니코드 완성형 한글 초성 19자 순서 문자열.
    public static final String CHO_DATA = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"; // 초성
    /// 유니코드 완성형 한글 중성 21자 순서 문자열.
    public static final String JUNG_DATA = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"; // 중성
    /// 유니코드 완성형 한글 종성 27자 순서 문자열(받침 없음 제외).
    public static final String JONG_DATA = "ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"; // 종성
    /// [#KOR_KEY]에서 중성(모음)이 시작되는 경계 인덱스(`19`).
    public static final int KOR_KEY_JUNGSUNG_START_POSITION = 19;

    /// 두벌식 영문 키 문자 → [#KOR_KEY] 위치 인덱스 불변 맵.
    public static final Map<Character, Integer> ENG_INDEX_MAP = Map.copyOf(makeIndexMap(ENG_KEY));
    /// 초성 자모 문자 → [#CHO_DATA] 인덱스 불변 맵.
    public static final Map<Character, Integer> CHOSUNG_INDEX_MAP = Map.copyOf(makeIndexMap(CHO_DATA));
    /// 중성 자모 문자 → [#JUNG_DATA] 인덱스 불변 맵.
    public static final Map<Character, Integer> JUNGSUNG_INDEX_MAP = Map.copyOf(makeIndexMap(JUNG_DATA));
    /// 종성 자모 문자 → [#JONG_DATA] 인덱스 불변 맵.
    public static final Map<Character, Integer> JONGSUNG_INDEX_MAP = Map.copyOf(makeIndexMap(JONG_DATA));
    /// 연속된 두 자모 문자열 → 복자음(겹받침)·복모음 단일 문자 불변 조합 맵.
    public static final Map<String, Character> COMBINATION_MAP = Map.copyOf(createDoubleCharMap());
    /// 복자음(겹받침) 단일 문자 → 앞 종성과 뒤 초성 2자 문자열 불변 분해 맵.
    public static final Map<Character, String> SEPARATED_CONSONANT_MAP = Map.copyOf(createSepratedConsonantMap());

    private static Map<Character, Integer> makeIndexMap(String original) {
        Map<Character, Integer> indexMap = new HashMap<>();

        for (int i = 0; i < original.length(); i++) {
            indexMap.put(original.charAt(i), i);
        }

        return indexMap;
    }

    private static Map<String, Character> createDoubleCharMap() {
        Map<String, Character> map = new HashMap<>();
        map.put("ㄱㅅ", 'ㄳ');
        map.put("ㄴㅈ", 'ㄵ');
        map.put("ㄴㅎ", 'ㄶ');
        map.put("ㄹㄱ", 'ㄺ');
        map.put("ㄹㅁ", 'ㄻ');
        map.put("ㄹㅂ", 'ㄼ');
        map.put("ㄹㅅ", 'ㄽ');
        map.put("ㄹㅌ", 'ㄾ');
        map.put("ㄹㅍ", 'ㄿ');
        map.put("ㄹㅎ", 'ㅀ');
        map.put("ㅂㅅ", 'ㅄ');
        map.put("ㅗㅏ", 'ㅘ');
        map.put("ㅗㅐ", 'ㅙ');
        map.put("ㅗㅣ", 'ㅚ');
        map.put("ㅜㅓ", 'ㅝ');
        map.put("ㅜㅔ", 'ㅞ');
        map.put("ㅜㅣ", 'ㅟ');
        map.put("ㅡㅣ", 'ㅢ');
        return map;
    }

    private static Map<Character, String> createSepratedConsonantMap() {
        Map<Character, String> map = new HashMap<>();
        map.put('ㄳ', "ㄱㅅ");
        map.put('ㄵ', "ㄴㅈ");
        map.put('ㄶ', "ㄴㅎ");
        map.put('ㄺ', "ㄹㄱ");
        map.put('ㄻ', "ㄹㅁ");
        map.put('ㄼ', "ㄹㅂ");
        map.put('ㄽ', "ㄹㅅ");
        map.put('ㄾ', "ㄹㅌ");
        map.put('ㄿ', "ㄹㅍ");
        map.put('ㅀ', "ㄹㅎ");
        map.put('ㅄ', "ㅂㅅ");
        return map;
    }
}
