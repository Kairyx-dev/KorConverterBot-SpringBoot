package org.specter.converter.domain.model;

/// 한글 음절 조합 과정에서 현재 누적 중인 초성·중성·종성 인덱스를 전달하는 불변 내부 인덱스 캐리어 `record`.
///
/// 자체 검증 도메인 값 객체(VO)가 아니므로 콤팩트 생성자에서 인덱스 범위 검증을 수행하지 않으며,
/// 유효한 인덱스 전달은 [KeyboardIndex]와 [org.specter.converter.domain.service.ConversionDomainService]의
/// 조합 불변식에 의존한다. 각 성분은 [KeyboardIndex]의 초성·중성·종성 배열 인덱스를 나타내며,
/// 미지정 상태는 [#NONE_INDEX] (`-1`)로 표현한다.
/// 모든 상태 전이(`with*`, `clear*`)는 기존 인스턴스를 변경하지 않고 새 `KrDataIndex`를 반환한다.
///
/// @param chosung  초성 인덱스(미지정 시 [#NONE_INDEX])
/// @param jungsung 중성 인덱스(미지정 시 [#NONE_INDEX])
/// @param jongsung 종성 인덱스(미지정 시 [#NONE_INDEX])
public record KrDataIndex(int chosung, int jungsung, int jongsung) {

    /// 자모 인덱스가 아직 지정되지 않았음을 나타내는 센티널 값(`-1`).
    public static final int NONE_INDEX = -1;

    /// 초성·중성·종성이 모두 비어 있는 초기 조합 상태를 생성한다.
    ///
    /// @return 모든 인덱스가 [#NONE_INDEX]인 [KrDataIndex]
    public static KrDataIndex create() {
        return new KrDataIndex(NONE_INDEX, NONE_INDEX, NONE_INDEX);
    }

    /// 초성 인덱스가 지정되어 있는지 확인한다.
    ///
    /// @return 초성이 지정되어 있으면 `true`
    public boolean chosungIndexed() {
        return chosung != NONE_INDEX;
    }

    /// 중성 인덱스가 지정되어 있는지 확인한다.
    ///
    /// @return 중성이 지정되어 있으면 `true`
    public boolean jungsungIndexed() {
        return jungsung != NONE_INDEX;
    }

    /// 종성 인덱스가 지정되어 있는지 확인한다.
    ///
    /// @return 종성이 지정되어 있으면 `true`
    public boolean jongsungIndexed() {
        return jongsung != NONE_INDEX;
    }

    /// 초성 인덱스를 교체한 새 상태를 반환한다.
    ///
    /// @param chosung 새 초성 인덱스
    /// @return 초성이 갱신된 [KrDataIndex]
    public KrDataIndex withChosung(int chosung) {
        return new KrDataIndex(chosung, this.jungsung, this.jongsung);
    }

    /// 중성 인덱스를 교체한 새 상태를 반환한다.
    ///
    /// @param jungsung 새 중성 인덱스
    /// @return 중성이 갱신된 [KrDataIndex]
    public KrDataIndex withJungsung(int jungsung) {
        return new KrDataIndex(this.chosung, jungsung, this.jongsung);
    }

    /// 종성 인덱스를 교체한 새 상태를 반환한다.
    ///
    /// @param jongsung 새 종성 인덱스
    /// @return 종성이 갱신된 [KrDataIndex]
    public KrDataIndex withJongsung(int jongsung) {
        return new KrDataIndex(this.chosung, this.jungsung, jongsung);
    }

    /// 초성 인덱스를 [#NONE_INDEX]로 초기화한 새 상태를 반환한다.
    ///
    /// @return 초성이 비워진 [KrDataIndex]
    public KrDataIndex clearChosung() {
        return withChosung(NONE_INDEX);
    }

    /// 중성 인덱스를 [#NONE_INDEX]로 초기화한 새 상태를 반환한다.
    ///
    /// @return 중성이 비워진 [KrDataIndex]
    public KrDataIndex clearJungsung() {
        return withJungsung(NONE_INDEX);
    }

    /// 종성 인덱스를 [#NONE_INDEX]로 초기화한 새 상태를 반환한다.
    ///
    /// @return 종성이 비워진 [KrDataIndex]
    public KrDataIndex clearJongsung() {
        return withJongsung(NONE_INDEX);
    }
}
