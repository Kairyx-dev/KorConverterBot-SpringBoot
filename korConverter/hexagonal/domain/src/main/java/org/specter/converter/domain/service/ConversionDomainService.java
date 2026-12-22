package org.specter.converter.domain.service;

import org.jspecify.annotations.Nullable;
import org.specter.converter.domain.model.KeyboardIndex;
import org.specter.converter.domain.model.KrDataIndex;

/// 두벌식 QWERTY 영문 타자를 한글 자모 조합 문자열로 변환하는 무상태 순수 도메인 서비스.
///
/// ## 순수 도메인 서비스 계약
/// - **포트·리포지토리 비주입**: Output Port나 Repository를 주입받지 않으며,
///   변환에 필요한 모든 입력 문자열은 호출 측(`:application`)에서 매개변수로 전달받는다.
/// - **무상태·외부 비의존**: 가변 인스턴스 상태를 갖지 않고 Spring·jOOQ·로깅·시스템 시계([java.time.Clock])에
///   의존하지 않는 순수 Java 알고리즘으로만 동작한다.
/// - **변환 규칙**: 초성·중성·종성 조합, 복자음(겹받침)·복모음 결합 및 후속 모음 입력 시 종성 분리,
///   허용 ASCII 기호·숫자·미매핑 영문 대문자 통과, URL·꺾쇠(`<...>`)·백틱(`` ` ``) 제외 규칙을 적용한다.
///
/// @see KrDataIndex
/// @see KeyboardIndex
public class ConversionDomainService {

    /// 영문 두벌식 키 입력 문자열을 한글 문자열로 변환한다.
    ///
    /// [KeyboardIndex]의 매핑 표와 [KrDataIndex]의 불변 상태 전이를 사용해 초성·중성·종성을 순차 조합하며,
    /// 영문 한글 키에 대응하지 않는 공백·숫자·허용 특수문자 등은 원본 그대로 통과시킨다.
    ///
    /// @param eng 변환할 영문 원문 문자열(빈 문자열이면 빈 문자열을 반환)
    /// @return 두벌식 조합 규칙으로 변환된 한글 문자열
    public String engToKor(String eng) {
        if (eng.isEmpty()) {
            return "";
        }

        var res = new StringBuilder();
        var indexInfo = convert(eng, res);

        // 마지막 한글이 있으면 처리
        var end = makeEndOfIndex(indexInfo);
        if (end != null) {
            res.append(end);
        }

        return res.toString();
    }

    private KrDataIndex convert(String eng, StringBuilder res) {
        var indexInfo = KrDataIndex.create();

        for (var position = 0; position < eng.length(); position++) {
            var engCh = eng.charAt(position);
            indexInfo = handleKeyboardChar(res, KeyboardIndex.ENG_INDEX_MAP.get(engCh), indexInfo, engCh);
        }

        return indexInfo;
    }

    private KrDataIndex handleKeyboardChar(
            StringBuilder res, @Nullable Integer engPosition, KrDataIndex indexInfo, char engCh) {
        if (engPosition == null) { // 영어키가 아닌경우 (특수문자 혹은 띄어쓰기)
            indexInfo = handleSpecialChar(engCh, res, indexInfo);
        } else if (engPosition < KeyboardIndex.KOR_KEY_JUNGSUNG_START_POSITION) { // 자음
            indexInfo = handleConsonant(indexInfo, res, engPosition);
        } else { // 모음
            indexInfo = handleVowels(indexInfo, res, engPosition);
        }
        return indexInfo;
    }

    private KrDataIndex handleSpecialChar(char engCh, StringBuilder resultStringBuilder, KrDataIndex indexInfo) {
        // 특수문자 입력으로 인해 지정 초기화 및 입력된 특수문자 그대로 삽입
        var end = makeEndOfIndex(indexInfo);
        if (end != null) {
            resultStringBuilder.append(end);
        }

        resultStringBuilder.append(engCh);
        indexInfo = KrDataIndex.create();
        return indexInfo;
    }

