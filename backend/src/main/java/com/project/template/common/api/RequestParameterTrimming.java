package com.project.template.common.api;

import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.InitBinder;

/**
 * 쿼리 스트링으로 받는 검색 조건 객체(@ModelAttribute record)의 문자열은 앞뒤 공백을 떼고, 비면 null 로 바인딩한다.
 * 검색어 공백 정리를 화면·서비스·쿼리마다 따로 하지 않게 한 곳에서 처리한다.
 * 객체 바인딩에만 적용한다 - 경로 변수·단일 파라미터·헤더·쿠키(아이디·토큰)는 받은 그대로 쓴다.
 * JSON 본문(@RequestBody)에도 적용되지 않는다 - 본문 값은 DTO 의 Bean Validation 이 맡는다.
 */
@ControllerAdvice
public class RequestParameterTrimming {

    @InitBinder
    void trimStrings(WebDataBinder binder) {
        if (binder.getTarget() != null || binder.getTargetType() != null) {
            binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
        }
    }
}
