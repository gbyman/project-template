package com.project.template.common.file;

/**
 * 첨부파일 다운로드 권한 확장 지점.
 * 기본은 업로더 본인 + ADMIN 만 허용한다. 업무 데이터에 붙은 첨부(예: 공지 첨부는 공지를 볼 수 있으면 다운로드)는
 * 이 인터페이스를 구현한 bean 을 등록해 허용한다. 하나라도 true 면 허용.
 */
@FunctionalInterface
public interface AttachmentAccessPolicy {

    boolean canRead(Attachment attachment);
}