    private KrDataIndex handleVowels(KrDataIndex indexInfo, StringBuilder resultStringBuilder, int engPosition) {
        var info = indexInfo;
        if (info.jongsungIndexed()) { // 종성이 있는경우 앞의 종성을 초성 으로 사용
            info = useJongsungToChosungForJungsung(indexInfo, resultStringBuilder);
        }

        info = insertJungsung(info, engPosition, resultStringBuilder);
        return info;
    }

    private KrDataIndex handleConsonant(KrDataIndex indexInfo, StringBuilder resultStringBuilder, int engPosition) {
        final char currentKor = KeyboardIndex.KOR_KEY.charAt(engPosition);
        // 현재 입력된 자음(초성) 위치
        final var currentChoIndex = getChosungIndex(currentKor);

        if (indexInfo.jungsungIndexed() && !indexInfo.chosungIndexed()) { // 초성없이 중성만 있음
            // 이전에 입력했던 중성을 그대로 결과에 넣고 초성위치 지정 (지정된 초성은 다음 입력에서 조합)
            resultStringBuilder.append(KeyboardIndex.JUNG_DATA.charAt(indexInfo.jungsung()));
            return indexInfo.clearJungsung().withChosung(currentChoIndex);
        }

        if (indexInfo.jungsungIndexed()) {
            indexInfo = insertJongsung(indexInfo, resultStringBuilder, currentChoIndex);
        } else { // 이전 중성입력이 없음
            indexInfo = insertChosung(indexInfo, resultStringBuilder, currentChoIndex);
        }

        return indexInfo;
    }

    private KrDataIndex insertChosung(
            final KrDataIndex indexInfo, StringBuilder resultStringBuilder, int currentChoIndex) {
        var resultInfo = indexInfo;

        if (!resultInfo.chosungIndexed() && resultInfo.jongsungIndexed()) { // 초성없이 종성있음, 종성 처리
            resultStringBuilder.append(KeyboardIndex.JONG_DATA.charAt(resultInfo.jongsung()));
            resultInfo = resultInfo.clearJongsung();
        }

        if (!resultInfo.chosungIndexed()) { // 초성 지정
            resultInfo = resultInfo.withChosung(currentChoIndex);
        } else { // 기존 초성 존재
            char existCho = KeyboardIndex.CHO_DATA.charAt(resultInfo.chosung());
            var doubleChar = makeDoubleChar(existCho, KeyboardIndex.CHO_DATA.charAt(currentChoIndex));

            if (doubleChar != null) { // 이중종성이 가능한경우 종성 지정
                resultInfo = resultInfo.clearChosung().withJongsung(getJongsungIndex(doubleChar));
            } else {
                resultStringBuilder.append(existCho);
                resultInfo = resultInfo.withChosung(currentChoIndex);
            }
        }

        return resultInfo;
    }

    private KrDataIndex insertJongsung(
            final KrDataIndex indexInfo, StringBuilder resultStringBuilder, int currentChoIndex) {
        if (!indexInfo.jongsungIndexed()) { // 종성이 없는경우 입력된 값은 종성으로 사용
            char kor = KeyboardIndex.CHO_DATA.charAt(currentChoIndex);
            Integer jongsung = KeyboardIndex.JONGSUNG_INDEX_MAP.get(kor);

            if (jongsung == null) { // 종성 사용이 불가능한 초성이 입력 됨
                resultStringBuilder.append(composeSyllableFromIndex(indexInfo));
                return KrDataIndex.create().withChosung(currentChoIndex);
            } else {
                return indexInfo.withJongsung(jongsung);
            }
        } else { // 기존 종성이 있는경우 이중종성 조합 시도
            var doubleChar = makeDoubleChar(
                    KeyboardIndex.JONG_DATA.charAt(indexInfo.jongsung()),
                    KeyboardIndex.CHO_DATA.charAt(currentChoIndex));

            if (doubleChar != null) { // 이중종성이 가능한경우 종성삽입
                return indexInfo.withJongsung(getJongsungIndex(doubleChar));
            } else { // 이중 종성이 아닌 종성이 존재하는 경우 (이전글자 한글 조합완료 및 초성 위치지정)
                resultStringBuilder.append(composeSyllableFromIndex(indexInfo));
                return KrDataIndex.create().withChosung(currentChoIndex);
            }
        }
    }

