package org.specter.converter.application.dto.result;

/// 영타→한글 메시지 변환 UseCase([org.specter.converter.application.port.input.ConvertMessageUseCase])의
/// 실행 결과를 인바운드 어댑터로 반환하는 Result DTO.
///
/// @param originalMessage  변환을 요청받은 원문 메시지
/// @param convertedMessage 변환된 한글 메시지(`converted`가 `false`이면 빈 문자열)
/// @param converted        변환 대상에 해당해 실제로 변환이 수행되었는지 여부
public record ConvertMessageResult(String originalMessage, String convertedMessage, boolean converted) {}
