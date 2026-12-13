package com.project.template.common.api;

import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.InitBinder;

/**
 * 쿼리 파라미터·경로 변수로 받는 문자열은 앞뒤 공백을 떼고, 비면 null 로 바인딩한다.
 * 검색 조건(@ModelAttribute record)의 공백 정리를 화면·서비스·쿼리마다 따로 하지 않게 한 곳에서 처리한다.
 * JSON 본문(@RequestBody)에는 적용되지 않는다 - 본문 값은 DTO 의 Bean Validation 이 맡는다.
 */
@ControllerAdvice
public class RequestParameterTrimming {

    @InitBinder
    void trimStrings(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
    }
}