    private KrDataIndex insertJungsung(final KrDataIndex indexInfo, int engPosition, StringBuilder res) {
        if (!indexInfo.jungsungIndexed()) { // 중성 입력 중
            return indexInfo.withJungsung(getJungsungIndex(KeyboardIndex.KOR_KEY.charAt(engPosition)));
        } else {
            var existJung = KeyboardIndex.JUNG_DATA.charAt(indexInfo.jungsung());
            var newJung = KeyboardIndex.KOR_KEY.charAt(engPosition);

            var doubleChar = makeDoubleChar(existJung, newJung);
            if (doubleChar != null) {
                return indexInfo.withJungsung(getJungsungIndex(doubleChar));
            } else { // 조합 안되는 모음 입력
                KrDataIndex returnIndex = indexInfo;
                if (indexInfo.chosungIndexed()) { // 초성+중성 후 중성
                    res.append(composeSyllableFromIndex(indexInfo));
                    returnIndex = indexInfo.clearChosung();
                } else { // 중성 후 중성
                    res.append(KeyboardIndex.JUNG_DATA.charAt(indexInfo.jungsung()));
                }
                returnIndex = returnIndex.clearJungsung();
                res.append(KeyboardIndex.KOR_KEY.charAt(engPosition));
                return returnIndex;
            }
        }
    }

    /// 중성 입력을 위해 이전에 존재하던 종성을 분리하여 다음 글자의 초성으로 넘긴다.
    private KrDataIndex useJongsungToChosungForJungsung(final KrDataIndex indexInfo, StringBuilder res) {
        // 이중자음 다시 분해
        int tempCho; // (임시용) 초성
        KrDataIndex returnIndex;

        String separated =
                KeyboardIndex.SEPARATED_CONSONANT_MAP.get(KeyboardIndex.JONG_DATA.charAt(indexInfo.jongsung()));

        if (separated != null) {
            returnIndex = indexInfo.withJongsung(getJongsungIndex(separated.charAt(0)));
            tempCho = getChosungIndex(separated.charAt(1));
        } else {
            tempCho = KeyboardIndex.CHO_DATA.indexOf(KeyboardIndex.JONG_DATA.charAt(indexInfo.jongsung()));
            returnIndex = indexInfo.clearJongsung();
        }

        if (returnIndex.chosungIndexed()) { // 앞글자가 초성+중성+(종성)
            res.append(composeSyllableFromIndex(returnIndex));
        } else if (returnIndex.jongsungIndexed()) { // 복자음만 있던 경우, 분해하고 남은 앞 자음만 결과에 넣는다
            res.append(KeyboardIndex.JONG_DATA.charAt(returnIndex.jongsung()));
        }

        returnIndex = KrDataIndex.create().withChosung(tempCho);
        return returnIndex;
    }

    private @Nullable Character makeEndOfIndex(KrDataIndex indexInfo) {
        if (indexInfo.chosungIndexed() && indexInfo.jungsungIndexed()) { // 초성 + 중성으로 조합이 가능 함
            return composeSyllableFromIndex(indexInfo);
        }

        if (indexInfo.chosungIndexed()) { // 중성 없이 초성만 있음
            return KeyboardIndex.CHO_DATA.charAt(indexInfo.chosung()); // 초성만 더해 줌
        }

        if (indexInfo.jungsungIndexed()) { // 이전에 입력한 초성이 없이 중성만 있음 (한글조합 불가)
            return KeyboardIndex.JUNG_DATA.charAt(indexInfo.jungsung());
        }

        if (indexInfo.jongsungIndexed()) { // 종성만 있음
            return KeyboardIndex.JONG_DATA.charAt(indexInfo.jongsung());
        }

        return null;
    }

    /// 초성 인덱스 맵에서 대상 자모의 인덱스를 조회한다.
    ///
    /// @throws IllegalStateException 초성에 해당하지 않는 문자인 경우
    private int getChosungIndex(char kor) {
        final var currentChoIndex = KeyboardIndex.CHOSUNG_INDEX_MAP.get(kor);
        if (currentChoIndex == null) {
            throw new IllegalStateException("kor=%s invalid chosung position".formatted(kor));
        }

        return currentChoIndex;
    }

