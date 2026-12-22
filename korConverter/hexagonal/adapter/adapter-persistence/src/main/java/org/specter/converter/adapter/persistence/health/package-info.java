/// 영속 계층 데이터베이스 연결 상태를 Actuator에 보고하는 헬스 인디케이터 패키지.
///
/// ## 설계 배치 계약
/// - 헬스 체크·관측 인프라는 `:domain`과 `:application`에 두지 않고
///   해당 인프라 자원을 소유한 어댑터(`:adapter-persistence`) 또는 `:configuration` 계층에 배치한다.
/// - [DatabaseHealthIndicator]는 이미 이 모듈에 존재하는 jOOQ [org.jooq.DSLContext]를 사용해
///   경량 연결 점검 쿼리를 수행하며, [org.specter.converter.adapter.persistence.configuration.PersistenceAutoConfiguration]이
///   빈으로 등록한다.
@NullMarked
package org.specter.converter.adapter.persistence.health;

import org.jspecify.annotations.NullMarked;
