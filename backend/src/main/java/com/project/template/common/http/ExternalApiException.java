package com.project.template.common.http;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;

/**
 * 외부 API 연동 실패 예외.
 * 클라이언트에는 {@link CommonErrorCode#EXTERNAL_API_ERROR}({@code 502 E502})만 노출하고,
 * 외부 시스템명·상태코드·원인은 서버 로그로만 추적한다.
 */
public class ExternalApiException extends BusinessException {

    private final String serviceName;
    private final Integer remoteStatus;

    public ExternalApiException(String serviceName, Integer remoteStatus, Throwable cause) {
        super(CommonErrorCode.EXTERNAL_API_ERROR, cause);
        this.serviceName = serviceName;
        this.remoteStatus = remoteStatus;
    }

    public String getServiceName() {
        return serviceName;
    }

    public Integer getRemoteStatus() {
        return remoteStatus;
    }
}