    /// 중성 인덱스 맵에서 대상 자모의 인덱스를 조회한다.
    ///
    /// @throws IllegalStateException 중성에 해당하지 않는 문자인 경우
    private int getJungsungIndex(char kor) {
        final var index = KeyboardIndex.JUNGSUNG_INDEX_MAP.get(kor);
        if (index == null) {
            throw new IllegalStateException("kor=%s invalid jungsung index".formatted(kor));
        }

        return index;
    }

    /// 종성 인덱스 맵에서 대상 자모의 인덱스를 조회한다.
    ///
    /// @throws IllegalStateException 종성에 해당하지 않는 문자인 경우
    private int getJongsungIndex(char kor) {
        var jongsung = KeyboardIndex.JONGSUNG_INDEX_MAP.get(kor);
        if (jongsung == null) {
            throw new IllegalStateException("kor=%s, invalid jongsung index".formatted(kor));
        }
        return jongsung;
    }

    /// 초성·중성·종성 인덱스로 유니코드 완성형 한글 음절을 조합한다.
    ///
    /// @return 조합된 완성형 한글 문자
    private char composeSyllableFromIndex(KrDataIndex indexInfo) {
        return (char) (0xac00 + indexInfo.chosung() * 21 * 28 + indexInfo.jungsung() * 28 + indexInfo.jongsung() + 1);
    }

    /// 입력 메시지가 영타→한글 변환 대상 문자열인지 판별한다.
    ///
    /// URL(`http://`, `https://`), 꺾쇠로 감싼 문자열(`<...>`), 코드 블록 구분자 백틱(`` ` ``) 및
    /// 이미 한글 등 비허용 문자가 포함된 메시지는 변환 대상에서 제외한다.
    /// 최소 1개 이상의 두벌식 영문 한글 키가 포함되고 나머지 문자가 모두 허용 문자일 때만 `true`를 반환한다.
    ///
    /// @param message 변환 가능 여부를 검사할 원문 메시지
    /// @return 변환 대상 문자열이면 `true`, 제외 대상이거나 변환할 영문 키가 없으면 `false`
    public boolean checkAvailableStr(String message) {
        if (checkUrlLink(message)) {
            return false;
        }

        if (message.startsWith("<") && message.endsWith(">")) {
            return false;
        }

        boolean isCorrectEng = false;
        for (var position = 0; position < message.length(); position++) {
            var ch = message.charAt(position);

            if (KeyboardIndex.ENG_INDEX_MAP.containsKey(ch)) {
                isCorrectEng = true;
            } else if (!isSpace(ch) && !isSpecificCode(ch) && !isNumber(ch) && !isAlphabet(ch)) {
                return false;
            }
        }

        return isCorrectEng;
    }

    private boolean checkUrlLink(String message) {
        return message.contains("http://") || message.contains("https://");
    }

    private boolean isSpace(char c) {
        return c == ' ';
    }

    /// 변환에 쓰이지 않지만 원본 그대로 통과시키는 ASCII 기호인지 검사한다.
    ///
    /// 백틱(`0x60`)은 Discord 코드 블록 구분자이므로 어느 범위에도 포함하지 않으며,
    /// 백틱이 포함된 메시지는 변환 대상에서 제외된다.
    private boolean isSpecificCode(char c) {
        return ('!' <= c && c <= '/') // 0x21~0x2F
                || (':' <= c && c <= '@') // 0x3A~0x40
                || ('[' <= c && c <= '_') // 0x5B~0x5F
                || ('{' <= c && c <= '~'); // 0x7B~0x7E
    }

    private boolean isNumber(char c) {
        return ('0' <= c && c <= '9');
    }

    /// 한글 키에 대응되지 않는 영문 알파벳(대문자 등)인지 검사하며, 변환 시 원본 그대로 통과된다.
    private boolean isAlphabet(char c) {
        return ('a' <= c && c <= 'z') || ('A' <= c && c <= 'Z');
    }

    /// 두 자모를 하나의 복자음 또는 복모음으로 결합해 반환하며, 조합 불가 시 `null`을 반환한다.
    private @Nullable Character makeDoubleChar(char first, char second) {
        return KeyboardIndex.COMBINATION_MAP.get(String.valueOf(first) + second);
    }
}
