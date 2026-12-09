package org.specter.converter.adapter.persistence.port;

/// 영속 어댑터의 낙관적 락(`WHERE version = ?`) 검증이 실패했을 때 발생하는 예외.
///
/// 동시 수정·삭제로 인해 `UPDATE` 또는 `DELETE`의 영향 행 수가 `0`인 경우
/// [IgnoreUserPersistenceAdapter]가 이 예외를 던져 상위 트랜잭션을 롤백시킨다.
public class OptimisticLockException extends RuntimeException {
    /// 충돌한 Aggregate 식별자와 버전 정보를 담은 예외를 생성한다.
    ///
    /// @param message 충돌 대상 식별자 및 기대 버전 설명 메시지
    public OptimisticLockException(String message) {
        super(message);
    }
}
