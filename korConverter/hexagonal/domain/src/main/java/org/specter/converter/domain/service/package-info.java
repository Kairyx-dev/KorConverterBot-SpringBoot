/// 무상태 순수 도메인 서비스 패키지.
///
/// ## 설계 경계 및 규약
/// - **포트·리포지토리 주입 금지**: 도메인 서비스는 Output Port나 Repository를 주입받지 않는다.
///   연산에 필요한 모든 데이터는 Application 계층이 조회·준비해 매개변수로 전달한다.
/// - **무상태(Stateless) 순수 연산**: 단일 Aggregate나 값 객체에 자연스럽게 귀속되지 않는 순수 도메인 알고리즘
///   (예: 영타→한글 두벌식 조합 변환)만 담당하며, 가변 인스턴스 상태를 보유하지 않는다.
/// - **외부 의존 금지**: Spring, Jakarta, jOOQ, SLF4J/Log4j, Lombok 및 시스템 시계([java.time.Clock])에
///   의존하지 않는 순수 Java로 유지한다(`ADR-0005`에 따라 컴파일 전용 `org.jspecify`만 예외 허용).
///
/// ## 명명 규약
/// - `{Subject}DomainService` 형태를 사용하며(예: [ConversionDomainService]),
///   금지 접미사(`*Handler`, `*Processor`, `*Manager`, `*Helper`, `*Util`)를 사용하지 않는다.
@NullMarked
package org.specter.converter.domain.service;

import org.jspecify.annotations.NullMarked;
