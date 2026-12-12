package com.project.template.common.excel;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;

class ExcelExporterTest {

    /** 조회가 시작부터 실패하면 오류 JSON 이 xlsx 파일로 내려가지 않도록, 첫 바이트를 쓸 때 다운로드 헤더를 붙인다 */
    @Test
    void attachmentHeadersAreSetOnlyWhenTheFirstByteIsWritten() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        OutputStream out = ExcelExporter.attachment(response, "사용자");

        assertThat(response.getContentType()).isNull();
        assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION)).isNull();

        out.write(new byte[] {1, 2});
        out.flush();

        assertThat(response.getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION)).startsWith("attachment;").contains(".xlsx");
        assertThat(response.getContentAsByteArray()).containsExactly(1, 2);
    }
}
